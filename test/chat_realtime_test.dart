// 实时链路回归：WS message 帧字段口径（convId / from.id）与发送失败清理。
import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:modernchat_mobile/core/model/models.dart';
import 'package:modernchat_mobile/core/network/network.dart';
import 'package:modernchat_mobile/features/chat/domain/repositories/chat_repository.dart';
import 'package:modernchat_mobile/features/chat/presentation/providers/chat_providers.dart';

class _FakeWsClient extends WsClient {
  final _controller = StreamController<WsEvent>.broadcast();

  @override
  Stream<WsEvent> get events => _controller.stream;

  void emit(WsEvent event) => _controller.add(event);

  @override
  void dispose() {
    _controller.close();
    super.dispose();
  }
}

class _FakeChatRepository implements ChatRepository {
  const _FakeChatRepository(this.messages);

  final List<Message> messages;

  @override
  Future<MessagePage> fetchMessages(
    int conversationId, {
    int? beforeId,
    int? afterId,
    int limit = 30,
  }) async =>
      MessagePage(messages: messages, hasMore: false);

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
  Future<void> deleteMessage(int conversationId, int messageId) async {}

  @override
  Future<List<ConversationMember>> listMembers(int conversationId) async =>
      const [];
}

void main() {
  final fixture = jsonDecode(
    File('test/fixtures/contracts/ws_frames.json').readAsStringSync(),
  ) as Map<String, dynamic>;

  group('WS message 帧解析', () {
    test('服务端 message 帧的 convId / from.id 映射到 Message', () {
      final raw = Map<String, dynamic>.from(
        fixture['serverToClient']['message'] as Map,
      );
      final message = Message.fromJson(raw);

      expect(message.conversationId, equals(1));
      expect(message.senderId, equals(7));
      expect(message.content, equals('你好，世界'));
    });

    test('REST 消息仍沿用 conversationId / senderId', () {
      final message = Message.fromJson(<String, dynamic>{
        'id': 1,
        'conversationId': 2,
        'senderId': 3,
        'content': 'hi',
      });

      expect(message.conversationId, equals(2));
      expect(message.senderId, equals(3));
    });
  });

  group('MessageListController 错误帧', () {
    late _FakeWsClient ws;
    late ProviderContainer container;

    setUp(() {
      ws = _FakeWsClient();
      container = ProviderContainer(
        overrides: [
          wsClientProvider.overrideWithValue(ws),
          chatRepositoryProvider
              .overrideWithValue(const _FakeChatRepository([])),
          authUserIdProvider.overrideWithValue(7),
        ],
      );
      addTearDown(() {
        container.dispose();
        ws.dispose();
      });
    });

    test('error 帧不带 convId 也能清理对应的乐观消息', () async {
      final sub = container.listen(
        messageListProvider(1),
        (previous, next) {},
      );
      addTearDown(sub.close);
      await container.read(messageListProvider(1).future);

      final notifier = container.read(messageListProvider(1).notifier);
      notifier.sendText('会被服务端拒绝的消息');

      final optimistic = container.read(messageListProvider(1)).requireValue;
      expect(optimistic, hasLength(1));
      final clientMsgId = optimistic.single.clientMsgId;

      ws.emit(WsEvent.fromJson(<String, dynamic>{
        'type': 'error',
        'reason': '消息包含敏感词，请修改后重发',
        'clientMsgId': clientMsgId,
      }));

      await Future<void>.delayed(const Duration(milliseconds: 150));

      expect(
        container.read(messageListProvider(1)).requireValue,
        isEmpty,
        reason: '发送失败的消息不应永久停留在列表里',
      );
    });
  });
}