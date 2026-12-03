import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../../core/model/models.dart';
import '../../../../core/theme/app_tokens.dart';
import '../../../../core/ui/ui.dart';
import '../../../../core/utils/message_time_formatter.dart';
import '../providers/chat_providers.dart';
import 'chat_room_page.dart';

/// 全局消息搜索：FULLTEXT ngram（≥2 字效果最佳），空结果/错误统一空态。
/// 点击结果跳转对应会话（经会话列表定位，找不到时先刷新）。
class MessageSearchPage extends ConsumerStatefulWidget {
  const MessageSearchPage({super.key});

  @override
  ConsumerState<MessageSearchPage> createState() => _MessageSearchPageState();
}

class _MessageSearchPageState extends ConsumerState<MessageSearchPage> {
  final _controller = TextEditingController();
  List<SearchHit> _hits = const [];
  bool _searching = false;
  String? _error;
  String? _lastKeyword;

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  Future<void> _run() async {
    final keyword = _controller.text.trim();
    if (keyword.isEmpty) return;
    setState(() {
      _searching = true;
      _error = null;
    });
    try {
      final hits = await ref
          .read(chatRepositoryProvider)
          .searchMessages(keyword);
      if (!mounted) return;
      setState(() {
        _hits = hits;
        _lastKeyword = keyword;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() => _error = '搜索失败：$e');
    } finally {
      if (mounted) setState(() => _searching = false);
    }
  }

  Future<void> _openHit(SearchHit hit) async {
    // 从会话列表里定位目标会话；列表没有就刷新一次再找
    var conversations =
        ref.read(conversationListProvider).value ?? const <Conversation>[];
    var target = conversations
        .where((c) => c.id == hit.conversationId)
        .firstOrNull;
    if (target == null) {
      await ref.read(conversationListProvider.notifier).refresh();
      conversations =
          ref.read(conversationListProvider).value ?? const <Conversation>[];
      target = conversations
          .where((c) => c.id == hit.conversationId)
          .firstOrNull;
    }
    if (!mounted) return;
    if (target == null) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('该会话已不在列表中')),
      );
      return;
    }
    final destination = target;
    Navigator.of(context).push(MaterialPageRoute(
      builder: (_) => ChatRoomPage(conversation: destination),
    ));
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Scaffold(
      appBar: AppBar(title: const Text('搜索消息')),
      body: Column(
        children: [
          Padding(
            padding: const EdgeInsets.all(AppTokens.spaceMd),
            child: Row(
              children: [
                Expanded(
                  child: TextField(
                    controller: _controller,
                    decoration: const InputDecoration(
                      hintText: '输入关键词（≥2 字效果最佳）',
                      prefixIcon: Icon(Icons.search),
                      border: OutlineInputBorder(),
                      isDense: true,
                    ),
                    onSubmitted: (_) => _run(),
                  ),
                ),
                const SizedBox(width: AppTokens.spaceSm),
                FilledButton(
                  onPressed: _searching ? null : _run,
                  child: const Text('搜索'),
                ),
              ],
            ),
          ),
          Expanded(
            child: _searching
                ? const Center(child: CircularProgressIndicator())
                : _error != null
                    ? AppErrorState(error: _error!, onRetry: _run)
                    : _hits.isEmpty
                        ? AppEmptyState(
                            icon: Icons.search_off,
                            title: _lastKeyword == null
                                ? '搜索全站消息'
                                : '没有找到「$_lastKeyword」相关的消息',
                            subtitle: _lastKeyword == null
                                ? '只搜索你已加入的会话；已撤回消息不计入'
                                : null,
                          )
                        : RefreshIndicator(
                            onRefresh: _run,
                            child: ListView.separated(
                              itemCount: _hits.length,
                              separatorBuilder: (_, _) =>
                                  const Divider(height: 1),
                              itemBuilder: (context, index) {
                                final hit = _hits[index];
                                return ListTile(
                                  title: Row(
                                    children: [
                                      Expanded(
                                        child: Text(
                                          hit.convName,
                                          maxLines: 1,
                                          overflow: TextOverflow.ellipsis,
                                          style: theme.textTheme.titleSmall,
                                        ),
                                      ),
                                      Text(
                                        MessageTimeFormatter.time(hit.createdAt),
                                        style: theme.textTheme.labelSmall
                                            ?.copyWith(
                                          color: theme
                                              .colorScheme.onSurfaceVariant,
                                        ),
                                      ),
                                    ],
                                  ),
                                  subtitle: Column(
                                    crossAxisAlignment:
                                        CrossAxisAlignment.start,
                                    children: [
                                      Text(
                                        '${hit.senderNickname} · ${_typeLabel(hit.msgType)}',
                                        style: theme.textTheme.labelSmall
                                            ?.copyWith(
                                          color: theme
                                              .colorScheme.onSurfaceVariant,
                                        ),
                                      ),
                                      const SizedBox(height: 2),
                                      Text(
                                        hit.previewText,
                                        maxLines: 1,
                                        overflow: TextOverflow.ellipsis,
                                        style: theme.textTheme.bodySmall,
                                      ),
                                    ],
                                  ),
                                  onTap: () => _openHit(hit),
                                );
                              },
                            ),
                          ),
          ),
        ],
      ),
    );
  }

  String _typeLabel(String msgType) => switch (msgType) {
        'text' => '文本',
        'image' => '图片',
        'audio' => '语音',
        'video' => '视频',
        'sticker' => '表情',
        _ => msgType,
      };
}
