import 'dart:async';
import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../../core/model/models.dart';
import '../../../../core/network/network.dart';
import '../../../../di/repository_providers.dart' show chatRepositoryProvider;
export '../../../../di/repository_providers.dart' show chatRepositoryProvider;
import '../../../auth/presentation/providers/auth_provider.dart';

class ClientMessage {
  const ClientMessage({
    required this.clientMsgId,
    required this.content,
    required this.senderId,
    required this.createdAt,
    this.msgType = 'text',
    this.replyToId,
    this.mentions = const [],
  });

  final String clientMsgId;
  final String content;
  final int senderId;
  final String createdAt;
  final String msgType;
  final int? replyToId;
  final List<int> mentions;
}

final conversationListProvider =
    AsyncNotifierProvider.autoDispose<ConversationListController, List<Conversation>>(
  ConversationListController.new,
);

class ConversationListController extends AsyncNotifier<List<Conversation>> {
  Timer? _refreshDebounce;
  Timer? _messageFlushTimer;
  final Map<int, Message> _pendingMessages = <int, Message>{};

  @override
  Future<List<Conversation>> build() async {
    final subscription = ref.watch(wsClientProvider).events.listen(_onWsEvent);
    ref.onDispose(() {
      subscription.cancel();
      _refreshDebounce?.cancel();
      _messageFlushTimer?.cancel();
    });
    return ref.read(chatRepositoryProvider).listConversations();
  }

  Future<void> refresh() async {
    await _load(() => ref.read(chatRepositoryProvider).listConversations());
  }

  Future<void> search(String keyword) async {
    await _load(
      () => ref
          .read(chatRepositoryProvider)
          .searchConversations(keyword.trim()),
    );
  }

  Future<void> _load(Future<List<Conversation>> Function() loader) async {
    final previous = state.value;
    final result = await AsyncValue.guard(loader);
    final next = result.value;
    if (next != null) {
      state = AsyncData(next);
      return;
    }
    if (previous == null) state = result;
  }

  void _onWsEvent(WsEvent event) {
    if (event.type == 'message' && _queueMessage(event)) return;
    if (event.type == 'conv_change' || event.type == 'user_change') {
      _scheduleRefresh();
    }
  }

  bool _queueMessage(WsEvent event) {
    final raw = event.payload['message'];
    if (raw is! Map) return false;
    _pendingMessages[event.convId] = Message.fromJson(
      Map<String, dynamic>.from(raw),
    );
    _messageFlushTimer ??= Timer(const Duration(milliseconds: 120), _flushMessages);
    return true;
  }

  void _flushMessages() {
    _messageFlushTimer = null;
    final pending = Map<int, Message>.of(_pendingMessages);
    _pendingMessages.clear();
    final current = state.value;
    if (current == null || pending.isEmpty) return;

    final indexes = <int, int>{};
    for (var i = 0; i < current.length; i++) {
      indexes[current[i].id] = i;
    }
    final updated = List<Conversation>.of(current);
    final myId = ref.read(authUserIdProvider);
    for (final entry in pending.entries) {
      final index = indexes[entry.key];
      if (index == null) continue;
      final conversation = current[index];
      final message = entry.value;
      final isMine = message.senderId == myId;
      // 被 @ 的消息免打扰下也要提示：mentionUnread 置位
      final mentionedMe = !isMine && message.mentions.contains(myId);
      updated[index] = conversation.copyWith(
        lastMessageId: message.id,
        lastMessageAt: message.createdAt,
        lastMessagePreview: message.previewText,
        lastMessageType: message.msgType,
        unreadCount: isMine
            ? conversation.unreadCount
            : conversation.unreadCount + 1,
        mentionUnread: mentionedMe ? 1 : conversation.mentionUnread,
      );
    }
    state = AsyncData(updated);
  }

  void _scheduleRefresh() {
    _refreshDebounce?.cancel();
    _refreshDebounce = Timer(const Duration(milliseconds: 260), () {
      if (ref.mounted) refresh();
    });
  }
}

final messageListProvider = AsyncNotifierProvider.autoDispose.family<
    MessageListController, List<Message>, int>(MessageListController.new);

class MessageListController extends AsyncNotifier<List<Message>> {
  MessageListController(this._conversationId);

  static const _maxPendingMessages = 64;

  final int _conversationId;
  bool _hasMore = true;
  int? _oldestId;
  final Set<int> _messageIds = <int>{};
  final Map<String, ClientMessage> _pending = {};
  final List<WsEvent> _eventQueue = <WsEvent>[];
  Timer? _eventFlushTimer;

