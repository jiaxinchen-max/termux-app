# 编辑器配色示例

将本目录的 `slate/`、`slate-dark/` 两个完整目录复制到 Termux `~/.termux/ide-schemes/`：

```text
~/.termux/ide-schemes/
├── slate/
│   ├── scheme.prop
│   ├── scheme.json
│   ├── editor.json
│   └── java.json
└── slate-dark/
    ├── scheme.prop
    ├── scheme.json
    ├── editor.json
    └── java.json
```

从 IDE“更多 → 编辑器设置 → 配色方案”选择 Slate 并确认。应用采用深色外观时自动读取 `slate-dark`；删除深色变体后使用 `slate`。修改文件后执行“更多 → 重载配色方案”；设置选择前会重新扫描目录。

`scheme.json` 的 `definitions` 定义颜色，`editor.json` 用 `@名称` 引用，也可直接写 `#RGB`、`#RRGGBB` 或 `#AARRGGBB`。文件引用须位于当前方案目录内。无效文件整套退回应用默认，选择仍保留，修复后可重载。

在编辑器设置启用“Tree-sitter 语法”后，`java.json`同时提供Java捕获颜色、粗体/斜体和字符串内HEX颜色预览；局部捕获规则沿用原AndroidIDE命名。未启用插件时只应用界面颜色。补全文字可独立设置`completion.window.text.label/detail/type/api`；API版本来自当前SDK的真实平台符号。完整行为见[产品说明](../../product/android-development.md)。
