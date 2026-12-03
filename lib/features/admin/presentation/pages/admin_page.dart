import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../../core/theme/app_tokens.dart';
import '../../../../core/ui/ui.dart';
import '../../../../di/repository_providers.dart' show adminRepositoryProvider;
import '../../domain/entities/admin_models.dart';
import '../providers/admin_providers.dart';

/// 站长后台：概览统计 / 用户管理（封禁/解封/踢线/重置密码）/ 插件全局下架。
/// 入口在设置页（仅 admin 角色可见）。
class AdminPage extends ConsumerStatefulWidget {
  const AdminPage({super.key});

  @override
  ConsumerState<AdminPage> createState() => _AdminPageState();
}

class _AdminPageState extends ConsumerState<AdminPage>
    with SingleTickerProviderStateMixin {
  late final TabController _tabs = TabController(length: 3, vsync: this);
  final _kwController = TextEditingController();
  String _statusFilter = '';

  @override
  void dispose() {
    _tabs.dispose();
    _kwController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Scaffold(
      appBar: AppBar(
        title: const Text('站长后台'),
        bottom: TabBar(
          controller: _tabs,
          tabs: const [
            Tab(text: '概览'),
            Tab(text: '用户'),
            Tab(text: '插件'),
          ],
        ),
      ),
      body: TabBarView(
        controller: _tabs,
        children: [
          _statsTab(theme),
          _usersTab(theme),
          _pluginsTab(theme),
        ],
      ),
    );
  }

  // ---- 概览 ----

  Widget _statsTab(ThemeData theme) {
    final stats = ref.watch(adminStatsProvider);
    return stats.when(
      data: (s) => RefreshIndicator(
        onRefresh: () => ref.read(adminStatsProvider.notifier).refresh(),
        child: ListView(
          padding: const EdgeInsets.all(AppTokens.spaceMd),
          children: [
            _statGrid(theme, [
              ('用户总数', s.userTotal),
              ('今日新增', s.userToday),
              ('在线', s.online),
              ('封禁中', s.userBanned),
            ]),
            const SizedBox(height: AppTokens.spaceSm),
            _statGrid(theme, [
              ('单聊会话', s.convSingle),
              ('群聊会话', s.convGroup),
              ('消息总数', s.messageTotal),
              ('今日消息', s.messageToday),
            ]),
            const SizedBox(height: AppTokens.spaceSm),
            _statGrid(theme, [
              ('插件安装', s.pluginInstalled),
              ('启用中', s.pluginEnabled),
              ('已停用', s.pluginDisabled),
              ('站长数', s.userAdmins),
            ]),
            const SizedBox(height: AppTokens.spaceMd),
            Text(
              '运行 ${_duration(s.uptimeSeconds)} · Go ${s.goVersion}',
              textAlign: TextAlign.center,
              style: theme.textTheme.labelSmall?.copyWith(
                color: theme.colorScheme.onSurfaceVariant,
              ),
            ),
          ],
        ),
      ),
      loading: () => const Center(child: CircularProgressIndicator()),
      error: (e, _) => AppErrorState(error: e, onRetry: () => ref.read(adminStatsProvider.notifier).refresh()),
    );
  }

  String _duration(int seconds) {
    final d = Duration(seconds: seconds);
    final days = d.inDays;
    final hours = d.inHours % 24;
    final minutes = d.inMinutes % 60;
    return days > 0 ? '$days 天 $hours 小时' : '$hours 小时 $minutes 分';
  }

  Widget _statGrid(ThemeData theme, List<(String, int)> items) {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(AppTokens.spaceMd),
        child: Column(
          children: [
            for (var i = 0; i < items.length; i += 2)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: AppTokens.spaceXs),
                child: Row(
                  children: [
                    Expanded(child: _statCell(theme, items[i].$1, items[i].$2)),
                    Expanded(
                      child: i + 1 < items.length
                          ? _statCell(theme, items[i + 1].$1, items[i + 1].$2)
                          : const SizedBox(),
                    ),
                  ],
                ),
              ),
          ],
        ),
      ),
    );
  }

  Widget _statCell(ThemeData theme, String label, int value) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          '$value',
          style: theme.textTheme.headlineSmall?.copyWith(
            color: theme.colorScheme.primary,
            fontFeatures: const [FontFeature.tabularFigures()],
          ),
        ),
        Text(label, style: theme.textTheme.labelSmall),
      ],
    );
  }

  // ---- 用户 ----

  Widget _usersTab(ThemeData theme) {
    final users = ref.watch(adminUsersProvider);
    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.all(AppTokens.spaceSm),
          child: Row(
            children: [
              Expanded(
                child: TextField(
                  controller: _kwController,
                  decoration: const InputDecoration(
                    hintText: '搜索用户名/昵称',
                    prefixIcon: Icon(Icons.search),
                    border: OutlineInputBorder(),
                    isDense: true,
                  ),
                  onSubmitted: (_) => _reloadUsers(),
                ),
              ),
              const SizedBox(width: AppTokens.spaceSm),
              DropdownButton<String>(
                value: _statusFilter,
                items: const [
                  DropdownMenuItem(value: '', child: Text('全部')),
                  DropdownMenuItem(value: 'active', child: Text('正常')),
                  DropdownMenuItem(value: 'banned', child: Text('封禁')),
                ],
                onChanged: (v) {
                  setState(() => _statusFilter = v ?? '');
                  _reloadUsers();
                },
              ),
            ],
          ),
        ),
        Expanded(
          child: users.when(
            data: (list) => RefreshIndicator(
              onRefresh: () => ref.read(adminUsersProvider.notifier).refresh(),
              child: NotificationListener<ScrollNotification>(
                onNotification: (n) {
                  if (n.metrics.pixels > n.metrics.maxScrollExtent - 200) {
                    ref.read(adminUsersProvider.notifier).loadMore();
                  }
                  return false;
                },
                child: ListView.builder(
                  itemCount: list.users.length,
                  itemBuilder: (context, index) {
                    final u = list.users[index];
                    return ListTile(
                      leading: CircleAvatar(
                        backgroundColor: Color(
                          int.tryParse(u.avatarColor.replaceFirst('#', '0xFF')) ?? 0xFF0052D9,
                        ),
                        child: Text(
                          u.nickname.isNotEmpty ? u.nickname.characters.first : '?',
                          style: const TextStyle(color: Colors.white),
                        ),
                      ),
                      title: Row(
                        children: [
                          Expanded(
                            child: Text(
                              '${u.nickname} (@${u.username})',
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                            ),
                          ),
                          if (u.isAdmin)
                            Padding(
                              padding: const EdgeInsets.only(left: AppTokens.spaceXs),
                              child: Chip(
                                label: const Text('站长'),
                                visualDensity: VisualDensity.compact,
                                labelStyle: TextStyle(
                                  fontSize: AppTokens.caption,
                                  color: theme.colorScheme.primary,
                                ),
                              ),
                            ),
                        ],
                      ),
                      subtitle: Text(
                        u.isBanned ? '已封禁：${u.banReason ?? ''}' : 'ID ${u.id}',
                        style: theme.textTheme.labelSmall?.copyWith(
                          color: u.isBanned ? theme.colorScheme.error : null,
                        ),
                      ),
                      trailing: PopupMenuButton<String>(
                        onSelected: (action) => _onUserAction(u, action),
                        itemBuilder: (_) => [
                          if (u.isBanned)
                            const PopupMenuItem(value: 'unban', child: Text('解封'))
                          else ...[
                            const PopupMenuItem(value: 'ban1', child: Text('封禁 1 天')),
                            const PopupMenuItem(value: 'ban0', child: Text('永久封禁')),
                          ],
                          const PopupMenuItem(value: 'kick', child: Text('强制下线')),
                          const PopupMenuItem(value: 'reset', child: Text('随机重置密码')),
                        ],
                      ),
                    );
                  },
                ),
              ),
            ),
            loading: () => const Center(child: CircularProgressIndicator()),
            error: (e, _) => AppErrorState(error: e, onRetry: () => ref.read(adminUsersProvider.notifier).refresh()),
          ),
        ),
      ],
    );
  }

  Future<void> _reloadUsers() {
    return ref
        .read(adminUsersProvider.notifier)
        .reload(keyword: _kwController.text.trim(), statusFilter: _statusFilter);
  }

  Future<void> _onUserAction(AdminUserRow u, String action) async {
    final repository = ref.read(adminRepositoryProvider);
    final messenger = ScaffoldMessenger.of(context);
    try {
      switch (action) {
        case 'ban1':
          await repository.ban(u.id, days: 1, reason: '违反社区规范');
          _toast(messenger, '已封禁 1 天');
        case 'ban0':
          await repository.ban(u.id, days: 0, reason: '永久封禁');
          _toast(messenger, '已永久封禁');
        case 'unban':
          await repository.unban(u.id);
          _toast(messenger, '已解封');
        case 'kick':
          await repository.kick(u.id);
          _toast(messenger, '已强制下线');
        case 'reset':
          final r = await repository.resetPassword(u.id);
          if (!mounted) return;
          await showDialog<void>(
            context: context,
            builder: (dialogContext) => AlertDialog(
              title: const Text('密码已重置'),
              content: SelectableText(
                '${u.nickname} 的新密码（仅显示一次）：\n${r.newPassword}',
              ),
              actions: [
                FilledButton(
                  onPressed: () => Navigator.of(dialogContext).pop(),
                  child: const Text('知道了'),
                ),
              ],
            ),
          );
      }
      await ref.read(adminUsersProvider.notifier).refresh();
      await ref.read(adminStatsProvider.notifier).refresh();
    } catch (e) {
      _toast(messenger, '操作失败：$e');
    }
  }

  // ---- 插件 ----

  Widget _pluginsTab(ThemeData theme) {
    final plugins = ref.watch(adminPluginsProvider);
    return plugins.when(
      data: (list) => RefreshIndicator(
        onRefresh: () => ref.read(adminPluginsProvider.notifier).refresh(),
        child: list.isEmpty
            ? ListView(
                children: const [
                  SizedBox(height: 80),
                  Center(child: Text('暂无插件安装记录')),
                ],
              )
            : ListView.separated(
                itemCount: list.length,
                separatorBuilder: (_, _) => const Divider(height: 1),
                itemBuilder: (context, index) {
                  final p = list[index];
                  return ListTile(
                    title: Text('${p.name} ${p.version}'),
                    subtitle: Text(
                      '${p.installCount} 人安装 · ${p.enabledCount} 启用',
                      style: theme.textTheme.labelSmall,
                    ),
                    trailing: Switch(
                      value: !p.globalDisabled,
                      onChanged: (enabled) async {
                        final messenger = ScaffoldMessenger.of(context);
                        try {
                          await ref
                              .read(adminPluginsProvider.notifier)
                              .setDisabled(p.name, !enabled);
                          _toast(
                            messenger,
                            enabled ? '已恢复「${p.name}」' : '已全局下架「${p.name}」',
                          );
                        } catch (e) {
                          _toast(messenger, '操作失败：$e');
                        }
                      },
                    ),
                  );
                },
              ),
      ),
      loading: () => const Center(child: CircularProgressIndicator()),
      error: (e, _) => AppErrorState(error: e, onRetry: () => ref.read(adminPluginsProvider.notifier).refresh()),
    );
  }

  void _toast(ScaffoldMessengerState messenger, String text) {
    messenger.showSnackBar(SnackBar(content: Text(text)));
  }
}