  /// 已读回执去抖：进入房间/新消息到达时合并成一次 read 上报。
  Timer? _readDebounce;
  int? _readUpTo;

  bool get hasMore => _hasMore;

  @override
  Future<List<Message>> build() async {
    final subscription = ref.watch(wsClientProvider).events.listen(_onWsEvent);
    ref.onDispose(() {
      subscription.cancel();
      _eventFlushTimer?.cancel();
      _readDebounce?.cancel();
    });
    final messages = await _load();
    // 进入房间即把最新一条标记已读（REST 兜底 + WS read 帧）
    if (messages.isNotEmpty) _scheduleRead(messages.last.id);
    return messages;
  }

  Future<List<Message>> _load() async {
    final page = await ref.read(chatRepositoryProvider).fetchMessages(
          _conversationId,
          limit: 30,
        );
    _hasMore = page.hasMore;
    final messages = List<Message>.of(page.messages);
    _messageIds
      ..clear()
      ..addAll(messages.map((message) => message.id));
    if (messages.isNotEmpty) _oldestId = messages.first.id;
    return messages..sort((a, b) => a.id.compareTo(b.id));
  }

  Future<void> refresh() async {
    state = await AsyncValue.guard(_load);
  }

  Future<void> loadMore() async {
    if (!_hasMore || _oldestId == null) return;
    final page = await ref.read(chatRepositoryProvider).fetchMessages(
          _conversationId,
          beforeId: _oldestId,
          limit: 30,
        );
    _hasMore = page.hasMore;
    final loaded = List<Message>.of(page.messages);
    if (loaded.isNotEmpty) _oldestId = loaded.first.id;
    _messageIds.addAll(loaded.map((message) => message.id));
    final merged = <Message>[...loaded, ...state.value ?? const <Message>[]];
    final ids = <int>{};
    state = AsyncData(
      merged.where((m) => ids.add(m.id)).toList()
        ..sort((a, b) => a.id.compareTo(b.id)),
    );
  }

  void _onWsEvent(WsEvent event) {
    // error 帧按契约不带 convId（只有 clientMsgId），不能按会话过滤，
    // 否则发送失败的乐观消息永远不会被清理。它只会匹配本会话的本地 pending。
    if (event.type != 'error' && event.convId != _conversationId) return;
    if (state.value == null) return;
    _eventQueue.add(event);
    _eventFlushTimer ??= Timer(const Duration(milliseconds: 80), _flushEvents);
  }

  void _flushEvents() {
    _eventFlushTimer = null;
    if (_eventQueue.isEmpty) return;
    final events = List<WsEvent>.of(_eventQueue);
    _eventQueue.clear();

    final current = state.value;
    if (current == null) return;
    var working = List<Message>.of(current);
    var changed = false;

    for (final event in events) {
      switch (event.type) {
        case 'message':
          if (_applyIncomingMessage(event, working)) {
            changed = true;
          }
        case 'recall':
          final id = (event.payload['messageId'] as num?)?.toInt() ?? 0;
          for (var i = 0; i < working.length; i++) {
            if (working[i].id == id) {
              working[i] = _withRecalled(working[i]);
              changed = true;
            }
          }
        case 'message_update':
          final id = (event.payload['id'] as num?)?.toInt() ?? 0;
          final content = asString(event.payload['content']);
          for (var i = 0; i < working.length; i++) {
            if (working[i].id == id) {
              working[i] = _withEdited(working[i], content);
              changed = true;
            }
          }
        case 'reaction':
          final messageId = (event.payload['messageId'] as num?)?.toInt() ?? 0;
          final emoji = asString(event.payload['emoji']);
          final action = asString(event.payload['action'], 'set');
          final userId = (event.payload['userId'] as num?)?.toInt() ?? 0;
          final before = event.payload['before'] as String?;
          if (emoji.isEmpty) break;
          for (var i = 0; i < working.length; i++) {
            if (working[i].id == messageId) {
              working[i] = _withReaction(
                working[i],
                emoji: emoji,
                action: action,
                userId: userId,
                before: (before?.isEmpty ?? true) ? null : before,
              );
              changed = true;
            }
          }
        case 'message_admin_deleted':
          final id = (event.payload['messageId'] as num?)?.toInt() ?? 0;
          final removed = working.where((m) => m.id != id).toList();
          if (removed.length != working.length) {
            _messageIds.remove(id);
            working = removed;
            changed = true;
          }
        case 'error':
          final clientMsgId = event.payload['clientMsgId'] as String?;
          if (clientMsgId == null) break;
          _pending.remove(clientMsgId);
          // 服务端拒绝该消息：标记失败（保留气泡与原因，可点击重发）
          for (var i = 0; i < working.length; i++) {
            final m = working[i];
            if (m.id < 0 && m.clientMsgId == clientMsgId) {
              working[i] = m.copyWith(pending: false, failed: true);
              changed = true;
              break;
            }
          }
        default:
          break;
      }
    }
    if (changed) state = AsyncData(working);
  }

