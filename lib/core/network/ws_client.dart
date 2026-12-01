import 'dart:async';
import 'dart:convert';

import 'package:web_socket_channel/web_socket_channel.dart';

import 'network_config.dart';

class WsEvent {
  const WsEvent({
    required this.type,
    required this.payload,
  });

  final String type;
  final Map<String, dynamic> payload;

  factory WsEvent.fromJson(Map<String, dynamic> json) {
    return WsEvent(
      type: json['type'] as String? ?? '',
      payload: json,
    );
  }

  int get convId => (payload['convId'] as num?)?.toInt() ?? 0;
}

class WsClient {
  WsClient();

  WebSocketChannel? _channel;
  StreamSubscription? _subscription;
  Timer? _heartbeat;
  Timer? _reconnectTimer;
  int _generation = 0;
  String? _token;
  final StreamController<WsEvent> _events =
      StreamController<WsEvent>.broadcast();
  void Function()? _onConnected;
  void Function(Object error)? _onError;
  void Function(String reason)? _onKicked;

  Stream<WsEvent> get events => _events.stream;

  bool get isConnected => _channel != null;

  void setCallbacks({
    void Function()? onConnected,
    void Function(Object error)? onError,
    void Function(String reason)? onKicked,
  }) {
    _onConnected = onConnected;
    _onError = onError;
    _onKicked = onKicked;
  }

  /// 连接：保存令牌与 generation，断线后按指数退避自动重连。
  /// generation 保证旧连接的 onDone/onError 不会误触发新连接的清理或重连。
  void connect(String token) {
    _token = token;
    _generation++;
    _doConnect();
  }

  void _doConnect() {
    final token = _token;
    if (token == null) return;
    disconnect();
    final gen = _generation;
    final query = <String, String>{
      'token': token,
      ...ClientIdentity.wsQuery,
    };
    final uri = Uri.parse('$wsBaseUrl?${Uri(queryParameters: query)}');
    try {
      final channel = WebSocketChannel.connect(uri);
      _channel = channel;
      _onConnected?.call();
      _subscription = channel.stream.listen(
        (raw) => _handleRaw(raw),
        onError: (error) {
          _onError?.call(error);
          // 仅当前 generation 的错误才重连；旧连接错误忽略。
          if (gen == _generation) _scheduleReconnect();
        },
        onDone: () {
          // 只清理本连接：重连后旧连接的 onDone 不得误断新连接。
          if (identical(_channel, channel)) {
            // 非 kicked 的正常/异常断开：自动重连。
            if (gen == _generation) _scheduleReconnect();
          }
        },
      );
      _heartbeat?.cancel();
      _heartbeat = Timer.periodic(wsHeartbeatInterval, (_) => send({'type': 'ping'}));
    } catch (e) {
      if (gen == _generation) _scheduleReconnect();
    }
  }

  /// 指数退避重连：1s → 2s → 4s → 8s → 15s 封顶，避免断线风暴。
  void _scheduleReconnect() {
    _reconnectTimer?.cancel();
    _reconnectTimer = Timer(const Duration(seconds: 1), _retry);
  }

  void _retry() {
    if (_token == null) return;
    // 退避：每次失败翻倍，封顶 15s。
    final delay = (_reconnectDelay *= 2).clamp(1, 15);
    _reconnectTimer = Timer(Duration(seconds: delay), _doConnect);
  }

  int _reconnectDelay = 1;

  void _handleRaw(dynamic raw) {
    if (raw is! String) return;
    try {
      // dart:convert 避免顶层 import 冲突，使用 StrictMap 解析。
      final decoded = _decodeJson(raw);
      if (decoded != null) {
        if (decoded['type'] == 'kicked') {
          final reason = decoded['reason'] as String? ?? '登录状态已失效';
          disconnect();
          _onKicked?.call(reason);
          return;
        }
        _events.add(WsEvent.fromJson(decoded));
      }
    } catch (_) {
      // 忽略无法解析的帧，避免单条异常断开连接。
    }
  }

  Map<String, dynamic>? _decodeJson(String raw) {
    try {
      final decoded = jsonDecode(raw);
      if (decoded is Map<String, dynamic>) return decoded;
      if (decoded is Map) return Map<String, dynamic>.from(decoded);
      return null;
    } catch (_) {
      return null;
    }
  }

  void send(Map<String, dynamic> frame) {
    final channel = _channel;
    if (channel == null) return;
    channel.sink.add(jsonEncode(frame));
  }

  void sendChat({
    required int convId,
    required String clientMsgId,
    required String content,
    String msgType = 'text',
    int? replyToId,
    List<int>? mentions,
    Object? forwarded,
  }) {
    send({
      'type': 'chat',
      'convId': convId,
      'clientMsgId': clientMsgId,
      'content': content,
      'msgType': msgType,
      'replyToId': ?replyToId,
      'mentions': ?mentions,
      'forwarded': ?forwarded,
    });
  }

  void sendTyping(int convId) => send({'type': 'typing', 'convId': convId});

  void sendRead(int convId, int upToId) =>
      send({'type': 'read', 'convId': convId, 'upToId': upToId});

  void sendRecall(int messageId) =>
      send({'type': 'recall', 'messageId': messageId});

  void sendEdit(int messageId, String content) =>
      send({'type': 'edit', 'messageId': messageId, 'content': content});

  void sendReaction(int messageId, String emoji, bool set) => send({
        'type': 'reaction',
        'messageId': messageId,
        'emoji': emoji,
        'action': set ? 'set' : 'remove',
      });

  void sendDelivered(int messageId) =>
      send({'type': 'delivered', 'messageId': messageId});

  void disconnect() {
    _generation++; // 使在途的重连回调失效
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    _heartbeat?.cancel();
    _heartbeat = null;
    _subscription?.cancel();
    _subscription = null;
    _channel?.sink.close();
    _channel = null;
    _token = null;
    _reconnectDelay = 1;
  }

  void dispose() {
    disconnect();
    _events.close();
  }
}
