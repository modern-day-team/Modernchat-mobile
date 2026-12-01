import 'dart:io';

import 'package:flutter/foundation.dart';

/// API 地址：默认 Android 模拟器通过 10.0.2.2 访问宿主机；
/// 真机/生产用 `--dart-define=MC_API_HOST=https://chat.example.com` 覆盖，
/// 不再为每个环境改代码。
const String _host = String.fromEnvironment('MC_API_HOST', defaultValue: 'http://10.0.2.2:8080');
const String _wsHost = String.fromEnvironment('MC_WS_HOST', defaultValue: 'ws://10.0.2.2:8080');

/// 明文端点兜底：默认值是本地模拟器地址，开发环境明文属预期。
/// release 包必须使用加密端点（MC_API_HOST=https://… / MC_WS_HOST=wss://…），
/// 否则登录口令与 JWT 会被同网段嗅探。release 下直接 fail-fast，不允许静默明文。
bool _insecureWarned = false;

void _warnInsecureDefaults() {
  if (_insecureWarned || kDebugMode) {
    return;
  }
  if (!_host.startsWith('https://') || !_wsHost.startsWith('wss://')) {
    _insecureWarned = true;
    debugPrint(
      '⚠ network_config: 正在使用明文端点（$_host）。'
      '生产打包请用 --dart-define=MC_API_HOST=https://… 与 MC_WS_HOST=wss://… 覆盖。',
    );
  }
}

/// release 启动门禁：明文端点直接抛错，阻止带明文凭据的包继续运行。
/// 仅 debug 允许模拟器默认值（http://10.0.2.2 / ws://10.0.2.2）。
void ensureSecureEndpoints() {
  if (kDebugMode) return;
  if (!_host.startsWith('https://') || !_wsHost.startsWith('wss://')) {
    throw StateError(
      'release 包禁止明文端点：MC_API_HOST=$_host / MC_WS_HOST=$_wsHost。'
      '请用 --dart-define=MC_API_HOST=https://… 与 MC_WS_HOST=wss://… 重新构建。',
    );
  }
}

String get apiBaseUrl {
  _warnInsecureDefaults();
  return '$_host/api';
}

String get wsBaseUrl {
  _warnInsecureDefaults();
  return '$_wsHost/ws';
}

/// 无 Origin 的原生客户端不受服务端 Origin 白名单限制。
const Duration wsHeartbeatInterval = Duration(seconds: 25);

/// 客户端身份：服务端据此在会话列表区分设备。
/// 与主仓库 web/src/core/network/http.ts 的 CLIENT_IDENTITY 口径一致。
class ClientIdentity {
  static const String platform = 'mobile';
  static const String appVersion = '1.0.0';

  static String get clientType =>
      Platform.isAndroid ? 'flutter-android' : 'flutter-ios';

  static Map<String, String> get headers => {
        'X-Client-Platform': platform,
        'X-Client-Type': clientType,
        'X-Client-Version': appVersion,
      };

  static Map<String, String> get wsQuery => {
        'platform': platform,
        'clientType': clientType,
        'appVersion': appVersion,
      };
}