  bool _applyIncomingMessage(WsEvent event, List<Message> working) {
    final raw = event.payload['message'];
    final json = raw is Map ? Map<String, dynamic>.from(raw) : event.payload;
    final message = Message.fromJson(json);
    if (message.conversationId != _conversationId) return false;

    final clientMsgId = message.clientMsgId;
    final pending = clientMsgId.isEmpty ? null : _pending.remove(clientMsgId);
    if (pending != null) {
      for (var i = 0; i < working.length; i++) {
        if (working[i].clientMsgId == clientMsgId) {
          _messageIds.remove(working[i].id);
          working[i] = message;
        }
      }
      _messageIds.add(message.id);
      return true;
    }
    if (_messageIds.contains(message.id)) return false;
    _messageIds.add(message.id);
    working.add(message);
    // 收到别人的消息：上报送达 + 标已读
    if (message.senderId != (ref.read(authUserIdProvider) ?? 0)) {
      ref.read(wsClientProvider).sendDelivered(message.id);
      _scheduleRead(message.id);
    }
    return true;
  }

  /// 已读上报 300ms 去抖：WS read 帧实时通道 + REST 兜底。
  void _scheduleRead(int upToId) {
    _readUpTo = upToId;
    _readDebounce?.cancel();
    _readDebounce = Timer(const Duration(milliseconds: 300), () {
      final upTo = _readUpTo;
      if (upTo == null) return;
      _readUpTo = null;
      ref.read(wsClientProvider).sendRead(_conversationId, upTo);
      ref
          .read(chatRepositoryProvider)
          .markRead(_conversationId, upTo)
          .catchError((_) {});
    });
  }

  Message _withRecalled(Message m) => m.copyWith(
        isRecalled: true,
        recalledAt: DateTime.now().toUtc().toIso8601String(),
      );

  Message _withEdited(Message m, String content) => m.copyWith(
        content: content,
        editedAt: DateTime.now().toUtc().toIso8601String(),
      );

  /// 表情回应增量聚合（与主仓库一致：每人每条消息一个表情）。
  Message _withReaction(
    Message m, {
    required String emoji,
    required String action,
    required int userId,
    String? before,
  }) {
    final myId = ref.read(authUserIdProvider) ?? 0;
    final mine = userId == myId;
    final list = List<MessageReactionView>.of(m.reactions);
    void decrement(String target) {
      final i = list.indexWhere((r) => r.emoji == target);
      if (i < 0) return;
      final r = list[i];
      list[i] = MessageReactionView(
        emoji: r.emoji,
        count: r.count - 1,
        mine: mine ? false : r.mine,
      );
    }

    if (before != null) decrement(before);
    if (action == 'set') {
      final i = list.indexWhere((r) => r.emoji == emoji);
      if (i >= 0) {
        final r = list[i];
        list[i] = MessageReactionView(
          emoji: r.emoji,
          count: r.count + 1,
          mine: r.mine || mine,
        );
      } else {
        list.add(MessageReactionView(emoji: emoji, count: 1, mine: mine));
      }
    }
    return m.copyWith(
      reactions: list.where((r) => r.count > 0).toList(),
    );
  }

