import 'package:audioplayers/audioplayers.dart';
import 'package:material_ui/material_ui.dart';
import 'package:video_player/video_player.dart';

import '../../../../core/model/models.dart';
import '../../../../core/network/network_config.dart' show apiBaseUrl;
import '../../../../core/theme/app_tokens.dart';
import '../../../../core/utils/message_time_formatter.dart';

/// 消息气泡：按 msgType 分支渲染（文本/图片/语音/视频/表情/文件），
/// 支持引用块、转发标记、@我高亮、表情回应、失败重发。
class MessageBubble extends StatefulWidget {
  const MessageBubble({
    super.key,
    required this.message,
    required this.isMine,
    this.senderName,
    this.isGroup = false,
    this.mentionsMe = false,
    this.onQuote,
    this.onReply,
    this.onRecall,
    this.onEdit,
    this.onCopy,
    this.onFavorite,
    this.onForward,
    this.onReact,
    this.onResend,
    this.onDelete,
  });

  final Message message;
  final bool isMine;
  /// 群聊发送者昵称（单聊不显示）。
  final String? senderName;
  final bool isGroup;
  final bool mentionsMe;
  final VoidCallback? onQuote;
  final VoidCallback? onReply;
  final VoidCallback? onRecall;
  final VoidCallback? onEdit;
  final VoidCallback? onCopy;
  final VoidCallback? onFavorite;
  final VoidCallback? onForward;
  final ValueChanged<String>? onReact;
  final VoidCallback? onResend;
  final VoidCallback? onDelete;

  @override
  State<MessageBubble> createState() => _MessageBubbleState();
}

class _MessageBubbleState extends State<MessageBubble> {
  static const _quickEmojis = ['👍', '❤️', '😂', '😮', '😢', '🎉'];

  VideoPlayerController? _videoController;
  AudioPlayer? _audioPlayer;
  bool _audioPlaying = false;
  Duration _audioPosition = Duration.zero;
  Duration _audioDuration = Duration.zero;

  String get _attachmentUrl =>
      widget.message.attachmentUrl(apiBaseUrl);

  @override
  void dispose() {
    _videoController?.dispose();
    _audioPlayer?.dispose();
    super.dispose();
  }

  String _timeLabel(String iso) => MessageTimeFormatter.time(iso);

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colorScheme = theme.colorScheme;
    final message = widget.message;
    final background = widget.isMine
        ? colorScheme.primaryContainer
        : colorScheme.surfaceContainerHighest;
    final foreground =
        widget.isMine ? colorScheme.onPrimaryContainer : colorScheme.onSurface;

