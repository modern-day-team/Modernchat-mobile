import 'dart:async';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:image_picker/image_picker.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:path_provider/path_provider.dart';
import 'package:record/record.dart';

import '../../../../core/model/models.dart';
import '../../../../core/network/network.dart';
import '../../../../core/theme/app_tokens.dart';
import '../../../../core/ui/ui.dart';
import '../../../../core/utils/message_time_formatter.dart';
import '../providers/chat_providers.dart';
import '../widgets/conversation_actions_sheet.dart';
import '../widgets/message_bubble.dart';
import '../widgets/message_date_separator.dart';
import 'group_manage_page.dart';
import 'group_files_page.dart';

class ChatRoomPage extends ConsumerStatefulWidget {
  const ChatRoomPage({super.key, required this.conversation});

  final Conversation conversation;

  @override
  ConsumerState<ChatRoomPage> createState() => _ChatRoomPageState();
}

class _ChatRoomPageState extends ConsumerState<ChatRoomPage> {
  final _controller = TextEditingController();
  final _scrollController = ScrollController();
  final _recorder = AudioRecorder();
  final _picker = ImagePicker();
  late Conversation _conversation;
  Message? _replyTarget;
  Message? _editingTarget;
  bool _recording = false;
  int _recordSeconds = 0;
  Timer? _recordTimer;
  Timer? _typingThrottle;
  StreamSubscription<WsEvent>? _wsSub;
  final Map<int, DateTime> _typingUntil = {};
  Timer? _typingCleanup;
  bool _uploading = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _conversation = widget.conversation;
    _listenTyping();
  }

  void _listenTyping() {
    _wsSub = ref.read(wsClientProvider).events.listen((event) {
      if (event.type != 'typing' || event.convId != _conversation.id) return;
      final userId = (event.payload['userId'] as num?)?.toInt() ?? 0;
      final myId = ref.read(authUserIdProvider);
      if (userId == 0 || userId == myId) return;
      if (!mounted) return;
      setState(() => _typingUntil[userId] =
          DateTime.now().add(const Duration(seconds: 3)));
      _typingCleanup ??= Timer.periodic(const Duration(seconds: 1), (_) {
        if (!mounted) return;
        final now = DateTime.now();
        final before = _typingUntil.length;
        _typingUntil.removeWhere((_, until) => until.isBefore(now));
        if (_typingUntil.length != before) setState(() {});
      });
    });
  }

  @override
  void dispose() {
    _controller.dispose();
    _scrollController.dispose();
    _recordTimer?.cancel();
    _typingThrottle?.cancel();
    _typingCleanup?.cancel();
    _wsSub?.cancel();
    _recorder.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final messages = ref.watch(messageListProvider(_conversation.id));
    final myId = ref.watch(authUserIdProvider);
    final theme = Theme.of(context);

    return Scaffold(
      body: Column(
        children: [
          _header(theme),
          Expanded(
            child: GestureDetector(
              onTap: () => FocusScope.of(context).unfocus(),
              child: messages.when(
                data: (list) => list.isEmpty
                    ? AppEmptyState(
                        icon: Icons.chat_bubble_outline,
                        title: '还没有消息',
                        subtitle: '发送第一条消息开始聊天',
                      )
                    : ListView.builder(
                        controller: _scrollController,
                        reverse: true,
                        itemCount: list.length,
                        itemBuilder: (context, index) {
                          final message = list[list.length - 1 - index];
                          final older = index + 1 < list.length
                              ? list[list.length - 2 - index]
                              : null;
                          final showDate = older == null ||
                              !_sameDay(older.createdAt, message.createdAt);
                          return Column(
                            key: ValueKey(message.id),
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              if (showDate)
                                MessageDateSeparator(iso: message.createdAt),
                              MessageBubble(
                                message: message,
                                isMine: message.senderId == myId,
                                isGroup: _conversation.isGroup,
                                senderName: message.senderId == myId
                                    ? '我'
                                    : _senderName(message.senderId),
                                mentionsMe:
                                    message.mentions.contains(myId),
                                onQuote: () =>
                                    setState(() => _replyTarget = message),
                                onEdit: () {
                                  setState(() {
                                    _editingTarget = message;
                                    _controller.text = message.content;
                                  });
                                },
                                onRecall: () => ref
                                    .read(messageListProvider(
                                            _conversation.id)
                                        .notifier)
                                    .recall(message.id),
                                onCopy: () =>
                                    _copyMessage(message),
                                onFavorite: () =>
                                    _favoriteMessage(message),
                                onForward: () => _pickForwardTarget(message),
                                onReact: (emoji) => ref
                                    .read(messageListProvider(
                                            _conversation.id)
                                        .notifier)
                                    .toggleReaction(message.id, emoji),
                                onResend: () => ref
                                    .read(messageListProvider(
                                            _conversation.id)
                                        .notifier)
                                    .resend(message),
                                onDelete: () =>
                                    _deleteMessage(message),
                              ),
                            ],
                          );
                        },
                      ),
                loading: () => const Center(child: CircularProgressIndicator()),
                error: (error, _) => AppErrorState(error: error),
              ),
            ),
          ),
          if (_error != null)
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: AppTokens.spaceLg),
              child: Align(
                alignment: Alignment.centerLeft,
                child: Text(
                  _error!,
                  style: theme.textTheme.labelSmall
                      ?.copyWith(color: theme.colorScheme.error),
                ),
              ),
            ),
          _composer(theme),
        ],
      ),
    );
  }

  // ---- 消息动作 ----

  void _copyMessage(Message message) {
    Clipboard.setData(ClipboardData(text: message.content));
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(content: Text('已复制')),
    );
  }

  Future<void> _favoriteMessage(Message message) async {
    await ref
        .read(messageListProvider(_conversation.id).notifier)
        .toggleFavorite(message);
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(content: Text('收藏操作完成')),
    );
  }

  Future<void> _deleteMessage(Message message) async {
    await ref
        .read(chatRepositoryProvider)
        .deleteMessage(_conversation.id, message.id);
    await ref.read(messageListProvider(_conversation.id).notifier).refresh();
  }

  /// 群成员昵称查缓存：消息列表页未持有成员表，先给 userId 展示，
  /// 群管理页有完整成员表。
  String _senderName(int senderId) => '用户 $senderId';

  Widget _header(ThemeData theme) {
    final typingNames = _typingUntil.keys
        .map((id) => '用户 $id')
        .toList();
    final status = typingNames.isNotEmpty
        ? '${typingNames.join('、')} 正在输入…'
        : _conversation.muted
            ? '已开启免打扰'
            : _conversation.isGroup
                ? '${_conversation.memberCount} 位成员'
                : '在线';

    return Container(
      decoration: BoxDecoration(
        color: theme.colorScheme.surface,
        border: Border(
          bottom: BorderSide(color: theme.colorScheme.outline),
        ),
      ),
      child: SafeArea(
        bottom: false,
        child: Padding(
          padding: const EdgeInsets.symmetric(
            horizontal: AppTokens.spaceSm,
            vertical: AppTokens.spaceSm,
          ),
          child: Row(
            children: [
              IconButton(
                tooltip: '返回',
                icon: const Icon(Icons.arrow_back_ios_new, size: 20),
                onPressed: () => Navigator.of(context).pop(),
              ),
              AppAvatar(
                name: _conversation.displayName,
                size: 32,
                color: _colorOf(theme),
                icon: _conversation.isGroup ? Icons.group_outlined : null,
              ),
              const SizedBox(width: AppTokens.spaceSm),
              Expanded(
                child: GestureDetector(
                  // 群聊点头像区进管理页
                  onTap: _conversation.isGroup ? _openGroupManage : null,
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        _conversation.displayName,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: theme.textTheme.titleMedium,
                      ),
                      const SizedBox(height: 2),
                      Text(
                        status,
                        style: theme.textTheme.labelSmall?.copyWith(
                          color: theme.colorScheme.onSurfaceVariant,
                        ),
                      ),
                    ],
                  ),
                ),
              ),
              if (_conversation.isGroup)
                IconButton(
                  tooltip: '群文件',
                  icon: const Icon(Icons.folder_outlined),
                  onPressed: _openGroupFiles,
                ),
              IconButton(
                tooltip: '会话设置',
                icon: const Icon(Icons.more_horiz),
                onPressed: _showActions,
              ),
            ],
          ),
        ),
      ),
    );
  }

  Color _colorOf(ThemeData theme) {
    final value = _conversation.peer?.avatarColorValue;
    if (value == null) return theme.colorScheme.primary;
    return Color(value);
  }

  bool _sameDay(String a, String b) => MessageTimeFormatter.sameDay(a, b);

  Widget _composer(ThemeData theme) {
    final editing = _editingTarget != null;
    return SafeArea(
      top: false,
      child: Container(
        decoration: BoxDecoration(
          color: theme.colorScheme.surface,
          border: Border(
            top: BorderSide(color: theme.colorScheme.outline),
          ),
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            // 引用条
            if (_replyTarget != null)
              _contextBar(
                theme,
                label: '引用 ${_replyTarget!.senderId}：${_replyTarget!.previewText}',
                onCancel: () => setState(() => _replyTarget = null),
              ),
            // 编辑条
            if (editing)
              _contextBar(
                theme,
                label: '编辑消息',
                onCancel: () {
                  setState(() {
                    _editingTarget = null;
                    _controller.clear();
                  });
                },
              ),
            if (_uploading)
              const Padding(
                padding: EdgeInsets.all(AppTokens.spaceXs),
                child: LinearProgressIndicator(minHeight: 2),
              ),
            Container(
              padding: const EdgeInsets.fromLTRB(
                AppTokens.spaceLg,
                AppTokens.spaceSm,
                AppTokens.spaceMd,
                AppTokens.spaceSm,
              ),
              child: Container(
                padding: const EdgeInsets.fromLTRB(
                  AppTokens.spaceMd,
                  AppTokens.spaceXs,
                  AppTokens.spaceXs,
                  AppTokens.spaceXs,
                ),
                decoration: BoxDecoration(
                  color: theme.colorScheme.surface,
                  borderRadius: AppTokens.radiusLgBorder,
                  border: Border.all(color: theme.colorScheme.outline),
                ),
                child: Row(
                  crossAxisAlignment: CrossAxisAlignment.end,
                  children: [
                    IconButton(
                      tooltip: '发送图片',
                      icon: const Icon(Icons.image_outlined),
                      onPressed: _uploading ? null : _pickImage,
                    ),
                    IconButton(
                      tooltip: '发送视频',
                      icon: const Icon(Icons.videocam_outlined),
                      onPressed: _uploading ? null : _pickVideo,
                    ),
                    IconButton(
                      tooltip: _recording
                          ? '停止录音（$_recordSeconds 秒）'
                          : '语音消息',
                      icon: Icon(
                        _recording ? Icons.stop_circle : Icons.mic_none,
                        color: _recording ? theme.colorScheme.error : null,
                      ),
                      onPressed: _uploading ? null : _toggleRecord,
                    ),
                    Expanded(
                      child: TextField(
                        controller: _controller,
                        minLines: 1,
                        maxLines: 4,
                        maxLength: 2000,
                        textInputAction: TextInputAction.send,
                        decoration: const InputDecoration(
                          hintText: '输入消息…',
                          border: InputBorder.none,
                          enabledBorder: InputBorder.none,
                          focusedBorder: InputBorder.none,
                          counterText: '',
                          contentPadding:
                              EdgeInsets.symmetric(vertical: 10),
                        ),
                        onChanged: (_) => _notifyTyping(),
                        onSubmitted: (_) => _send(),
                      ),
                    ),
                    const SizedBox(width: AppTokens.spaceSm),
                    ValueListenableBuilder<TextEditingValue>(
                      valueListenable: _controller,
                      builder: (context, value, _) => SizedBox(
                        width: 44,
                        height: 44,
                        child: FilledButton(
                          onPressed: (value.text.trim().isNotEmpty || _recording)
                              ? _send
                              : null,
                          style: FilledButton.styleFrom(
                            padding: EdgeInsets.zero,
                            shape: RoundedRectangleBorder(
                              borderRadius: AppTokens.radiusMdBorder,
                            ),
                          ),
                          child: Icon(
                            _recording ? Icons.stop : Icons.send,
                            size: 20,
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _contextBar(
    ThemeData theme, {
    required String label,
    required VoidCallback onCancel,
  }) {
    return Container(
      margin: const EdgeInsets.fromLTRB(
        AppTokens.spaceLg,
        AppTokens.spaceXs,
        AppTokens.spaceLg,
        0,
      ),
      padding: const EdgeInsets.symmetric(
        horizontal: AppTokens.spaceSm,
        vertical: AppTokens.spaceXs,
      ),
      decoration: BoxDecoration(
        color: theme.colorScheme.surfaceContainerHighest,
        borderRadius: BorderRadius.circular(AppTokens.radiusMd),
      ),
      child: Row(
        children: [
          Expanded(
            child: Text(
              label,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: theme.textTheme.labelSmall,
            ),
          ),
          IconButton(
            visualDensity: VisualDensity.compact,
            icon: const Icon(Icons.close, size: 16),
            onPressed: onCancel,
          ),
        ],
      ),
    );
  }

  // ---- 发送 ----

  void _send() {
    if (_recording) {
      _toggleRecord();
      return;
    }
    final content = _controller.text.trim();
    if (content.isEmpty) return;
    final notifier =
        ref.read(messageListProvider(_conversation.id).notifier);
    if (_editingTarget != null) {
      notifier.edit(_editingTarget!.id, content);
      setState(() {
        _editingTarget = null;
        _controller.clear();
      });
      return;
    }
    notifier.send(
      content: content,
      replyToId: _replyTarget?.id,
    );
    _controller.clear();
    setState(() => _replyTarget = null);
  }

  void _notifyTyping() {
    if (_typingThrottle?.isActive ?? false) return;
    _typingThrottle =
        Timer(const Duration(milliseconds: 2000), () {});
    ref.read(wsClientProvider).sendTyping(_conversation.id);
  }

  // ---- 媒体 ----

  Future<void> _pickImage() async {
    final picked = await _picker.pickImage(source: ImageSource.gallery);
    if (picked == null) return;
    await _uploadAndSend(File(picked.path), 'image');
  }

  Future<void> _pickVideo() async {
    final picked = await _picker.pickVideo(source: ImageSource.gallery);
    if (picked == null) return;
    await _uploadAndSend(File(picked.path), 'video');
  }

  Future<void> _toggleRecord() async {
    if (_recording) {
      _recordTimer?.cancel();
      final path = await _recorder.stop();
      if (mounted) setState(() => _recording = false);
      if (path == null || _recordSeconds < 1) {
        if (mounted) setState(() => _error = '录音时间太短');
        return;
      }
      await _uploadAndSend(File(path), 'audio');
      return;
    }
    if (await _recorder.hasPermission()) {
      // 录音写到临时目录（aacLC → m4a 容器，服务端 audio kind 接受 ftyp 音频）
      final dir = await getTemporaryDirectory();
      final path =
          '${dir.path}/voice_${DateTime.now().millisecondsSinceEpoch}.m4a';
      await _recorder.start(
        const RecordConfig(encoder: AudioEncoder.aacLc),
        path: path,
      );
      if (mounted) {
        setState(() {
          _recording = true;
          _recordSeconds = 0;
        });
      }
      _recordTimer = Timer.periodic(const Duration(seconds: 1), (_) {
        if (!mounted) return;
        setState(() => _recordSeconds += 1);
        if (_recordSeconds >= 60) _toggleRecord();
      });
    } else if (mounted) {
      setState(() => _error = '麦克风权限被拒绝');
    }
  }

  Future<void> _uploadAndSend(File file, String kind) async {
    setState(() {
      _uploading = true;
      _error = null;
    });
    try {
      final error = await ref
          .read(messageListProvider(_conversation.id).notifier)
          .uploadAndSend(file: file, kind: kind);
      if (mounted && error != null) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _uploading = false);
    }
  }

  // ---- 转发 ----

  Future<void> _pickForwardTarget(Message message) async {
    final conversations =
        ref.read(conversationListProvider).value ?? const <Conversation>[];
    final targetId = await showModalBottomSheet<int>(
      context: context,
      builder: (sheetContext) => SafeArea(
        child: ListView(
          shrinkWrap: true,
          children: [
            const Padding(
              padding: EdgeInsets.all(AppTokens.spaceMd),
              child: Text('转发到…'),
            ),
            for (final c in conversations)
              if (c.id != _conversation.id)
                ListTile(
                  leading: AppAvatar(
                    name: c.displayName,
                    size: 32,
                    color: Theme.of(sheetContext).colorScheme.primary,
                    icon: c.isGroup ? Icons.group_outlined : null,
                  ),
                  title: Text(c.displayName),
                  onTap: () => Navigator.of(sheetContext).pop(c.id),
                ),
          ],
        ),
      ),
    );
    if (targetId == null) return;
    final ok = await ref
        .read(messageListProvider(_conversation.id).notifier)
        .forwardTo(targetId, message);
    if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(ok ? '已转发' : '该消息不可转发')),
      );
    }
  }

  // ---- 群管理入口 ----

  Future<void> _openGroupManage() async {
    await Navigator.of(context).push(MaterialPageRoute(
      builder: (_) => GroupManagePage(conversation: _conversation),
    ));
  }

  Future<void> _openGroupFiles() async {
    await Navigator.of(context).push(MaterialPageRoute(
      builder: (_) => GroupFilesPage(conversation: _conversation),
    ));
  }

  Future<void> _showActions() async {
    final action = await showModalBottomSheet<ConversationAction>(
      context: context,
      builder: (_) => ConversationActionsSheet(
        title: _conversation.displayName,
        isGroup: _conversation.isGroup,
        pinned: _conversation.pinned,
        muted: _conversation.muted,
      ),
    );
    if (action == null || !mounted) return;
    final repository = ref.read(chatRepositoryProvider);
    try {
      switch (action) {
        case ConversationAction.pin:
          final pinned = !_conversation.pinned;
          await repository.updatePrefs(_conversation.id, pinned: pinned);
          setState(() => _conversation = _conversation.copyWith(pinned: pinned));
        case ConversationAction.mute:
          final muted = !_conversation.muted;
          await repository.updatePrefs(_conversation.id, muted: muted);
          setState(() => _conversation = _conversation.copyWith(muted: muted));
        case ConversationAction.rename:
          final name = await _promptGroupName(_conversation.displayName);
          if (name == null || name.trim().isEmpty) return;
          await repository.renameGroup(_conversation.id, name.trim());
          setState(
            () => _conversation = _conversation.copyWith(name: name.trim()),
          );
        case ConversationAction.close:
          return;
      }
      await ref.read(conversationListProvider.notifier).refresh();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('操作失败：$e')),
        );
      }
    }
  }

  Future<String?> _promptGroupName(String current) {
    return showAppTextPrompt(
      context,
      label: '群名称',
      initialValue: current,
      confirmLabel: '保存',
      stretch: false,
    );
  }
}
