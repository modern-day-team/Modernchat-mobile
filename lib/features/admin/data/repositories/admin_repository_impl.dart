import '../../../../core/model/json_helpers.dart';
import '../../domain/entities/admin_models.dart';
import '../../domain/repositories/admin_repository.dart';
import '../datasources/admin_remote_datasource.dart';

class AdminRepositoryImpl implements AdminRepository {
  const AdminRepositoryImpl(this._remote);

  final AdminRemoteDataSource _remote;

  @override
  Future<AdminStats> stats() async => AdminStats.fromJson(await _remote.stats());

  @override
  Future<AdminUserPage> users({
    int page = 1,
    int pageSize = 20,
    String? keyword,
    String? role,
    String? status,
  }) async {
    final body = await _remote.users(
      page: page,
      pageSize: pageSize,
      keyword: keyword,
      role: role,
      status: status,
    );
    final rows = body['users'];
    return AdminUserPage(
      users: rows is List
          ? rows
              .whereType<Map>()
              .map((e) => AdminUserRow.fromJson(Map<String, dynamic>.from(e)))
              .toList()
          : <AdminUserRow>[],
      total: asInt(body['total']),
      page: asInt(body['page'], 1),
      pageSize: asInt(body['pageSize'], 20),
    );
  }

  @override
  Future<void> kick(int userId) => _remote.kick(userId);

  @override
  Future<void> ban(int userId, {required int days, String? reason}) =>
      _remote.ban(userId, days: days, reason: reason);

  @override
  Future<void> unban(int userId) => _remote.unban(userId);

  @override
  Future<AdminResetPassword> resetPassword(int userId) async =>
      AdminResetPassword.fromJson(await _remote.resetPassword(userId));

  @override
  Future<List<AdminPluginRow>> plugins({int page = 1, int pageSize = 50}) async {
    final rows = await _remote.plugins(page: page, pageSize: pageSize);
    return rows.map(AdminPluginRow.fromJson).toList();
  }

  @override
  Future<void> globalDisablePlugin(String name, {required bool disabled}) =>
      _remote.globalDisablePlugin(name, disabled: disabled);
}
