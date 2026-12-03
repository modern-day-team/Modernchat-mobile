import '../../../../core/network/api_client.dart';

/// 站长后台远程数据源（REST /api/admin/**）。
class AdminRemoteDataSource {
  const AdminRemoteDataSource(this._apiClient);

  final ApiClient _apiClient;

  Future<Map<String, dynamic>> stats() async {
    final body = await _apiClient.get('/admin/stats');
    return body is Map ? Map<String, dynamic>.from(body) : <String, dynamic>{};
  }

  Future<Map<String, dynamic>> users({
    int page = 1,
    int pageSize = 20,
    String? keyword,
    String? role,
    String? status,
  }) async {
    final body = await _apiClient.get(
      '/admin/users',
      queryParameters: {
        'page': page,
        'pageSize': pageSize,
        'kw': ?keyword,
        'role': ?role,
        'status': ?status,
      },
    );
    return body is Map ? Map<String, dynamic>.from(body) : <String, dynamic>{};
  }

  Future<void> kick(int userId) =>
      _apiClient.post('/admin/users/$userId/kick');

  Future<void> ban(int userId, {required int days, String? reason}) =>
      _apiClient.post(
        '/admin/users/$userId/ban',
        data: {'days': days, 'reason': ?reason},
      );

  Future<void> unban(int userId) =>
      _apiClient.post('/admin/users/$userId/unban');

  Future<Map<String, dynamic>> resetPassword(int userId) async {
    final body = await _apiClient.post('/admin/users/$userId/reset-password');
    return body;
  }

  Future<List<Map<String, dynamic>>> plugins({int page = 1, int pageSize = 50}) async {
    final body = await _apiClient.get(
      '/admin/plugins',
      queryParameters: {'page': page, 'pageSize': pageSize},
    );
    final rows = body is Map ? body['plugins'] : null;
    if (rows is List) {
      return rows
          .whereType<Map>()
          .map((e) => Map<String, dynamic>.from(e))
          .toList();
    }
    return const [];
  }

  Future<void> globalDisablePlugin(String name, {required bool disabled}) =>
      _apiClient.post(
        '/admin/plugins/global-disable',
        data: {'name': name, 'disabled': disabled},
      );
}
