// 实时链路回归：WS message 帧字段口径（convId / from.id）与发送失败清理。
import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:modernchat_mobile/core/model/models.dart';
import 'package:modernchat_mobile/core/network/network.dart';
import 'package:modernchat_mobile/features/chat/domain/repositories/chat_repository.dart';
import 'package:modernchat_mobile/features/chat/presentation/providers/chat_providers.dart';

class _FakeWsClient extends WsClient {
  final _controller = StreamController<WsEvent>.broadcast();

  @override
  Stream<WsEvent> get events => _controller.stream;

  void emit(WsEvent event) => _controller.add(event);

  @override
  void dispose() {
    _controller.close();
    super.dispose();
  }
}

class _FakeChatRepository implements ChatRepository {
  const _FakeChatRepository(this.messages);

  final List<Message> messages;

  @override
  Future<MessagePage> fetchMessages(
    int conversationId, {
    int? beforeId,
    int? afterId,
    int limit = 30,
  }) async =>
      MessagePage(messages: messages, hasMore: false);

  @override
  Future<List<Conversation>> listConversations() async => const [];

  @override
  Future<List<Conversation>> searchConversations(String keyword) async =>
      const [];

  @override
  Future<Conversation> createSingle(int toUserId) =>
      throw UnimplementedError();

  @override
  Future<Conversation> createGroup(String name) => throw UnimplementedError();

  @override
  Future<void> renameGroup(int conversationId, String name) async {}

  @override
  Future<void> updatePrefs(
    int conversationId, {
    bool? pinned,
    bool? muted,
    bool? archived,
  }) async {}

  @override
  Future<void> markRead(int conversationId, int upToId) async {}

  @override
  Future<void> deleteMessage(int conversationId, int messageId) async {}

  @override
  Future<List<ConversationMember>> listMembers(int conversationId) async =>
      const [];

  @override
  Future<void> inviteMembers(int conversationId, List<int> userIds) async {}

  @override
  Future<void> kickMember(int conversationId, int userId) async {}

  @override
  Future<void> setAdmin(int conversationId, int userId, bool admin) async {}

  @override
  Future<void> muteMember(int conversationId, int userId, int minutes) async {}

  @override
  Future<void> setMuteAll(int conversationId, bool muted) async {}

  @override
  Future<void> transferOwner(int conversationId, int userId) async {}

  @override
  Future<void> setAnnouncement(int conversationId, String content) async {}

  @override
  Future<void> leaveGroup(int conversationId) async {}

  @override
  Future<List<ConversationFile>> listFiles(int conversationId) async =>
      const [];

  @override
  Future<ConversationFile> addFile(
    int conversationId, {
    required String name,
    required String url,
    required int size,
  }) =>
      throw UnimplementedError();

  @override
  Future<void> removeFile(int fileId) async {}

  @override
  Future<UploadResult> uploadMedia({
    required String kind,
    required File file,
    void Function(int sent, int total)? onProgress,
  }) =>
      throw UnimplementedError();

  @override
  Future<List<SearchHit>> searchMessages(String keyword, {int? convId}) async =>
      const [];

  @override
  Future<List<FavoriteItem>> listFavorites() async => const [];

  @override
  Future<void> addFavorite(int messageId) async {}

  @override
  Future<void> removeFavorite(int messageId) async {}
}

void main() {
  final fixture = jsonDecode(
    File('test/fixtures/contracts/ws_frames.json').readAsStringSync(),
  ) as Map<String, dynamic>;

  group('WS message 帧解析', () {
    test('服务端 message 帧的 convId / from.id 映射到 Message', () {
      final raw = Map<String, dynamic>.from(
        fixture['serverToClient']['message'] as Map,
      );
      final message = Message.fromJson(raw);

      expect(message.conversationId, equals(1));
      expect(message.senderId, equals(7));
      expect(message.content, equals('你好，世界'));
    });

    test('REST 消息仍沿用 conversationId / senderId', () {
      final message = Message.fromJson(<String, dynamic>{
        'id': 1,
        'conversationId': 2,
        'senderId': 3,
        'content': 'hi',
      });

      expect(message.conversationId, equals(2));
      expect(message.senderId, equals(3));
    });
  });

  group('MessageListController 错误帧', () {
    late _FakeWsClient ws;
    late ProviderContainer container;

    setUp(() {
      ws = _FakeWsClient();
      container = ProviderContainer(
        overrides: [
          wsClientProvider.overrideWithValue(ws),
          chatRepositoryProvider
              .overrideWithValue(const _FakeChatRepository([])),
          authUserIdProvider.overrideWithValue(7),
        ],
      );
      addTearDown(() {
        container.dispose();
        ws.dispose();
      });
    });

    test('error 帧把乐观消息标记为失败（保留气泡可重发，不移除）', () async {
      final sub = container.listen(
        messageListProvider(1),
        (previous, next) {},
      );
      addTearDown(sub.close);
      await container.read(messageListProvider(1).future);

      final notifier = container.read(messageListProvider(1).notifier);
      notifier.sendText('会被服务端拒绝的消息');

      final optimistic = container.read(messageListProvider(1)).requireValue;
      expect(optimistic, hasLength(1));
      final clientMsgId = optimistic.single.clientMsgId;
      expect(optimistic.single.pending, isTrue);

      ws.emit(WsEvent.fromJson(<String, dynamic>{
        'type': 'error',
        'reason': '消息包含敏感词，请修改后重发',
        'clientMsgId': clientMsgId,
      }));

      await Future<void>.delayed(const Duration(milliseconds: 150));

      final after = container.read(messageListProvider(1)).requireValue;
      // 与主仓库/桌面端口径一致：失败消息保留在列表里，标记 failed 供点击重发
      expect(after, hasLength(1));
      expect(after.single.failed, isTrue);
      expect(after.single.pending, isFalse);
      expect(after.single.clientMsgId, equals(clientMsgId));

      // 重发走同一 clientMsgId（服务端幂等）
      notifier.resend(after.single);
      final resent = container.read(messageListProvider(1)).requireValue;
      expect(resent.single.pending, isTrue);
      expect(resent.single.failed, isFalse);
    });
  });
}