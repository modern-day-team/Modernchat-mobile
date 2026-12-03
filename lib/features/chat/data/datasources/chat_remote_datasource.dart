import 'dart:io';

import '../../../../core/model/models.dart';
import '../../../../core/network/api_client.dart';

class ChatRemoteDataSource {
  const ChatRemoteDataSource(this._apiClient);

  final ApiClient _apiClient;

  Future<List<Conversation>> listConversations() async {
    final body = await _apiClient.get('/conversations');
    return _conversations(body);
  }

  Future<List<Conversation>> searchConversations(String keyword) async {
    final body = await _apiClient.get(
      '/conversations/search',
      queryParameters: {'kw': keyword},
    );
    return _conversations(body);
  }

  Future<Conversation> createSingle(int toUserId) async {
    final body = await _apiClient.post(
      '/conversations/single',
      data: {'toUserId': toUserId},
    );
    return Conversation.fromJson(body);
  }

  Future<Conversation> createGroup(String name) async {
    final body = await _apiClient.post(
      '/conversations/group',
      data: {'name': name},
    );
    return Conversation.fromJson(body);
  }

  Future<void> renameGroup(int conversationId, String name) =>
      _apiClient.patch('/conversations/$conversationId', data: {'name': name});

  Future<void> updatePrefs(
    int conversationId, {
    bool? pinned,
    bool? muted,
    bool? archived,
  }) =>
      _apiClient.patch(
        '/conversations/$conversationId/prefs',
        data: {
          'pinned': ?pinned,
          'muted': ?muted,
          'archived': ?archived,
        },
      );

  Future<void> markRead(int conversationId, int upToId) =>
      _apiClient.post(
        '/conversations/$conversationId/read',
        data: {'upToId': upToId},
      );

  Future<Map<String, dynamic>> fetchMessages(
    int conversationId, {
    int? beforeId,
    int? afterId,
    int limit = 30,
  }) async {
    final body = await _apiClient.get(
      '/conversations/$conversationId/messages',
      queryParameters: {
        'beforeId': ?beforeId,
        'afterId': ?afterId,
        'limit': limit,
      },
    );
    if (body is! Map) return {};
    return Map<String, dynamic>.from(body);
  }

  Future<void> deleteMessage(int conversationId, int messageId) =>
      _apiClient.delete('/conversations/$conversationId/messages/$messageId');

  Future<List<ConversationMember>> listMembers(int conversationId) async {
    final body = await _apiClient.get('/conversations/$conversationId/members');
    return _members(body);
  }

  // ---- 群管理 ----

  Future<void> inviteMembers(int conversationId, List<int> userIds) =>
      _apiClient.post(
        '/conversations/$conversationId/invite',
        data: {'userIds': userIds},
      );

  Future<void> kickMember(int conversationId, int userId) => _apiClient.post(
        '/conversations/$conversationId/kick',
        data: {'userId': userId},
      );

  Future<void> setAdmin(int conversationId, int userId, bool admin) =>
      _apiClient.post(
        '/conversations/$conversationId/admin',
        data: {'userId': userId, 'admin': admin},
      );

  /// minutes=0 解除禁言。
  Future<void> muteMember(int conversationId, int userId, int minutes) =>
      _apiClient.post(
        '/conversations/$conversationId/mute',
        data: {'userId': userId, 'minutes': minutes},
      );

  Future<void> setMuteAll(int conversationId, bool muted) => _apiClient.post(
        '/conversations/$conversationId/mute-all',
        data: {'muted': muted},
      );

  Future<void> transferOwner(int conversationId, int userId) =>
      _apiClient.post(
        '/conversations/$conversationId/transfer',
        data: {'userId': userId},
      );

  /// content 空串撤销公告。
  Future<void> setAnnouncement(int conversationId, String content) =>
      _apiClient.put(
        '/conversations/$conversationId/announcement',
        data: {'content': content},
      );

  Future<void> leaveGroup(int conversationId) =>
      _apiClient.post('/conversations/$conversationId/leave');

  // ---- 群文件 ----

  Future<List<ConversationFile>> listFiles(int conversationId) async {
    final body = await _apiClient.get('/conversations/$conversationId/files');
    if (body is List) {
      return body
          .whereType<Map>()
          .map((e) => ConversationFile.fromJson(Map<String, dynamic>.from(e)))
          .toList();
    }
    return const [];
  }

  Future<ConversationFile> addFile(
    int conversationId, {
    required String name,
    required String url,
    required int size,
  }) async {
    final body = await _apiClient.post(
      '/conversations/$conversationId/files',
      data: {'name': name, 'url': url, 'size': size},
    );
    return ConversationFile.fromJson(body);
  }

  Future<void> removeFile(int fileId) => _apiClient.delete('/files/$fileId');

  // ---- 媒体上传 ----

  /// 上传媒体文件拿站内 URL（消息正文只存 URL）。
  Future<UploadResult> uploadMedia({
    required String kind,
    required File file,
    void Function(int sent, int total)? onProgress,
  }) async {
    final body = await _apiClient.upload(
      path: '/upload',
      file: file,
      fieldName: 'file',
      queryParameters: {'kind': kind},
      onSendProgress: onProgress,
    );
    return UploadResult.fromJson(body);
  }

  // ---- 消息搜索 / 收藏 ----

  Future<List<SearchHit>> searchMessages(String keyword, {int? convId}) async {
    final body = await _apiClient.get(
      '/search/messages',
      queryParameters: {'kw': keyword, 'convId': ?convId, 'limit': 30},
    );
    if (body is List) {
      return body
          .whereType<Map>()
          .map((e) => SearchHit.fromJson(Map<String, dynamic>.from(e)))
          .toList();
    }
    return const [];
  }

  Future<List<FavoriteItem>> listFavorites() async {
    final body = await _apiClient.get('/favorites', queryParameters: {'limit': 200});
    if (body is List) {
      return body
          .whereType<Map>()
          .map((e) => FavoriteItem.fromJson(Map<String, dynamic>.from(e)))
          .toList();
    }
    return const [];
  }

  Future<void> addFavorite(int messageId) =>
      _apiClient.post('/messages/$messageId/favorite');

  Future<void> removeFavorite(int messageId) =>
      _apiClient.delete('/messages/$messageId/favorite');

  Future<bool> isFavorited(int messageId) async {
    final favorites = await listFavorites();
    return favorites.any((f) => f.messageId == messageId);
  }

  List<ConversationMember> _members(dynamic body) {
    if (body is List) {
      return body
          .whereType<Map>()
          .map((e) => ConversationMember.fromJson(Map<String, dynamic>.from(e)))
          .toList();
    }
    final map = body is Map ? Map<String, dynamic>.from(body) : <String, dynamic>{};
    final members = map['members'];
    if (members is List) {
      return members
          .whereType<Map>()
          .map((e) => ConversationMember.fromJson(Map<String, dynamic>.from(e)))
          .toList();
    }
    return const [];
  }

  List<Conversation> _conversations(dynamic body) {
    if (body is! List) return const [];
    return body
        .whereType<Map>()
        .map((e) => Conversation.fromJson(Map<String, dynamic>.from(e)))
        .toList();
  }
}
