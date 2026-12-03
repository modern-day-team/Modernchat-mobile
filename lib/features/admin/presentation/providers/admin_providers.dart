import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../../di/repository_providers.dart'
    show adminRepositoryProvider;
import '../../domain/entities/admin_models.dart';

/// 站长后台状态：概览统计 / 用户分页 / 插件聚合（单页面内三段加载）。
class AdminController extends AsyncNotifier<AdminStats> {
  @override
  Future<AdminStats> build() async {
    return ref.read(adminRepositoryProvider).stats();
  }

  Future<void> refresh() async {
    state = await AsyncValue.guard(() => ref.read(adminRepositoryProvider).stats());
  }
}

final adminStatsProvider =
    AsyncNotifierProvider.autoDispose<AdminController, AdminStats>(AdminController.new);

/// 用户列表状态（keyword + role/status 过滤 + 分页累加）。
class AdminUserList {
  const AdminUserList({
    this.users = const [],
    this.total = 0,
    this.page = 1,
    this.keyword = '',
    this.statusFilter = '',
  });

  final List<AdminUserRow> users;
  final int total;
  final int page;
  final String keyword;
  final String statusFilter;

  bool get hasMore => users.length < total;

  AdminUserList copyWith({
    List<AdminUserRow>? users,
    int? total,
    int? page,
    String? keyword,
    String? statusFilter,
  }) {
    return AdminUserList(
      users: users ?? this.users,
      total: total ?? this.total,
      page: page ?? this.page,
      keyword: keyword ?? this.keyword,
      statusFilter: statusFilter ?? this.statusFilter,
    );
  }
}

class AdminUsersController extends AsyncNotifier<AdminUserList> {
  @override
  Future<AdminUserList> build() async {
    final page = await ref.read(adminRepositoryProvider).users();
    return AdminUserList(
      users: page.users,
      total: page.total,
      page: page.page,
    );
  }

  Future<void> reload({String? keyword, String? statusFilter}) async {
    final current = state.value ?? const AdminUserList();
    final kw = keyword ?? current.keyword;
    final status = statusFilter ?? current.statusFilter;
    final page = await ref.read(adminRepositoryProvider).users(
          keyword: kw.isEmpty ? null : kw,
          status: status.isEmpty ? null : status,
        );
    state = AsyncData(current.copyWith(
      users: page.users,
      total: page.total,
      page: 1,
      keyword: kw,
      statusFilter: status,
    ));
  }

  Future<void> loadMore() async {
    final current = state.value;
    if (current == null || !current.hasMore) return;
    final page = await ref.read(adminRepositoryProvider).users(
          page: current.page + 1,
          keyword: current.keyword.isEmpty ? null : current.keyword,
          status: current.statusFilter.isEmpty ? null : current.statusFilter,
        );
    state = AsyncData(current.copyWith(
      users: [...current.users, ...page.users],
      total: page.total,
      page: page.page,
    ));
  }

  Future<void> refresh() async {
    final current = state.value ?? const AdminUserList();
    await reload(keyword: current.keyword, statusFilter: current.statusFilter);
  }
}

final adminUsersProvider =
    AsyncNotifierProvider.autoDispose<AdminUsersController, AdminUserList>(
  AdminUsersController.new,
);

/// 插件聚合列表状态。
class AdminPluginsController extends AsyncNotifier<List<AdminPluginRow>> {
  @override
  Future<List<AdminPluginRow>> build() async {
    return ref.read(adminRepositoryProvider).plugins();
  }

  Future<void> refresh() async {
    state = await AsyncValue.guard(() => ref.read(adminRepositoryProvider).plugins());
  }

  Future<void> setDisabled(String name, bool disabled) async {
    await ref.read(adminRepositoryProvider).globalDisablePlugin(name, disabled: disabled);
    await refresh();
  }
}

final adminPluginsProvider = AsyncNotifierProvider.autoDispose<AdminPluginsController, List<AdminPluginRow>>(
  AdminPluginsController.new,
);
