import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../../core/model/models.dart';
import '../../../../di/repository_providers.dart' show contactsRepositoryProvider;
export '../../../../di/repository_providers.dart' show contactsRepositoryProvider;

final friendListProvider =
    AsyncNotifierProvider.autoDispose<FriendListController, List<FriendItem>>(
  FriendListController.new,
);

class FriendListController extends AsyncNotifier<List<FriendItem>> {
  @override
  Future<List<FriendItem>> build() =>
      ref.read(contactsRepositoryProvider).listFriends();

  /// 刷新保留旧数据，避免下拉刷新时整页闪回 Loading（见 docs/性能优化.md §2）。
  Future<void> refresh() async {
    final previous = state.value;
    final result = await AsyncValue.guard(
      () => ref.read(contactsRepositoryProvider).listFriends(),
    );
    final next = result.value;
    if (next != null) {
      state = AsyncData(next);
    } else if (previous == null) {
      state = result;
    }
  }
}

final friendRequestProvider =
    AsyncNotifierProvider.autoDispose<FriendRequestController, List<FriendRequestItem>>(
  FriendRequestController.new,
);

class FriendRequestController extends AsyncNotifier<List<FriendRequestItem>> {
  @override
  Future<List<FriendRequestItem>> build() =>
      ref.read(contactsRepositoryProvider).listRequests();

  Future<void> refresh() async {
    final previous = state.value;
    final result = await AsyncValue.guard(
      () => ref.read(contactsRepositoryProvider).listRequests(),
    );
    final next = result.value;
    if (next != null) {
      state = AsyncData(next);
    } else if (previous == null) {
      state = result;
    }
  }

  Future<void> handle(int requestId, bool accept) async {
    await ref.read(contactsRepositoryProvider).handleRequest(requestId, accept);
    await refresh();
  }
}
