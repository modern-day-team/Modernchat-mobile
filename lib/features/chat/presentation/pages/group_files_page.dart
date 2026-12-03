import 'dart:io';

import 'package:file_picker/file_picker.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../../core/model/models.dart';
import '../../../../core/network/network_config.dart' show apiBaseUrl;
import '../../../../core/theme/app_tokens.dart';
import '../../../../core/ui/ui.dart';
import '../providers/chat_providers.dart';

/// 群文件页：列表 / 上传（≤20MB，走 upload kind=file 并记账）/ 删除（上传者或群主）。
class GroupFilesPage extends ConsumerStatefulWidget {
  const GroupFilesPage({super.key, required this.conversation});

  final Conversation conversation;

  @override
  ConsumerState<GroupFilesPage> createState() => _GroupFilesPageState();
}

class _GroupFilesPageState extends ConsumerState<GroupFilesPage> {
  List<ConversationFile> _files = const [];
  bool _loading = true;
  bool _uploading = false;
  String? _error;
  int? _myId;

  @override
  void initState() {
    super.initState();
    _myId = ref.read(authUserIdProvider);
    _load();
  }

  Future<void> _load() async {
    try {
      final files = await ref
          .read(chatRepositoryProvider)
          .listFiles(widget.conversation.id);
      if (!mounted) return;
      setState(() {
        _files = files;
        _loading = false;
        _error = null;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _error = '加载失败：$e';
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Scaffold(
      appBar: AppBar(title: const Text('群文件')),
      floatingActionButton: FloatingActionButton.extended(
        onPressed: _uploading ? null : _uploadFile,
        icon: _uploading
            ? const SizedBox(
                width: 18,
                height: 18,
                child: CircularProgressIndicator(strokeWidth: 2),
              )
            : const Icon(Icons.upload_file),
        label: const Text('上传文件'),
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : _error != null
              ? AppErrorState(error: _error!, onRetry: _load)
              : _files.isEmpty
                  ? const AppEmptyState(
                      icon: Icons.folder_open,
                      title: '还没有群文件',
                      subtitle: '点击右下角按钮上传',
                    )
                  : RefreshIndicator(
                      onRefresh: _load,
                      child: ListView.separated(
                        padding: const EdgeInsets.all(AppTokens.spaceMd),
                        itemCount: _files.length,
                        separatorBuilder: (_, _) =>
                            const Divider(height: 1),
                        itemBuilder: (context, index) {
                          final f = _files[index];
                          final canDelete =
                              f.uploaderId == _myId ||
                                  widget.conversation.ownerId == _myId;
                          return ListTile(
                            leading: const Icon(Icons.insert_drive_file_outlined),
                            title: Text(
                              f.name,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: theme.textTheme.bodyMedium,
                            ),
                            subtitle: Text(
                              '${f.uploaderName} · ${_sizeLabel(f.size)} · ${_dateLabel(f.createdAt)}',
                              style: theme.textTheme.labelSmall?.copyWith(
                                color: theme.colorScheme.onSurfaceVariant,
                              ),
                            ),
                            trailing: canDelete
                                ? IconButton(
                                    icon: const Icon(Icons.delete_outline,
                                        size: 20),
                                    onPressed: () => _delete(f),
                                  )
                                : null,
                            onTap: () => _downloadHint(f),
                          );
                        },
                      ),
                    ),
    );
  }

  String _sizeLabel(int bytes) {
    if (bytes >= 1024 * 1024) return '${(bytes / 1024 / 1024).toStringAsFixed(1)} MB';
    if (bytes >= 1024) return '${(bytes / 1024).toStringAsFixed(0)} KB';
    return '$bytes B';
  }

  String _dateLabel(String iso) {
    final d = DateTime.tryParse(iso);
    if (d == null) return '';
    return '${d.year}/${d.month}/${d.day}';
  }

  Future<void> _uploadFile() async {
    final picked = await FilePicker.pickFile();
    final path = picked?.path;
    final name = picked?.name;
    if (path == null || name == null) return;
    final file = File(path);
    final size = await picked!.length() ?? 0;
    if (size > 20 * 1024 * 1024) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('文件超过 20MB 上限')),
        );
      }
      return;
    }
    setState(() => _uploading = true);
    try {
      final repository = ref.read(chatRepositoryProvider);
      final uploaded = await repository.uploadMedia(
        kind: 'file',
        file: file,
      );
      await repository.addFile(
        widget.conversation.id,
        name: name,
        url: uploaded.url,
        size: size,
      );
      await _load();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('上传失败：$e')),
        );
      }
    } finally {
      if (mounted) setState(() => _uploading = false);
    }
  }

  Future<void> _delete(ConversationFile f) async {
    try {
      await ref.read(chatRepositoryProvider).removeFile(f.id);
      await _load();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('删除失败：$e')),
        );
      }
    }
  }

  void _downloadHint(ConversationFile f) {
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text('浏览器打开 $apiBaseUrl${f.url} 可下载')),
    );
  }
}
