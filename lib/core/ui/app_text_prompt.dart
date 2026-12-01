import 'package:material_ui/material_ui.dart';

import '../theme/app_tokens.dart';

/// 统一的单行文本输入弹层：创建群聊、修改群名、添加好友等场景共用。
/// 输入控制器由弹层自身持有并随路由销毁，调用方无需（也不应）自行创建。
/// 返回输入内容；取消或关闭时返回 null。
Future<String?> showAppTextPrompt(
  BuildContext context, {
  String? title,
  required String label,
  String? hint,
  String? initialValue,
  required String confirmLabel,
  String? footer,
  bool stretch = true,
  TextCapitalization textCapitalization = TextCapitalization.none,
}) {
  return showModalBottomSheet<String>(
    context: context,
    isScrollControlled: true,
    builder: (_) => _AppTextPromptSheet(
      title: title,
      label: label,
      hint: hint,
      initialValue: initialValue,
      confirmLabel: confirmLabel,
      footer: footer,
      stretch: stretch,
      textCapitalization: textCapitalization,
    ),
  );
}

class _AppTextPromptSheet extends StatefulWidget {
  const _AppTextPromptSheet({
    required this.label,
    required this.confirmLabel,
    this.title,
    this.hint,
    this.initialValue,
    this.footer,
    this.stretch = true,
    this.textCapitalization = TextCapitalization.none,
  });

  final String? title;
  final String label;
  final String? hint;
  final String? initialValue;
  final String confirmLabel;
  final String? footer;
  final bool stretch;
  final TextCapitalization textCapitalization;

  @override
  State<_AppTextPromptSheet> createState() => _AppTextPromptSheetState();
}

class _AppTextPromptSheetState extends State<_AppTextPromptSheet> {
  late final TextEditingController _controller =
      TextEditingController(text: widget.initialValue);

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: EdgeInsets.only(
        bottom: MediaQuery.viewInsetsOf(context).bottom,
      ),
      child: SafeArea(
        child: Padding(
          padding: const EdgeInsets.all(AppTokens.spaceLg),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: widget.stretch
                ? CrossAxisAlignment.stretch
                : CrossAxisAlignment.center,
            children: [
              if (widget.title != null) ...[
                Text(widget.title!, style: theme.textTheme.titleLarge),
                const SizedBox(height: AppTokens.spaceLg),
              ],
              TextField(
                controller: _controller,
                autofocus: true,
                textCapitalization: widget.textCapitalization,
                decoration: InputDecoration(
                  labelText: widget.label,
                  hintText: widget.hint,
                ),
              ),
              const SizedBox(height: AppTokens.spaceLg),
              FilledButton(
                onPressed: () => Navigator.pop(context, _controller.text),
                child: Text(widget.confirmLabel),
              ),
              if (widget.footer != null) ...[
                const SizedBox(height: AppTokens.spaceSm),
                Text(
                  widget.footer!,
                  textAlign: TextAlign.center,
                  style: const TextStyle(
                    fontSize: AppTokens.sm,
                    color: AppTokens.inkFaint,
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}