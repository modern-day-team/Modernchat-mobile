import '../entities/admin_models.dart';

/// 站长后台仓储抽象（presentation 只依赖此接口）。
abstract interface class AdminRepository {
  Future<AdminStats> stats();
  Future<AdminUserPage> users({
    int page = 1,
    int pageSize = 20,
    String? keyword,
    String? role,
    String? status,
  });
  Future<void> kick(int userId);
  Future<void> ban(int userId, {required int days, String? reason});
  Future<void> unban(int userId);
  Future<AdminResetPassword> resetPassword(int userId);
  Future<List<AdminPluginRow>> plugins({int page = 1, int pageSize = 50});
  Future<void> globalDisablePlugin(String name, {required bool disabled});
}
