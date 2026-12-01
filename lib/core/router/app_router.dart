import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../features/auth/presentation/pages/login_page.dart';
import '../../features/auth/presentation/pages/qr_confirm_page.dart';
import '../../features/auth/presentation/providers/auth_provider.dart';
import 'app_shell.dart';

final appRouterProvider = Provider<GoRouter>((ref) {
  // 只关心登录态布尔值：加载态 / 用户资料变化不应重建 GoRouter 并重置导航栈。
  final isAuthenticated = ref.watch(
    authControllerProvider.select(
      (auth) => auth.value?.isAuthenticated ?? false,
    ),
  );

  final router = GoRouter(
    initialLocation: '/',
    routes: [
      GoRoute(
        path: '/login',
        builder: (context, state) => const LoginPage(),
      ),
      GoRoute(
        path: '/qr-confirm',
        builder: (context, state) => const QrConfirmPage(),
      ),
      GoRoute(
        path: '/',
        builder: (context, state) =>
            isAuthenticated ? const AppShell() : const LoginPage(),
      ),
    ],
    redirect: (context, state) {
      if (!isAuthenticated && state.matchedLocation != '/login') {
        return '/login';
      }
      if (isAuthenticated && state.matchedLocation == '/login') {
        return '/';
      }
      return null;
    },
  );
  // 登录态变化会重建本 Provider；释放旧 GoRouter，避免路由监听器持续累积。
  ref.onDispose(router.dispose);
  return router;
});
