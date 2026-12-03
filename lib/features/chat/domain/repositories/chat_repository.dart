import 'dart:io';

import '../../../../core/model/models.dart';

class MessagePage {
  const MessagePage({
    required this.messages,
    required this.hasMore,
  });

  final List<Message> messages;
  final bool hasMore;
}

abstract interface class ChatRepository {
  Future<List<Conversation>> listConversations();
  Future<List<Conversation>> searchConversations(String keyword);
  Future<Conversation> createSingle(int toUserId);
  Future<Conversation> createGroup(String name);
  Future<void> renameGroup(int conversationId, String name);
  Future<void> updatePrefs(
    int conversationId, {
    bool? pinned,
    bool? muted,
    bool? archived,
  });
  Future<void> markRead(int conversationId, int upToId);
  Future<MessagePage> fetchMessages(
    int conversationId, {
    int? beforeId,
    int? afterId,
    int limit = 30,
  });
  Future<void> deleteMessage(int conversationId, int messageId);
  Future<List<ConversationMember>> listMembers(int conversationId);

  // ---- 群管理 ----
  Future<void> inviteMembers(int conversationId, List<int> userIds);
  Future<void> kickMember(int conversationId, int userId);
  Future<void> setAdmin(int conversationId, int userId, bool admin);
  Future<void> muteMember(int conversationId, int userId, int minutes);
  Future<void> setMuteAll(int conversationId, bool muted);
  Future<void> transferOwner(int conversationId, int userId);
  Future<void> setAnnouncement(int conversationId, String content);
  Future<void> leaveGroup(int conversationId);

  // ---- 群文件 ----
  Future<List<ConversationFile>> listFiles(int conversationId);
  Future<ConversationFile> addFile(
    int conversationId, {
    required String name,
    required String url,
    required int size,
  });
  Future<void> removeFile(int fileId);

  // ---- 媒体上传 ----
  Future<UploadResult> uploadMedia({
    required String kind,
    required File file,
    void Function(int sent, int total)? onProgress,
  });

  // ---- 消息搜索 / 收藏 ----
  Future<List<SearchHit>> searchMessages(String keyword, {int? convId});
  Future<List<FavoriteItem>> listFavorites();
  Future<void> addFavorite(int messageId);
  Future<void> removeFavorite(int messageId);
}
