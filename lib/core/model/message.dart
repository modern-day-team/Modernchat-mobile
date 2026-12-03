import 'json_helpers.dart';

/// 单条消息上某个表情的聚合视图（服务端随历史分页下发，随 reaction 帧增量维护）。
class MessageReactionView {
  const MessageReactionView({
    required this.emoji,
    required this.count,
    required this.mine,
  });

  final String emoji;
  final int count;
  final bool mine;

  factory MessageReactionView.fromJson(Map<String, dynamic> json) {
    return MessageReactionView(
      emoji: asString(json['emoji']),
      count: asInt(json['count']),
      mine: asBool(json['mine']),
    );
  }

  Map<String, dynamic> toJson() => {'emoji': emoji, 'count': count, 'mine': mine};
}

class MessageReaction {
  const MessageReaction({
    required this.userId,
    required this.emoji,
  });

  final int userId;
  final String emoji;

  factory MessageReaction.fromJson(Map<String, dynamic> json) {
    return MessageReaction(
      userId: asInt(json['userId']),
      emoji: asString(json['emoji']),
    );
  }
}

class MessageReplyTo {
  const MessageReplyTo({
    required this.id,
    required this.senderId,
    required this.content,
    this.senderNickname = '',
    this.msgType = 'text',
    this.isRecalled = false,
  });

  final int id;
  final int senderId;
  final String content;
  final String senderNickname;
  final String msgType;
  final bool isRecalled;

  factory MessageReplyTo.fromJson(Map<String, dynamic> json) {
    return MessageReplyTo(
      id: asInt(json['id']),
      senderId: asInt(json['senderId']),
      content: asString(json['content']),
      senderNickname: asString(json['senderNickname']),
      msgType: asString(json['msgType'], 'text'),
      isRecalled: asBool(json['isRecalled']),
    );
  }
}

class Message {
  const Message({
    required this.id,
    required this.conversationId,
    required this.senderId,
    required this.clientMsgId,
    required this.msgType,
    required this.content,
    required this.createdAt,
    this.isRecalled = false,
    this.recalledAt,
    this.editedAt,
    this.replyToId,
    this.replyTo,
    this.mentions = const [],
    this.reactions = const [],
    this.adminDeletedAt,
    this.forwarded = false,
    this.pending = false,
    this.failed = false,
  });

  final int id;
  final int conversationId;
  final int senderId;
  final String clientMsgId;
  final String msgType;
  final String content;
  final String createdAt;
  final bool isRecalled;
  final String? recalledAt;
  final String? editedAt;
  final int? replyToId;
  final MessageReplyTo? replyTo;
  final List<int> mentions;
  /// 聚合表情回应（REST 与 WS 都按 ReactionView 口径；旧版按 user 列表兼容）
  final List<MessageReactionView> reactions;
  final String? adminDeletedAt;
  /// 转发来的消息（气泡上标注「转发」）
  final bool forwarded;
  /// 本地状态：已发出未确认（乐观消息）
  final bool pending;
  /// 本地状态：发送失败（可点击重发）
  final bool failed;

  bool get isText => msgType == 'text';
  bool get isImage => msgType == 'image';
  bool get isMedia => const {'image', 'audio', 'video', 'sticker'}.contains(msgType);
  bool get isAudio => msgType == 'audio';
  bool get isVideo => msgType == 'video';

  /// 消息展示占位（会话列表/引用块用）：媒体消息给 [图片] 等占位。
  String get previewText {
    if (isRecalled) return '消息已撤回';
    switch (msgType) {
      case 'image':
        return '[图片]';
      case 'audio':
        return '[语音]';
      case 'video':
        return '[视频]';
      case 'sticker':
        return '[表情]';
      case 'file':
        return '[文件]';
      case 'chatcard':
        return '[聊天记录]';
      default:
        return content;
    }
  }

  /// 附件完整 URL（content 为站内相对地址 /uploads/... 时拼上 API host）。
  String attachmentUrl(String apiBase) {
    if (content.startsWith('http')) return content;
    return '$apiBase$content';
  }

  Message copyWith({
    int? id,
    String? msgType,
    String? content,
    bool? isRecalled,
    String? recalledAt,
    String? editedAt,
    List<MessageReactionView>? reactions,
    bool? forwarded,
    bool? pending,
    bool? failed,
    MessageReplyTo? replyTo,
  }) {
    return Message(
      id: id ?? this.id,
      conversationId: conversationId,
      senderId: senderId,
      clientMsgId: clientMsgId,
      msgType: msgType ?? this.msgType,
      content: content ?? this.content,
      createdAt: createdAt,
      isRecalled: isRecalled ?? this.isRecalled,
      recalledAt: recalledAt ?? this.recalledAt,
      editedAt: editedAt ?? this.editedAt,
      replyToId: replyToId ?? replyToId,
      replyTo: replyTo ?? this.replyTo,
      mentions: mentions,
      reactions: reactions ?? this.reactions,
      adminDeletedAt: adminDeletedAt,
      forwarded: forwarded ?? this.forwarded,
      pending: pending ?? this.pending,
      failed: failed ?? this.failed,
    );
  }

  factory Message.fromJson(Map<String, dynamic> json) {
    final reply = json['replyTo'];
    final from = json['from'];
    return Message(
      id: asInt(json['id']),
      // REST 消息用 conversationId/senderId；WS message 帧用 convId/from.id（见
      // contracts/ws-frames.json），这里两种口径都接受。
      conversationId: asInt(json['conversationId'] ?? json['convId']),
      senderId: asInt(
        json['senderId'] ?? (from is Map ? from['id'] : null),
      ),
      clientMsgId: asString(json['clientMsgId']),
      msgType: asString(json['msgType'], 'text'),
      content: asString(json['content']),
      createdAt: asString(json['createdAt']),
      isRecalled: asBool(json['isRecalled']),
      recalledAt: json['recalledAt'] as String?,
      editedAt: json['editedAt'] as String?,
      replyToId: asIntOrNull(json['replyToId']),
      replyTo: reply is Map
          ? MessageReplyTo.fromJson(Map<String, dynamic>.from(reply))
          : null,
      mentions: asIntList(json['mentions']),
      reactions: asList(json['reactions'], MessageReactionView.fromJson),
      adminDeletedAt: json['adminDeletedAt'] as String?,
      forwarded: asBool(json['forwarded']),
    );
  }
}
