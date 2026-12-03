// 登录态与路由守卫回归：登录态布尔值变化时重建 GoRouter 不抛异常，并正确落地页面。
import 'dart:async';
import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:modernchat_mobile/core/model/models.dart';
import 'package:modernchat_mobile/core/network/network.dart';
import 'package:modernchat_mobile/core/router/app_router.dart';
import 'package:modernchat_mobile/features/auth/domain/entities/app_user.dart';
import 'package:modernchat_mobile/features/auth/presentation/providers/auth_provider.dart';
import 'package:modernchat_mobile/features/chat/domain/repositories/chat_repository.dart';
import 'package:modernchat_mobile/features/chat/presentation/providers/chat_providers.dart';
import 'package:modernchat_mobile/features/contacts/domain/repositories/contacts_repository.dart';
import 'package:modernchat_mobile/features/contacts/presentation/providers/contacts_providers.dart';

class _FakeAuthController extends AuthController {
  @override
  Future<AuthState> build() async => AuthState.guest;

  void authenticate(User user) {
    state = AsyncData(AuthState.authenticated(user, 'test-token'));
  }

  void signOut() {
    state = const AsyncData(AuthState.guest);
  }
}

class _FakeWsClient extends WsClient {
  @override
  Stream<WsEvent> get events => const Stream<WsEvent>.empty();
}

class _FakeChatRepository implements ChatRepository {
  @override
  Future<List<Conversation>> listConversations() async => const [];
  @override
  Future<List<Conversation>> searchConversations(String keyword) async =>
      const [];
  @override
  Future<Conversation> createSingle(int toUserId) =>
      throw UnimplementedError();
  @override
  Future<Conversation> createGroup(String name) => throw UnimplementedError();
  @override
  Future<void> renameGroup(int conversationId, String name) async {}
  @override
  Future<void> updatePrefs(
    int conversationId, {
    bool? pinned,
    bool? muted,
    bool? archived,
  }) async {}
  @override
  Future<void> markRead(int conversationId, int upToId) async {}
  @override
  Future<MessagePage> fetchMessages(
    int conversationId, {
    int? beforeId,
    int? afterId,
    int limit = 30,
  }) async =>
      const MessagePage(messages: [], hasMore: false);
  @override
  Future<void> deleteMessage(int conversationId, int messageId) async {}
  @override
  Future<List<ConversationMember>> listMembers(int conversationId) async =>
      const [];
  @override
  Future<void> inviteMembers(int conversationId, List<int> userIds) async {}
  @override
  Future<void> kickMember(int conversationId, int userId) async {}
  @override
  Future<void> setAdmin(int conversationId, int userId, bool admin) async {}
  @override
  Future<void> muteMember(int conversationId, int userId, int minutes) async {}
  @override
  Future<void> setMuteAll(int conversationId, bool muted) async {}
  @override
  Future<void> transferOwner(int conversationId, int userId) async {}
  @override
  Future<void> setAnnouncement(int conversationId, String content) async {}
  @override
  Future<void> leaveGroup(int conversationId) async {}
  @override
  Future<List<ConversationFile>> listFiles(int conversationId) async =>
      const [];
  @override
  Future<ConversationFile> addFile(
    int conversationId, {
    required String name,
    required String url,
    required int size,
  }) =>
      throw UnimplementedError();
  @override
  Future<void> removeFile(int fileId) async {}
  @override
  Future<UploadResult> uploadMedia({
    required String kind,
    required File file,
    void Function(int sent, int total)? onProgress,
  }) =>
      throw UnimplementedError();
  @override
  Future<List<SearchHit>> searchMessages(String keyword, {int? convId}) async =>
      const [];
  @override
  Future<List<FavoriteItem>> listFavorites() async => const [];
  @override
  Future<void> addFavorite(int messageId) async {}
  @override
  Future<void> removeFavorite(int messageId) async {}
}

class _FakeContactsRepository implements ContactsRepository {
  @override
  Future<List<FriendItem>> listFriends() async => const [];
  @override
  Future<List<FriendRequestItem>> listRequests() async => const [];
  @override
  Future<List<UserSummary>> searchUsers(String keyword) async => const [];
  @override
  Future<void> applyFriend(String username) async {}
  @override
  Future<void> handleRequest(int requestId, bool accept) async {}
  @override
  Future<void> removeFriend(int friendId) async {}
}

class _Harness extends ConsumerWidget {
  const _Harness();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final router = ref.watch(appRouterProvider);
    return MaterialApp.router(routerConfig: router);
  }
}

void main() {
  testWidgets('登录态变化重建路由后仍落在正确页面', (tester) async {
    final container = ProviderContainer(
      overrides: [
        authControllerProvider.overrideWith(_FakeAuthController.new),
        chatRepositoryProvider.overrideWithValue(_FakeChatRepository()),
        contactsRepositoryProvider
            .overrideWithValue(_FakeContactsRepository()),
        wsClientProvider.overrideWithValue(_FakeWsClient()),
        versionCheckProvider.overrideWith(
          (ref) async => const VersionCheck(
            version: '',
            minVersion: '',
            upgradeRequired: false,
          ),
        ),
      ],
    );
    addTearDown(container.dispose);

    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: const _Harness(),
      ),
    );
    await tester.pump();
    expect(find.text('Modernchat'), findsOneWidget);

    final controller =
        container.read(authControllerProvider.notifier) as _FakeAuthController;
    controller.authenticate(
      User(id: 1, username: 'u', nickname: 'U', avatarColor: '#0052d9'),
    );
    await tester.pump();
    await tester.pump();
    expect(find.text('消息'), findsWidgets);

    controller.signOut();
    await tester.pump();
    await tester.pump();
    expect(find.text('Modernchat'), findsOneWidget);
  });
}