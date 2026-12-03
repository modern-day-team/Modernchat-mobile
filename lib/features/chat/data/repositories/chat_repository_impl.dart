import 'dart:io';

import '../../../../core/model/models.dart';
import '../../domain/repositories/chat_repository.dart';
import '../datasources/chat_remote_datasource.dart';

class ChatRepositoryImpl implements ChatRepository {
  const ChatRepositoryImpl(this._remote);

  final ChatRemoteDataSource _remote;

  @override
  Future<List<Conversation>> listConversations() => _remote.listConversations();

  @override
  Future<List<Conversation>> searchConversations(String keyword) =>
      _remote.searchConversations(keyword);

  @override
  Future<Conversation> createSingle(int toUserId) =>
      _remote.createSingle(toUserId);

  @override
  Future<Conversation> createGroup(String name) => _remote.createGroup(name);

  @override
  Future<void> renameGroup(int conversationId, String name) =>
      _remote.renameGroup(conversationId, name);

  @override
  Future<void> updatePrefs(
    int conversationId, {
    bool? pinned,
    bool? muted,
    bool? archived,
  }) =>
      _remote.updatePrefs(
        conversationId,
        pinned: pinned,
        muted: muted,
        archived: archived,
      );

  @override
  Future<void> markRead(int conversationId, int upToId) =>
      _remote.markRead(conversationId, upToId);

  @override
  Future<MessagePage> fetchMessages(
    int conversationId, {
    int? beforeId,
    int? afterId,
    int limit = 30,
  }) async {
    final body = await _remote.fetchMessages(
      conversationId,
      beforeId: beforeId,
      afterId: afterId,
      limit: limit,
    );
    final rawMessages = body['messages'];
    final messages = rawMessages is List
        ? rawMessages
            .whereType<Map>()
            .map((e) => Message.fromJson(Map<String, dynamic>.from(e)))
            .toList()
        : <Message>[];
    return MessagePage(
      messages: messages,
      hasMore: asBool(body['hasMore']),
    );
  }

  @override
  Future<void> deleteMessage(int conversationId, int messageId) =>
      _remote.deleteMessage(conversationId, messageId);

  @override
  Future<List<ConversationMember>> listMembers(int conversationId) =>
      _remote.listMembers(conversationId);

  @override
  Future<void> inviteMembers(int conversationId, List<int> userIds) =>
      _remote.inviteMembers(conversationId, userIds);

  @override
  Future<void> kickMember(int conversationId, int userId) =>
      _remote.kickMember(conversationId, userId);

  @override
  Future<void> setAdmin(int conversationId, int userId, bool admin) =>
      _remote.setAdmin(conversationId, userId, admin);

  @override
  Future<void> muteMember(int conversationId, int userId, int minutes) =>
      _remote.muteMember(conversationId, userId, minutes);

  @override
  Future<void> setMuteAll(int conversationId, bool muted) =>
      _remote.setMuteAll(conversationId, muted);

  @override
  Future<void> transferOwner(int conversationId, int userId) =>
      _remote.transferOwner(conversationId, userId);

  @override
  Future<void> setAnnouncement(int conversationId, String content) =>
      _remote.setAnnouncement(conversationId, content);

  @override
  Future<void> leaveGroup(int conversationId) =>
      _remote.leaveGroup(conversationId);

  @override
  Future<List<ConversationFile>> listFiles(int conversationId) =>
      _remote.listFiles(conversationId);

  @override
  Future<ConversationFile> addFile(
    int conversationId, {
    required String name,
    required String url,
    required int size,
  }) =>
      _remote.addFile(
        conversationId,
        name: name,
        url: url,
        size: size,
      );

  @override
  Future<void> removeFile(int fileId) => _remote.removeFile(fileId);

  @override
  Future<UploadResult> uploadMedia({
    required String kind,
    required File file,
    void Function(int sent, int total)? onProgress,
  }) =>
      _remote.uploadMedia(kind: kind, file: file, onProgress: onProgress);

  @override
  Future<List<SearchHit>> searchMessages(String keyword, {int? convId}) =>
      _remote.searchMessages(keyword, convId: convId);

  @override
  Future<List<FavoriteItem>> listFavorites() => _remote.listFavorites();

  @override
  Future<void> addFavorite(int messageId) => _remote.addFavorite(messageId);

  @override
  Future<void> removeFavorite(int messageId) =>
      _remote.removeFavorite(messageId);
}
