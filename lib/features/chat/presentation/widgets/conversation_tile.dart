import 'package:material_ui/material_ui.dart';

import '../../../../core/model/models.dart';
import '../../../../core/theme/app_tokens.dart';
import '../../../../core/ui/ui.dart';
import '../../../../core/utils/message_time_formatter.dart';

class ConversationTile extends StatelessWidget {
  const ConversationTile({
    super.key,
    required this.conversation,
    required this.onTap,
    required this.onLongPress,
  });

  final Conversation conversation;
  final VoidCallback onTap;
  final VoidCallback onLongPress;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    // 媒体消息显示占位（[图片] 等），撤回显示「消息已撤回」，其余显示文本预览
    final preview = conversation.lastMessageType == null ||
            conversation.lastMessageType == 'text' ||
            conversation.lastMessageType!.isEmpty
        ? (conversation.lastMessagePreview ?? '暂无消息')
        : _mediaPlaceholder(conversation.lastMessageType!);
    final time = _timeLabel(conversation.lastMessageAt);

    return RepaintBoundary(
      child: InkWell(
        onTap: onTap,
        onLongPress: onLongPress,
        child: Padding(
          padding: const EdgeInsets.symmetric(
            horizontal: AppTokens.spaceLg,
            vertical: AppTokens.spaceMd,
          ),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.center,
            children: [
              AppAvatar(
                name: conversation.displayName,
                color: _colorOf(context),
                icon: conversation.isGroup ? Icons.group_outlined : null,
              ),
              const SizedBox(width: AppTokens.spaceMd),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        if (conversation.pinned)
                          const Icon(
                            Icons.push_pin,
                            size: 12,
                            color: AppTokens.brand,
                          ),
                        Flexible(
                          child: Text(
                            conversation.displayName,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: theme.textTheme.titleMedium,
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: AppTokens.spaceXs),
                    Row(
                      children: [
                        if (conversation.muted)
                          const Padding(
                            padding: EdgeInsets.only(right: AppTokens.spaceXs),
                            child: Icon(
                              Icons.notifications_off_outlined,
                              size: 12,
                              color: AppTokens.inkFaint,
                            ),
                          ),
                        Expanded(
                          child: Text(
                            preview,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: theme.textTheme.bodySmall,
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
              const SizedBox(width: AppTokens.spaceSm),
              Column(
                crossAxisAlignment: CrossAxisAlignment.end,
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(time, style: theme.textTheme.labelSmall),
                  const SizedBox(height: AppTokens.spaceSm),
                  if (conversation.unreadCount > 0)
                    Container(
                      constraints: const BoxConstraints(minWidth: 20),
                      height: 20,
                      padding: const EdgeInsets.symmetric(horizontal: 6),
                      decoration: BoxDecoration(
                        color: conversation.muted
                            ? theme.colorScheme.surfaceContainerHighest
                            : theme.colorScheme.primary,
                        borderRadius: AppTokens.pillBorder,
                      ),
                      alignment: Alignment.center,
                      child: Text(
                        conversation.unreadCount > 99
                            ? '99+'
                            : '${conversation.unreadCount}',
                        style: TextStyle(
                          fontSize: AppTokens.caption,
                          color: conversation.muted
                              ? theme.colorScheme.onSurfaceVariant
                              : theme.colorScheme.onPrimary,
                        ),
                      ),
                    )
                  else
                    const SizedBox(height: 20),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }

  Color _colorOf(BuildContext context) {
    final value = conversation.peer?.avatarColorValue;
    if (value == null) return Theme.of(context).colorScheme.primary;
    return Color(value);
  }

  String _timeLabel(String? iso) {
    if (iso == null || iso.isEmpty) return '';
    final date = MessageTimeFormatter.date(iso);
    if (date == '今天') return MessageTimeFormatter.time(iso);
    if (date.isEmpty) return '';
    return date.replaceFirst('月', '/').replaceFirst('日', '');
  }

  /// 会话列表最后一条消息的媒体占位文案。
  String _mediaPlaceholder(String msgType) {
    if (msgType == 'recalled') return '消息已撤回';
    return switch (msgType) {
      'image' => '[图片]',
      'audio' => '[语音]',
      'video' => '[视频]',
      'sticker' => '[表情]',
      'file' => '[文件]',
      'chatcard' => '[聊天记录]',
      _ => conversation.lastMessagePreview ?? '暂无消息',
    };
  }
}
