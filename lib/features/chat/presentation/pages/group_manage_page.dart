import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../../core/model/models.dart';
import '../../../../core/theme/app_tokens.dart';
import '../../../../core/ui/ui.dart';
import '../../../../di/repository_providers.dart'
    show chatRepositoryProvider, contactsRepositoryProvider;
import '../providers/chat_providers.dart';

/// 群管理页：成员列表（按 owner → admin → member 排序）、
/// 踢人 / 设管理员 / 禁言 / 转让群主 / 邀请好友 / 公告 / 全员禁言 / 退群。
class GroupManagePage extends ConsumerStatefulWidget {
  const GroupManagePage({super.key, required this.conversation});

  final Conversation conversation;

  @override
  ConsumerState<GroupManagePage> createState() => _GroupManagePageState();
}

class _GroupManagePageState extends ConsumerState<GroupManagePage> {
  late Conversation _conversation;
  List<ConversationMember> _members = const [];
  List<FriendItem> _friends = const [];
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    _conversation = widget.conversation;
    _load();
  }

  Future<void> _load() async {
    final repository = ref.read(chatRepositoryProvider);
    List<ConversationMember> members;
    List<FriendItem> friends;
    try {
      members = await repository.listMembers(_conversation.id);
      friends = await ref.read(contactsRepositoryProvider).listFriends();
    } catch (_) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _error = '加载失败，请下拉重试';
      });
      return;
    }
    if (!mounted) return;
    setState(() {
      _members = members;
      _friends = friends;
      _loading = false;
    });
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final myId = ref.watch(authUserIdProvider) ?? 0;
    final me =
        _members.where((m) => m.userId == myId).firstOrNull;
    final amOwner = me?.role == 'owner';
    final amAdmin = me?.role == 'admin' || amOwner;

    final sorted = _sortMembers(_members);

    return Scaffold(
      appBar: AppBar(title: const Text('群管理')),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : ListView(
              padding: const EdgeInsets.all(AppTokens.spaceMd),
              children: [
                if (_error != null)
                  Padding(
                    padding: const EdgeInsets.only(bottom: AppTokens.spaceSm),
                    child: Text(
                      _error!,
                      style: theme.textTheme.labelMedium
                          ?.copyWith(color: theme.colorScheme.error),
                    ),
                  ),
                // 公告卡片
                Card(
                  child: ListTile(
                    leading: const Icon(Icons.campaign_outlined),
                    title: const Text('群公告'),
                    subtitle: Text(
                      (_conversation.announcement?.isEmpty ?? true)
                          ? '暂无公告'
                          : _conversation.announcement!,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                    ),
                    trailing: amOwner
                        ? const Icon(Icons.edit_outlined, size: 18)
                        : null,
                    onTap: amOwner ? _editAnnouncement : null,
                  ),
                ),
                // 全员禁言（群主/管理员）
                if (amAdmin)
                  SwitchListTile(
                    secondary: const Icon(Icons.volume_off_outlined),
                    title: const Text('全员禁言'),
                    subtitle: const Text('开启后仅群主与管理员可发言'),
                    value: _conversation.muteAll,
                    onChanged: (value) => _setMuteAll(value),
                  ),
                const SizedBox(height: AppTokens.spaceSm),
                // 成员
                Padding(
                  padding:
                      const EdgeInsets.symmetric(horizontal: AppTokens.spaceXs),
                  child: Text(
                    '成员 ${_members.length} / ${_conversation.memberCount}',
                    style: theme.textTheme.labelMedium?.copyWith(
                      color: theme.colorScheme.onSurfaceVariant,
                    ),
                  ),
                ),
                const SizedBox(height: AppTokens.spaceXs),
                for (final m in sorted)
                  ListTile(
                    leading: AppAvatar(
                      name: m.user.displayName,
                      size: 36,
                      color: m.user.avatarColorValue != null
                          ? Color(m.user.avatarColorValue!)
                          : theme.colorScheme.primary,
                    ),
                    title: Text(
                      m.user.displayName,
                      style: theme.textTheme.bodyMedium,
                    ),
                    subtitle: Text(_roleLabel(m, myId)),
                    trailing: _memberMenu(m, myId, amOwner, amAdmin),
                  ),
                // 邀请好友入群
                if (amAdmin) ...[
                  const SizedBox(height: AppTokens.spaceSm),
                  FilledButton.tonalIcon(
                    onPressed: _inviteFriends,
                    icon: const Icon(Icons.person_add_outlined),
                    label: const Text('邀请好友入群'),
                  ),
                ],
                // 转让 / 退群（群主须先转让才能退群）
                if (amOwner) ...[
                  const SizedBox(height: AppTokens.spaceSm),
                  FilledButton.tonalIcon(
                    onPressed: _transferOwner,
                    icon: const Icon(Icons.swap_horiz),
                    label: const Text('转让群主'),
                  ),
                ],
                const SizedBox(height: AppTokens.spaceXs),
                FilledButton.tonalIcon(
                  style: FilledButton.styleFrom(
                    foregroundColor: theme.colorScheme.error,
                  ),
                  onPressed: _leaveGroup,
                  icon: const Icon(Icons.logout),
                  label: const Text('退出群聊'),
                ),
                const SizedBox(height: AppTokens.spaceLg),
              ],
            ),
    );
  }

  List<ConversationMember> _sortMembers(List<ConversationMember> members) {
    int rank(String role) => switch (role) {
          'owner' => 0,
          'admin' => 1,
          _ => 2,
        };
    final sorted = List<ConversationMember>.of(members);
    sorted.sort((a, b) => rank(a.role).compareTo(rank(b.role)));
    return sorted;
  }

  String _roleLabel(ConversationMember m, int myId) {
    final role = switch (m.role) {
      'owner' => '群主',
      'admin' => '管理员',
      _ => '成员',
    };
    final muted = m.mutedUntil != null &&
        DateTime.tryParse(m.mutedUntil!)?.isAfter(DateTime.now()) == true;
    final isMe = m.userId == myId;
    return [
      role,
      if (muted) '已禁言',
      if (isMe) '我',
    ].join(' · ');
  }

  Widget? _memberMenu(
    ConversationMember m,
    int myId,
    bool amOwner,
    bool amAdmin,
  ) {
    if (m.userId == myId) return null;
    if (m.role == 'owner' || !amAdmin) return null;
    return PopupMenuButton<String>(
      icon: const Icon(Icons.more_vert, size: 18),
      onSelected: (action) => _onMemberAction(m, action, amOwner),
      itemBuilder: (_) => [
        if (amOwner)
          PopupMenuItem(
            value: m.role == 'admin' ? 'unset-admin' : 'set-admin',
            child: Text(m.role == 'admin' ? '取消管理员' : '设为管理员'),
          ),
        const PopupMenuItem(value: 'mute', child: Text('禁言 10 分钟')),
        const PopupMenuItem(value: 'unmute', child: Text('解除禁言')),
        const PopupMenuItem(value: 'kick', child: Text('移出群聊')),
      ],
    );
  }

  Future<void> _onMemberAction(
    ConversationMember m,
    String action,
    bool amOwner,
  ) async {
    final repository = ref.read(chatRepositoryProvider);
    try {
      switch (action) {
        case 'set-admin':
          await repository.setAdmin(_conversation.id, m.userId, true);
        case 'unset-admin':
          await repository.setAdmin(_conversation.id, m.userId, false);
        case 'mute':
          await repository.muteMember(_conversation.id, m.userId, 10);
        case 'unmute':
          await repository.muteMember(_conversation.id, m.userId, 0);
        case 'kick':
          await repository.kickMember(_conversation.id, m.userId);
      }
      await _load();
      await ref.read(conversationListProvider.notifier).refresh();
    } catch (e) {
      if (mounted) setState(() => _error = '操作失败：$e');
    }
  }

  Future<void> _setMuteAll(bool value) async {
    final repository = ref.read(chatRepositoryProvider);
    try {
      await repository.setMuteAll(_conversation.id, value);
      setState(() => _conversation = _conversation.copyWith(muteAll: value));
    } catch (e) {
      if (mounted) setState(() => _error = '操作失败：$e');
    }
  }

  Future<void> _editAnnouncement() async {
    final current = _conversation.announcement ?? '';
    final content = await showAppTextPrompt(
      context,
      label: '群公告（留空撤销）',
      initialValue: current,
      confirmLabel: '发布',
      stretch: false,
    );
    if (content == null || !mounted) return;
    try {
      await ref
          .read(chatRepositoryProvider)
          .setAnnouncement(_conversation.id, content.trim());
      setState(() {
        _conversation = _conversation.copyWith(announcement: content.trim());
        _error = null;
      });
    } catch (e) {
      setState(() => _error = '公告发布失败：$e');
    } finally {
    }
  }

  Future<void> _inviteFriends() async {
    // 好友数据来自 contacts 仓储（presentation 层经 provider 读取）
    final friends = _friends;
    final picked = await showModalBottomSheet<List<int>>(
      context: context,
      builder: (sheetContext) => _FriendPicker(friends: friends),
    );
    if (picked == null || picked.isEmpty) return;
    try {
      await ref.read(chatRepositoryProvider).inviteMembers(
            _conversation.id,
            picked,
          );
      await _load();
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('已邀请 ${picked.length} 位好友')),
        );
      }
    } catch (e) {
      if (mounted) setState(() => _error = '邀请失败：$e');
    }
  }

  Future<void> _transferOwner() async {
    final candidates = _members
        .where((m) => m.userId != (ref.read(authUserIdProvider) ?? 0))
        .toList();
    if (candidates.isEmpty) return;
    final target = await showModalBottomSheet<int>(
      context: context,
      builder: (sheetContext) => SafeArea(
        child: ListView(
          shrinkWrap: true,
          children: [
            const Padding(
              padding: EdgeInsets.all(AppTokens.spaceMd),
              child: Text('选择新群主'),
            ),
            for (final m in candidates)
              ListTile(
                leading: AppAvatar(
                  name: m.user.displayName,
                  size: 32,
                  color: Theme.of(sheetContext).colorScheme.primary,
                ),
                title: Text(m.user.displayName),
                onTap: () => Navigator.of(sheetContext).pop(m.userId),
              ),
          ],
        ),
      ),
    );
    if (target == null) return;
    try {
      await ref
          .read(chatRepositoryProvider)
          .transferOwner(_conversation.id, target);
      await _load();
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('群主已转让')),
        );
      }
    } catch (e) {
      if (mounted) setState(() => _error = '转让失败：$e');
    }
  }

  Future<void> _leaveGroup() async {
    final amOwner = _members
            .where((m) => m.userId == (ref.read(authUserIdProvider) ?? 0))
            .firstOrNull
            ?.role ==
        'owner';
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: const Text('退出群聊'),
        content: Text(
          amOwner ? '群主不能退群，请先转让群主。' : '退出后将不再接收该群消息，确定退出？',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(false),
            child: const Text('取消'),
          ),
          if (!amOwner)
            FilledButton(
              onPressed: () => Navigator.of(dialogContext).pop(true),
              child: const Text('退出'),
            ),
        ],
      ),
    );
    if (confirmed != true) return;
    try {
      await ref.read(chatRepositoryProvider).leaveGroup(_conversation.id);
      await ref.read(conversationListProvider.notifier).refresh();
      if (mounted) Navigator.of(context).pop();
    } catch (e) {
      if (mounted) setState(() => _error = '退群失败：$e');
    }
  }
}