  /// 通用乐观发送：文本与媒体共用（媒体 content 是上传返回的站内 URL）。
  void send({
    required String content,
    String msgType = 'text',
    int? replyToId,
    List<int> mentions = const [],
  }) {
    if (content.isEmpty) return;
    final clientMsgId = DateTime.now().microsecondsSinceEpoch.toString();
    final current = state.value ?? const <Message>[];
    final myId = ref.read(authUserIdProvider);
    final optimistic = Message(
      id: -current.length - 1,
      conversationId: _conversationId,
      senderId: myId ?? 0,
      clientMsgId: clientMsgId,
      msgType: msgType,
      content: content,
      createdAt: DateTime.now().toUtc().toIso8601String(),
      replyToId: replyToId,
      pending: true,
      mentions: mentions,
    );
    if (_pending.length >= _maxPendingMessages) {
      _pending.remove(_pending.keys.first);
    }
    _pending[clientMsgId] = ClientMessage(
      clientMsgId: clientMsgId,
      content: content,
      senderId: myId ?? 0,
      createdAt: optimistic.createdAt,
      msgType: msgType,
      replyToId: replyToId,
      mentions: mentions,
    );
    _messageIds.add(optimistic.id);
    state = AsyncData([...current, optimistic]);
    ref.read(wsClientProvider).sendChat(
          convId: _conversationId,
          clientMsgId: clientMsgId,
          content: content,
          msgType: msgType,
          replyToId: replyToId,
          mentions: mentions.isEmpty ? null : mentions,
        );
  }

  void sendText(String content) => send(content: content);

  /// 媒体消息：文件已上传，content 即站内 URL。
  void sendMedia({required String msgType, required String url}) {
    if (url.isEmpty) return;
    send(content: url, msgType: msgType);
  }

  /// 重发失败的消息（保留 clientMsgId，服务端幂等）。
  void resend(Message m) {
    if (m.clientMsgId.isEmpty || m.id > 0) return;
    final current = state.value ?? const <Message>[];
    final idx = current.indexWhere((x) => x.id == m.id);
    if (idx < 0) return;
    state = AsyncData([
      ...current.sublist(0, idx),
      m.copyWith(pending: true, failed: false),
      ...current.sublist(idx + 1),
    ]);
    _pending[m.clientMsgId] = ClientMessage(
      clientMsgId: m.clientMsgId,
      content: m.content,
      senderId: m.senderId,
      createdAt: m.createdAt,
      msgType: m.msgType,
      replyToId: m.replyToId,
      mentions: m.mentions,
    );
    ref.read(wsClientProvider).sendChat(
          convId: _conversationId,
          clientMsgId: m.clientMsgId,
          content: m.content,
          msgType: m.msgType,
          replyToId: m.replyToId,
          mentions: m.mentions.isEmpty ? null : m.mentions,
        );
  }

  void recall(int messageId) =>
      ref.read(wsClientProvider).sendRecall(messageId);

  void edit(int messageId, String content) {
    final text = content.trim();
    if (text.isNotEmpty) {
      ref.read(wsClientProvider).sendEdit(messageId, text);
    }
  }

  void toggleReaction(int messageId, String emoji) {
    final current = state.value ?? const <Message>[];
    final m = current.where((x) => x.id == messageId).firstOrNull;
    final mine = m?.reactions.any((r) => r.mine && r.emoji == emoji) ?? false;
    ref.read(wsClientProvider).sendReaction(messageId, emoji, !mine);
  }

  /// 转发到目标会话：照搬 content+msgType 打 forwarded 标记。
  /// 返回 false 表示原消息不可转发（空内容/已撤回/同会话）。
  Future<bool> forwardTo(int targetConvId, Message m) async {
    if (m.content.isEmpty || m.isRecalled || targetConvId == _conversationId) {
      return false;
    }
    ref.read(wsClientProvider).sendChat(
          convId: targetConvId,
          clientMsgId: DateTime.now().microsecondsSinceEpoch.toString(),
          content: m.content,
          msgType: m.msgType,
          forwarded: true,
        );
    return true;
  }

  // ---- 收藏 ----

  Future<void> toggleFavorite(Message m) async {
    if (m.id <= 0) return;
    final repository = ref.read(chatRepositoryProvider);
    final favorites = await repository.listFavorites();
    final favorited = favorites.any((f) => f.messageId == m.id);
    if (favorited) {
      await repository.removeFavorite(m.id);
    } else {
      await repository.addFavorite(m.id);
    }
  }

  // ---- 文件上传 + 发送 ----

  /// 上传文件并按类型发消息。返回 null 表示成功；否则返回失败原因。
  Future<String?> uploadAndSend({
    required File file,
    required String kind,
    String? filename,
  }) async {
    try {
      final result = await ref.read(chatRepositoryProvider).uploadMedia(
            kind: kind,
            file: file,
          );
      sendMedia(msgType: kind, url: result.url);
      return null;
    } on ApiException catch (e) {
      return e.message;
    } catch (_) {
      return '上传失败，请检查网络后重试';
    }
  }
}

final authUserIdProvider = Provider<int?>((ref) {
  return ref.watch(authControllerProvider).value?.userId;
});