    return RepaintBoundary(
      child: Padding(
        padding: const EdgeInsets.symmetric(
          horizontal: AppTokens.spaceLg,
          vertical: AppTokens.spaceXs,
        ),
        child: Column(
          crossAxisAlignment:
              widget.isMine ? CrossAxisAlignment.end : CrossAxisAlignment.start,
          children: [
            if (widget.isGroup && !widget.isMine)
              Padding(
                padding: const EdgeInsets.only(
                  left: AppTokens.spaceXs,
                  bottom: 2,
                ),
                child: Text(
                  widget.senderName ?? '',
                  style: theme.textTheme.labelSmall?.copyWith(
                    color: colorScheme.onSurfaceVariant,
                  ),
                ),
              ),
            GestureDetector(
              onLongPress: _showActions,
              onTap: widget.message.failed && widget.onResend != null
                  ? widget.onResend
                  : null,
              child: Container(
                padding: message.isImage
                    ? const EdgeInsets.all(AppTokens.spaceXs)
                    : const EdgeInsets.symmetric(
                        horizontal: AppTokens.spaceMd,
                        vertical: AppTokens.spaceSm,
                      ),
                decoration: BoxDecoration(
                  color: background,
                  borderRadius: BorderRadius.only(
                    topLeft: Radius.circular(AppTokens.radiusLg),
                    topRight: Radius.circular(AppTokens.radiusLg),
                    bottomLeft: Radius.circular(
                      widget.isMine ? AppTokens.radiusLg : AppTokens.radiusSm,
                    ),
                    bottomRight: Radius.circular(
                      widget.isMine ? AppTokens.radiusSm : AppTokens.radiusLg,
                    ),
                  ),
                  border: (widget.mentionsMe && !widget.isMine) ||
                          message.failed
                      ? Border.all(color: colorScheme.error)
                      : null,
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    if (message.forwarded && !message.isRecalled)
                      _flag(context, '转发'),
                    if (message.replyTo != null && !message.isRecalled)
                      _replyBlock(context),
                    if (message.pending)
                      Padding(
                        padding: const EdgeInsets.only(bottom: 2),
                        child: Text(
                          '发送中…',
                          style: theme.textTheme.labelSmall?.copyWith(
                            color: colorScheme.onSurfaceVariant,
                          ),
                        ),
                      )
                    else if (message.failed)
                      Padding(
                        padding: const EdgeInsets.only(bottom: 2),
                        child: GestureDetector(
                          onTap: widget.onResend,
                          child: Text(
                            '发送失败，点击重发',
                            style: theme.textTheme.labelSmall?.copyWith(
                              color: colorScheme.error,
                              decoration: TextDecoration.underline,
                            ),
                          ),
                        ),
                      ),
                    if (message.isRecalled)
                      Text(
                        '消息已撤回',
                        style: theme.textTheme.bodyMedium?.copyWith(
                          color: foreground,
                          fontStyle: FontStyle.italic,
                        ),
                      )
                    else
                      _content(context, foreground),
                    if (message.reactions.isNotEmpty && !message.isRecalled)
                      _reactions(context),
                    if (!message.isRecalled)
                      Padding(
                        padding: const EdgeInsets.only(top: AppTokens.spaceXs),
                        child: Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            if (message.editedAt != null)
                              const Padding(
                                padding:
                                    EdgeInsets.only(right: AppTokens.spaceXs),
                                child: Text('已编辑',
                                    style: TextStyle(
                                        fontSize: AppTokens.caption)),
                              ),
                            Text(
                              _timeLabel(message.createdAt),
                              style: theme.textTheme.labelSmall?.copyWith(
                                color: colorScheme.onSurfaceVariant,
                              ),
                            ),
                          ],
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

  Widget _content(BuildContext context, Color foreground) {
    final message = widget.message;
    if (message.isText) {
      return Text(
        message.content,
        style: Theme.of(context).textTheme.bodyMedium?.copyWith(
              color: foreground,
            ),
      );
    }
    if (message.isImage || message.msgType == 'sticker') {
      return _imageContent(context);
    }
    if (message.isAudio) return _audioContent(context);
    if (message.isVideo) return _videoContent(context);
    // 其余类型（file / 自定义）回退占位
    return Text(
      message.previewText,
      style: Theme.of(context).textTheme.bodyMedium?.copyWith(
            color: foreground,
          ),
    );
  }

  Widget _imageContent(BuildContext context) {
    final isSticker = widget.message.msgType == 'sticker';
    return ClipRRect(
      borderRadius: BorderRadius.circular(AppTokens.radiusMd),
      child: ConstrainedBox(
        constraints: BoxConstraints(
          maxWidth: isSticker ? 96 : 220,
          maxHeight: isSticker ? 96 : 260,
        ),
        child: Image.network(
          _attachmentUrl,
          fit: BoxFit.cover,
          // 聊天列表对高度敏感：占位与错误态用固定小尺寸，避免加载抖动
          frameBuilder: (context, child, frame, wasSync) =>
              frame == null ? child : child,
          errorBuilder: (context, error, stack) => Container(
            width: 140,
            height: 90,
            color: Theme.of(context).colorScheme.surfaceContainerHighest,
            alignment: Alignment.center,
            child: const Icon(Icons.broken_image_outlined),
          ),
          loadingBuilder: (context, child, progress) => Container(
            width: 140,
            height: 90,
            color: Theme.of(context).colorScheme.surfaceContainerHighest,
            alignment: Alignment.center,
            child: progress?.expectedTotalBytes != null
                ? CircularProgressIndicator(
                    value: progress!.cumulativeBytesLoaded /
                        progress.expectedTotalBytes!,
                  )
                : const CircularProgressIndicator(strokeWidth: 2),
          ),
        ),
      ),
    );
  }

  Widget _audioContent(BuildContext context) {
    final theme = Theme.of(context);
    return GestureDetector(
      onTap: _toggleAudio,
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(
            _audioPlaying ? Icons.pause_circle_outline : Icons.play_circle_fill,
            size: 30,
            color: theme.colorScheme.primary,
          ),
          const SizedBox(width: AppTokens.spaceSm),
          SizedBox(
            width: 90,
            child: LinearProgressIndicator(
              value: _audioDuration.inMilliseconds == 0
                  ? null
                  : _audioPosition.inMilliseconds /
                      _audioDuration.inMilliseconds,
              minHeight: 4,
            ),
          ),
          const SizedBox(width: AppTokens.spaceSm),
          Text(
            _audioDuration.inMilliseconds == 0
                ? '语音'
                : '${_audioDuration.inSeconds}s',
            style: theme.textTheme.labelSmall,
          ),
        ],
      ),
    );
  }

  Future<void> _toggleAudio() async {
    final player = _audioPlayer ??= AudioPlayer();
    if (_audioPlaying) {
      await player.pause();
      if (mounted) setState(() => _audioPlaying = false);
      return;
    }
    if (_audioDuration == Duration.zero) {
      // 首次播放：先挂进度监听（duration 由加载完成事件回填）
      player.onPositionChanged.listen((pos) {
        if (mounted) setState(() => _audioPosition = pos);
      });
      player.onDurationChanged.listen((dur) {
        if (mounted) setState(() => _audioDuration = dur);
      });
      player.onPlayerComplete.listen((_) {
        if (mounted) {
          setState(() {
            _audioPlaying = false;
            _audioPosition = Duration.zero;
          });
        }
      });
    }
    await player.play(UrlSource(_attachmentUrl));
    if (mounted) setState(() => _audioPlaying = true);
  }

  Widget _videoContent(BuildContext context) {
    final controller = _videoController;
    if (controller == null || !controller.value.isInitialized) {
      return GestureDetector(
        onTap: _initVideo,
        child: Container(
          width: 220,
          height: 124,
          decoration: BoxDecoration(
            color: Theme.of(context).colorScheme.surfaceContainerHighest,
            borderRadius: BorderRadius.circular(AppTokens.radiusMd),
          ),
          child: const Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Icon(Icons.play_circle_outline, size: 40),
              SizedBox(height: 4),
              Text('点击播放视频', style: TextStyle(fontSize: AppTokens.caption)),
            ],
          ),
        ),
      );
    }
    return ClipRRect(
      borderRadius: BorderRadius.circular(AppTokens.radiusMd),
      child: SizedBox(
        width: 220,
        height: 124,
        child: Stack(
          alignment: Alignment.bottomCenter,
          children: [
            FittedBox(
              fit: BoxFit.cover,
              child: SizedBox(
                width: controller.value.size.width,
                height: controller.value.size.height,
                child: VideoPlayer(controller),
              ),
            ),
            VideoProgressIndicator(controller, allowScrubbing: true),
          ],
        ),
      ),
    );
  }

  Future<void> _initVideo() async {
    if (_videoController != null) {
      await _videoController!.play();
      if (mounted) setState(() {});
      return;
    }
    final controller = VideoPlayerController.networkUrl(
      Uri.parse(_attachmentUrl),
    );
    _videoController = controller;
    await controller.initialize();
    await controller.play();
    if (mounted) setState(() {});
  }

  Widget _replyBlock(BuildContext context) {
    final theme = Theme.of(context);
    final reply = widget.message.replyTo!;
    final preview = reply.isRecalled
        ? '原消息已撤回'
        : switch (reply.msgType) {
            'image' => '[图片]',
            'audio' => '[语音]',
            'video' => '[视频]',
            'sticker' => '[表情]',
            'file' => '[文件]',
            _ => reply.content,
          };
    return Container(
      margin: const EdgeInsets.only(bottom: AppTokens.spaceXs),
      padding: const EdgeInsets.only(left: AppTokens.spaceSm),
      decoration: BoxDecoration(
        border: Border(
          left: BorderSide(
            color: theme.colorScheme.primary.withValues(alpha: 0.6),
            width: 2,
          ),
        ),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            reply.senderNickname.isEmpty
                ? '${reply.senderId}'
                : reply.senderNickname,
            style: theme.textTheme.labelSmall?.copyWith(
              color: theme.colorScheme.primary,
            ),
          ),
          Text(
            preview,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: theme.textTheme.bodySmall?.copyWith(
              color: theme.colorScheme.onSurfaceVariant,
            ),
          ),
        ],
      ),
    );
  }

  Widget _flag(BuildContext context, String text) {
    final theme = Theme.of(context);
    return Container(
      margin: const EdgeInsets.only(bottom: 2),
      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 1),
      decoration: BoxDecoration(
        color: theme.colorScheme.primary.withValues(alpha: 0.12),
        borderRadius: BorderRadius.circular(AppTokens.radiusSm),
      ),
      child: Text(
        text,
        style: theme.textTheme.labelSmall?.copyWith(
          color: theme.colorScheme.primary,
        ),
      ),
    );
  }

