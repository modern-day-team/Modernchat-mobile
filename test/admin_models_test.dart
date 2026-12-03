// 站长后台模型解析回归：字段口径与主仓库 §3.2 一致。
import 'package:flutter_test/flutter_test.dart';
import 'package:modernchat_mobile/features/admin/domain/entities/admin_models.dart';

void main() {
  group('AdminStats', () {
    test('按分组解析 users/conversations/messages/plugins', () {
      final stats = AdminStats.fromJson(<String, dynamic>{
        'users': {'total': 12, 'today': 2, 'banned': 1, 'admins': 1},
        'conversations': {'single': 30, 'group': 5},
        'messages': {'total': 900, 'today': 40},
        'plugins': {'installed': 3, 'enabled': 2, 'disabled': 1},
        'online': 7,
        'uptimeSeconds': 3661,
        'goVersion': 'go1.26.0',
      });

      expect(stats.userTotal, equals(12));
      expect(stats.userToday, equals(2));
      expect(stats.userBanned, equals(1));
      expect(stats.userAdmins, equals(1));
      expect(stats.convSingle, equals(30));
      expect(stats.convGroup, equals(5));
      expect(stats.messageTotal, equals(900));
      expect(stats.messageToday, equals(40));
      expect(stats.pluginInstalled, equals(3));
      expect(stats.pluginEnabled, equals(2));
      expect(stats.pluginDisabled, equals(1));
      expect(stats.online, equals(7));
      expect(stats.uptimeSeconds, equals(3661));
      expect(stats.goVersion, equals('go1.26.0'));
    });

    test('缺字段时按 0 兜底（不抛异常）', () {
      final stats = AdminStats.fromJson(<String, dynamic>{});
      expect(stats.userTotal, equals(0));
      expect(stats.goVersion, equals(''));
    });
  });

  group('AdminUserRow', () {
    test('解析角色与封禁态', () {
      final row = AdminUserRow.fromJson(<String, dynamic>{
        'id': 7,
        'username': 'xiaoming',
        'nickname': '小明',
        'avatarColor': '#0052D9',
        'role': 'admin',
        'createdAt': '2026-01-01T00:00:00Z',
        'bannedUntil': null,
      });
      expect(row.id, equals(7));
      expect(row.username, equals('xiaoming'));
      expect(row.isAdmin, isTrue);
      expect(row.isBanned, isFalse);
    });

    test('未来时间的 bannedUntil 视为封禁中', () {
      final row = AdminUserRow.fromJson(<String, dynamic>{
        'id': 8,
        'role': 'user',
        'bannedUntil': '2999-01-01T00:00:00Z',
      });
      expect(row.isBanned, isTrue);
      expect(row.isAdmin, isFalse);
    });
  });

  group('AdminPluginRow', () {
    test('解析聚合计数与全局下架标记', () {
      final row = AdminPluginRow.fromJson(<String, dynamic>{
        'name': 'weather-demo',
        'version': '1.0.0',
        'installCount': 5,
        'enabledCount': 3,
        'globalDisabled': true,
        'createdAt': '2026-01-01T00:00:00Z',
      });
      expect(row.name, equals('weather-demo'));
      expect(row.installCount, equals(5));
      expect(row.enabledCount, equals(3));
      expect(row.globalDisabled, isTrue);
    });
  });
}