/// 好友多选面板（邀请入群）。
class _FriendPicker extends StatefulWidget {
  const _FriendPicker({required this.friends});

  final List<FriendItem> friends;

  @override
  State<_FriendPicker> createState() => _FriendPickerState();
}

class _FriendPickerState extends State<_FriendPicker> {
  final picked = <int>{};

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return SafeArea(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Padding(
            padding: const EdgeInsets.all(AppTokens.spaceMd),
            child: Row(
              children: [
                Expanded(child: Text('选择要邀请的好友', style: theme.textTheme.titleSmall)),
                TextButton(
                  onPressed: picked.isEmpty
                      ? null
                      : () => Navigator.of(context).pop(picked.toList()),
                  child: Text('邀请 (${picked.length})'),
                ),
              ],
            ),
          ),
          if (widget.friends.isEmpty)
            const Padding(
              padding: EdgeInsets.all(AppTokens.spaceLg),
              child: Text('暂无好友'),
            )
          else
            Flexible(
              child: ListView(
                shrinkWrap: true,
                children: [
                  for (final f in widget.friends)
                    CheckboxListTile(
                      value: picked.contains(f.friend.id),
                      onChanged: (checked) => setState(() {
                        if (checked == true) {
                          picked.add(f.friend.id);
                        } else {
                          picked.remove(f.friend.id);
                        }
                      }),
                      secondary: AppAvatar(
                        name: f.friend.displayName,
                        size: 32,
                        color: theme.colorScheme.primary,
                      ),
                      title: Text(f.friend.displayName),
                    ),
                ],
              ),
            ),
        ],
      ),
    );
  }
}
