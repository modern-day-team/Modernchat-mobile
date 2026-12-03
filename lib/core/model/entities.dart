import 'json_helpers.dart';
import 'user.dart';

class FriendItem {
  const FriendItem({
    required this.id,
    required this.friend,
    required this.status,
    required this.createdAt,
  });

  final int id;
  final UserSummary friend;
  final int status;
  final String createdAt;

  bool get accepted => status == 1;

  factory FriendItem.fromJson(Map<String, dynamic> json) {
    final friend = json['friend'];
    return FriendItem(
      id: asInt(json['id']),
      friend: friend is Map
          ? UserSummary.fromJson(Map<String, dynamic>.from(friend))
          : UserSummary(id: 0, username: '', nickname: '', avatarColor: '#0052d9'),
      status: asInt(json['status']),
      createdAt: asString(json['createdAt']),
    );
  }
}

class FriendRequestItem extends FriendItem {
  FriendRequestItem({
    required super.id,
    required super.friend,
    required super.status,
    required super.createdAt,
  });

  factory FriendRequestItem.fromJson(Map<String, dynamic> json) {
    final from = json['from'] ?? json['user'] ?? json['friend'];
    return FriendRequestItem(
      id: asInt(json['id'] ?? json['requestId']),
      friend: from is Map
          ? UserSummary.fromJson(Map<String, dynamic>.from(from))
          : UserSummary(id: 0, username: '', nickname: '', avatarColor: '#0052d9'),
      status: asInt(json['status']),
      createdAt: asString(json['createdAt']),
    );
  }
}

class SiteConfig {
  const SiteConfig({
    required this.name,
    required this.allowRegister,
    required this.maintenanceMode,
    required this.requireInviteCode,
    required this.requireEmailVerify,
    this.maintenanceMessage,
    this.maxMessageLength = 2000,
    this.recallMinutes = 2,
    this.maxGroupMembers = 200,
  });

  final String name;
  final bool allowRegister;
  final bool maintenanceMode;
  final String? maintenanceMessage;
  final bool requireInviteCode;
  final bool requireEmailVerify;
  final int maxMessageLength;
  final int recallMinutes;
  final int maxGroupMembers;

  factory SiteConfig.fromJson(Map<String, dynamic> json) {
    return SiteConfig(
      name: asString(json['name'], 'ModernChat'),
      allowRegister: asBool(json['allowRegister']),
      maintenanceMode: asBool(json['maintenanceMode']),
      maintenanceMessage: json['maintenanceMessage'] as String?,
      requireInviteCode: asBool(json['requireInviteCode']),
      requireEmailVerify: asBool(json['requireEmailVerify']),
      maxMessageLength: asInt(json['maxMessageLength'], 2000),
      recallMinutes: asInt(json['recallMinutes'], 2),
      maxGroupMembers: asInt(json['maxGroupMembers'], 200),
    );
  }
}

class SearchHit {
  const SearchHit({
    required this.messageId,
    required this.conversationId,
    required this.convType,
    required this.convName,
    required this.senderId,
    required this.senderNickname,
    required this.msgType,
    required this.content,
    required this.createdAt,
  });

  final int messageId;
  final int conversationId;
  final int convType;
  final String convName;
  final int senderId;
  final String senderNickname;
  final String msgType;
  final String content;
  final String createdAt;

  factory SearchHit.fromJson(Map<String, dynamic> json) {
    return SearchHit(
      messageId: asInt(json['messageId']),
      conversationId: asInt(json['conversationId']),
      convType: asInt(json['convType']),
      convName: asString(json['convName']),
      senderId: asInt(json['senderId']),
      senderNickname: asString(json['senderNickname']),
      msgType: asString(json['msgType']),
      content: asString(json['content']),
      createdAt: asString(json['createdAt']),
    );
  }

  /// 消息展示占位（媒体给 [图片] 等）。
  String get previewText {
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
      default:
        return content;
    }
  }
}

/// 群文件条目（GET /api/conversations/:id/files）。
class ConversationFile {
  const ConversationFile({
    required this.id,
    required this.conversationId,
    required this.uploaderId,
    required this.uploaderName,
    required this.name,
    required this.url,
    required this.size,
    required this.createdAt,
  });

  final int id;
  final int conversationId;
  final int uploaderId;
  final String uploaderName;
  final String name;
  final String url;
  final int size;
  final String createdAt;

  factory ConversationFile.fromJson(Map<String, dynamic> json) {
    return ConversationFile(
      id: asInt(json['id']),
      conversationId: asInt(json['conversationId']),
      uploaderId: asInt(json['uploaderId']),
      uploaderName: asString(json['uploaderName']),
      name: asString(json['name']),
      url: asString(json['url']),
      size: asInt(json['size']),
      createdAt: asString(json['createdAt']),
    );
  }
}

/// 收藏夹条目（GET /api/favorites）。
class FavoriteItem {
  const FavoriteItem({
    required this.messageId,
    required this.conversationId,
    required this.convType,
    required this.convName,
    required this.senderId,
    required this.senderNickname,
    required this.msgType,
    required this.content,
    required this.isRecalled,
    required this.createdAt,
    required this.favoritedAt,
  });

  final int messageId;
  final int conversationId;
  final int convType;
  final String convName;
  final int senderId;
  final String senderNickname;
  final String msgType;
  final String content;
  final bool isRecalled;
  final String createdAt;
  final String favoritedAt;

  factory FavoriteItem.fromJson(Map<String, dynamic> json) {
    return FavoriteItem(
      messageId: asInt(json['messageId']),
      conversationId: asInt(json['conversationId']),
      convType: asInt(json['convType']),
      convName: asString(json['convName']),
      senderId: asInt(json['senderId']),
      senderNickname: asString(json['senderNickname']),
      msgType: asString(json['msgType']),
      content: asString(json['content']),
      isRecalled: asBool(json['isRecalled']),
      createdAt: asString(json['createdAt']),
      favoritedAt: asString(json['favoritedAt']),
    );
  }
}

/// 上传接口响应（POST /api/upload）：消息正文只存 url。
class UploadResult {
  const UploadResult({
    required this.kind,
    required this.size,
    required this.url,
  });

  final String kind;
  final int size;
  final String url;

  factory UploadResult.fromJson(Map<String, dynamic> json) {
    return UploadResult(
      kind: asString(json['kind']),
      size: asInt(json['size']),
      url: asString(json['url']),
    );
  }
}
