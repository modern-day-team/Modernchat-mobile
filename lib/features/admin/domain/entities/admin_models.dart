import '../../../../core/model/json_helpers.dart';

/// 站长用户分页结果（GET /api/admin/users）。
class AdminUserPage {
  const AdminUserPage({
    required this.users,
    required this.total,
    required this.page,
    required this.pageSize,
  });

  final List<AdminUserRow> users;
  final int total;
  final int page;
  final int pageSize;
}

/// 站长后台概览统计（GET /api/admin/stats）。
class AdminStats {
  const AdminStats({
    required this.userTotal,
    required this.userToday,
    required this.userBanned,
    required this.userAdmins,
    required this.convSingle,
    required this.convGroup,
    required this.messageTotal,
    required this.messageToday,
    required this.pluginInstalled,
    required this.pluginEnabled,
    required this.pluginDisabled,
    required this.online,
    required this.uptimeSeconds,
    required this.goVersion,
  });

  final int userTotal;
  final int userToday;
  final int userBanned;
  final int userAdmins;
  final int convSingle;
  final int convGroup;
  final int messageTotal;
  final int messageToday;
  final int pluginInstalled;
  final int pluginEnabled;
  final int pluginDisabled;
  final int online;
  final int uptimeSeconds;
  final String goVersion;

  factory AdminStats.fromJson(Map<String, dynamic> json) {
    final users = json['users'] is Map ? Map<String, dynamic>.from(json['users'] as Map) : <String, dynamic>{};
    final convs = json['conversations'] is Map
        ? Map<String, dynamic>.from(json['conversations'] as Map)
        : <String, dynamic>{};
    final msgs = json['messages'] is Map ? Map<String, dynamic>.from(json['messages'] as Map) : <String, dynamic>{};
    final plugins = json['plugins'] is Map ? Map<String, dynamic>.from(json['plugins'] as Map) : <String, dynamic>{};
    return AdminStats(
      userTotal: asInt(users['total']),
      userToday: asInt(users['today']),
      userBanned: asInt(users['banned']),
      userAdmins: asInt(users['admins']),
      convSingle: asInt(convs['single']),
      convGroup: asInt(convs['group']),
      messageTotal: asInt(msgs['total']),
      messageToday: asInt(msgs['today']),
      pluginInstalled: asInt(plugins['installed']),
      pluginEnabled: asInt(plugins['enabled']),
      pluginDisabled: asInt(plugins['disabled']),
      online: asInt(json['online']),
      uptimeSeconds: asInt(json['uptimeSeconds']),
      goVersion: asString(json['goVersion']),
    );
  }
}

/// 站长用户行（GET /api/admin/users；User 字段 + createdAt）。
class AdminUserRow {
  const AdminUserRow({
    required this.id,
    required this.username,
    required this.nickname,
    required this.avatarColor,
    required this.role,
    required this.createdAt,
    this.bannedUntil,
    this.banReason,
  });

  final int id;
  final String username;
  final String nickname;
  final String avatarColor;
  final String role;
  final String createdAt;
  final String? bannedUntil;
  final String? banReason;

  bool get isAdmin => role == 'admin';

  bool get isBanned =>
      bannedUntil != null &&
      DateTime.tryParse(bannedUntil!)?.isAfter(DateTime.now()) == true;

  factory AdminUserRow.fromJson(Map<String, dynamic> json) {
    return AdminUserRow(
      id: asInt(json['id']),
      username: asString(json['username']),
      nickname: asString(json['nickname']),
      avatarColor: asString(json['avatarColor']),
      role: asString(json['role'], 'user'),
      createdAt: asString(json['createdAt']),
      bannedUntil: json['bannedUntil'] as String?,
      banReason: json['banReason'] as String?,
    );
  }
}

/// 站长插件聚合行（GET /api/admin/plugins，按 name 聚合）。
class AdminPluginRow {
  const AdminPluginRow({
    required this.name,
    required this.version,
    required this.installCount,
    required this.enabledCount,
    required this.globalDisabled,
    required this.createdAt,
  });

  final String name;
  final String version;
  final int installCount;
  final int enabledCount;
  final bool globalDisabled;
  final String createdAt;

  factory AdminPluginRow.fromJson(Map<String, dynamic> json) {
    return AdminPluginRow(
      name: asString(json['name']),
      version: asString(json['version']),
      installCount: asInt(json['installCount']),
      enabledCount: asInt(json['enabledCount']),
      globalDisabled: asBool(json['globalDisabled']),
      createdAt: asString(json['createdAt']),
    );
  }
}

/// 随机重置密码结果（POST /api/admin/users/:id/reset-password）。
class AdminResetPassword {
  const AdminResetPassword({required this.newPassword});

  final String newPassword;

  factory AdminResetPassword.fromJson(Map<String, dynamic> json) {
    return AdminResetPassword(newPassword: asString(json['newPassword']));
  }
}