  Widget _reactions(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.only(top: AppTokens.spaceXs),
      child: Wrap(
        spacing: AppTokens.spaceXs,
        children: [
          for (final r in widget.message.reactions)
            GestureDetector(
              onTap: widget.onReact != null
                  ? () => widget.onReact!(r.emoji)
                  : null,
              child: Container(
                padding:
                    const EdgeInsets.symmetric(horizontal: 6, vertical: 1),
                decoration: BoxDecoration(
                  color: r.mine
                      ? theme.colorScheme.primary.withValues(alpha: 0.15)
                      : theme.colorScheme.surfaceContainerHighest,
                  borderRadius:
                      BorderRadius.circular(AppTokens.radiusPill),
                  border: r.mine
                      ? Border.all(color: theme.colorScheme.primary)
                      : null,
                ),
                child: Text(
                  '${r.emoji} ${r.count}',
                  style: theme.textTheme.labelSmall,
                ),
              ),
            ),
        ],
      ),
    );
  }

  // ---- 长按操作菜单 ----

  Future<void> _showActions() async {
    final message = widget.message;
    if (message.isRecalled) return;
    final actions = <(_MessageAction, String)>[
      if (widget.onReply != null) (_MessageAction.reply, '引用回复'),
      if (widget.onForward != null) (_MessageAction.forward, '转发'),
      if (widget.onFavorite != null) (_MessageAction.favorite, '收藏'),
      if (widget.onReact != null) (_MessageAction.react, '表情回应'),
      if (widget.onCopy != null && message.isText) (_MessageAction.copy, '复制'),
      if (widget.onEdit != null && message.isText && widget.isMine)
        (_MessageAction.edit, '编辑'),
      if (widget.onRecall != null && widget.isMine) (_MessageAction.recall, '撤回'),
      if (widget.onDelete != null && widget.isMine)
        (_MessageAction.delete, '仅自己删除'),
    ];
    if (actions.isEmpty) return;
    final theme = Theme.of(context);
    final emoji = await showModalBottomSheet<String?>(
      context: context,
      builder: (sheetContext) => SafeArea(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            // 快捷表情行
            if (widget.onReact != null)
              Padding(
                padding: const EdgeInsets.symmetric(
                  vertical: AppTokens.spaceSm,
                ),
                child: Row(
                  mainAxisAlignment: MainAxisAlignment.spaceEvenly,
                  children: [
                    for (final e in _quickEmojis)
                      IconButton(
                        icon: Text(e, style: const TextStyle(fontSize: 24)),
                        onPressed: () => Navigator.of(sheetContext).pop(e),
                      ),
                  ],
                ),
              ),
            const Divider(height: 1),
            for (final (action, label) in actions)
              ListTile(
                dense: true,
                leading: Icon(_iconOf(action)),
                title: Text(label, style: theme.textTheme.bodyMedium),
                onTap: () =>
                    Navigator.of(sheetContext).pop(_actionKey(action)),
              ),
          ],
        ),
      ),
    );
    if (emoji == null || !mounted) return;
    // 表情回应：菜单里点快捷表情返回 emoji 本身；动作项返回 action key
    if (_quickEmojis.contains(emoji)) {
      widget.onReact?.call(emoji);
      return;
    }
    switch (emoji) {
      case 'reply':
        widget.onReply?.call();
      case 'forward':
        widget.onForward?.call();
      case 'favorite':
        widget.onFavorite?.call();
      case 'react':
        // 动作菜单里的「表情回应」已由快捷行覆盖，无需处理
        break;
      case 'copy':
        widget.onCopy?.call();
      case 'edit':
        widget.onEdit?.call();
      case 'recall':
        widget.onRecall?.call();
      case 'delete':
        widget.onDelete?.call();
    }
  }

  IconData _iconOf(_MessageAction action) => switch (action) {
        _MessageAction.reply => Icons.reply,
        _MessageAction.forward => Icons.shortcut,
        _MessageAction.favorite => Icons.star_outline,
        _MessageAction.react => Icons.emoji_emotions_outlined,
        _MessageAction.copy => Icons.copy_outlined,
        _MessageAction.edit => Icons.edit_outlined,
        _MessageAction.recall => Icons.undo,
        _MessageAction.delete => Icons.delete_outline,
      };

  String _actionKey(_MessageAction action) => switch (action) {
        _MessageAction.reply => 'reply',
        _MessageAction.forward => 'forward',
        _MessageAction.favorite => 'favorite',
        _MessageAction.react => 'react',
        _MessageAction.copy => 'copy',
        _MessageAction.edit => 'edit',
        _MessageAction.recall => 'recall',
        _MessageAction.delete => 'delete',
      };
}

enum _MessageAction { reply, forward, favorite, react, copy, edit, recall, delete }
