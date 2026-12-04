# AndroidIDE 编辑器动作与配色参考

固定 AndroidIDE `77ee1a315f34b9ed74a9da94f94a0dc276f72ff6` 的 CommentAction / UncommentAction 原始字节与 GPLv3 许可；这些 Kotlin 参考不参与编译。宿主 `IdeCodeEditor.commentLines` 使用现有 Sora Content 批量编辑适配，APK 构建校验锁定摘要。

保留上游语义：选区左右所在行均包含（右侧列为0也包含），每行行首插入 `//`；取消时仅删除首个非空白位置的 `//` 两字符，保留缩进/其余空格，不识别块注释或字符串上下文。空白行也参与，重复注释叠加一层。仅 Java 可编辑标签提供菜单，不要求项目模型或语言服务。

宿主额外在插入前校验整个操作的128Ki UTF16容量，超限整批拒绝；保留原换行符，沿用 Sora 选区跟随与单步撤销，动作不保存磁盘。适配期间抑制自动补全和自动签名触发，自动诊断仍按既有去抖执行。

全选直接调用Sora selectAll，允许只读标签；开始长选调用beginLongSelect，仅可编辑标签启用。长选是当前视图的临时模式，不跨标签/重建保留。固定对应两个上游Kotlin动作原字节；Java语法扩大选区的服务/visitor参考位于androidide-java-language。

文件树OpenWithAction通过ACTION_VIEW和`*/*`系统选择器交给外部应用；宿主使用限定`files/home/projects/`的独立AndroidX FileProvider，授权仅所选文件读取，不授予写入、前缀或持久权限，不复制临时载荷。检查项目与可读普通文件；目录禁用。有该文件的未保存草稿时先确认打开磁盘版本，取消/重建不启动；不保存草稿、不新增撤销条目。

文件树新建文件按固定 NewFileAction 选择 Java 类、接口、枚举、Activity 或布局、菜单、绘图资源。Java 文本由宿主移植 ClassBuilder 的输出规则，使用当前编辑器缩进。三个 ProjectWriter XML 模板在宿主内按原字节使用。Activity 沿用 AppCompatActivity，布局沿用原 Material Components 模板并创建在同一源集。新建拒绝现有文件、打开的草稿路径及符号链接。

项目根目录重命名复用RenameAction参考及宿主保留IO收据，迁移项目内草稿/撤销/选区、导航和展开路径、最近项目键；不改Gradle rootProject.name、包名、源码字符串或历史任务记录。只接受宿主合法项目名；正在运行的任务、已有同名目标/孤立草稿或确认后根目录被替换时拒绝。移动前清除旧/新路径模型缓存并要求重新同步；若缓存清理后文件移动失败，原目录保留但也可能需要重新同步。同名操作不清缓存，项目删除仍使用原专门入口。

配色 provider/parser、ColorUtil、重载动作及默认方案同样保留固定提交原字节和摘要，不参与宿主编译。`IdeEditorColors` 适配 `~/.termux/ide-schemes/<key>/scheme.prop` 目录，使用 `scheme.name/version/isDark/file` 元数据、JSON `definitions`、内联或文件引用 `editor`，以及按当前宿主外观选择的 `-dark` 变体。设置确认后保存方案键；重载、确认设置或打开标签重新后台读取，旧加载结果通过 generation/cancel/release 检查丢弃。无效文件整套回退应用默认而不删除选择；不改文档、选区、撤销或磁盘正文，不写配色缓存。

解析35个上游editor键；其中补全API/type独立文字角色仅验证，宿主无对应控件，其余补全文字/当前项映射Sora标准角色。原Tree-sitter语言捕获配色/局部规则和HEX跨度现已在独立androidide-treesitter v2插件实际编译接通；这里仍保留参考字节。未启用可选插件时保持基础词法配色。支持HEX `#RGB/#RRGGBB/#AARRGGBB` 和直接 `@definition`，不支持别名链。只检查按名称排序的前64个目录条目（含深色目录）；元数据最多4KiB、单个JSON最多64KiB、definitions最多256个、JSON嵌套最多32层，文件引用须位于当前方案目录内。用法及可用示例见[产品说明](../../docs/product/android-development.md)与[Slate方案](../../docs/examples/ide-schemes/)。

粘滞滚动保留EditorPreferences、editorPrefExts、CodeEditorView、BaseIncrementalAnalyzeManager及Java blocks.scm的固定提交原字节。宿主开关默认关闭，直接控制原Sora stickyScroll（最多3行、优先外层、选区自动收起、换行隐藏）；`IdeJavaBlocks` 复用增量分析器的已闭合跨行花括号栈/按结尾排序规则，接入现有IdeSyntax后台快照并调用Styles.finishBuilding生成起点索引。仅Java标签提供数据；编辑立即清空旧块，异步版本/卸载检查阻止过期结果。不是Tree-sitter或增量语法分析；忽略注释/字符串/字符/文本块，遇Unicode转义或超过256层/1000块整批不提供区域。分行声明仅固定左花括号行，其他语言/精确语法范围仍待完成。

布局设计器保留 PreviewLayoutAction、UndoManager（默认30步）、ViewAddedAction/ViewRemovedAction/AttrUpdatedAction、WidgetDragListener、ViewToXml 和 LinearLayoutAdapter 的固定提交原字节，均不参与编译；upstream-lock.json 在 APK preBuild 核验完整清单与 SHA256。宿主 IdeLayoutDocument/IdeLayoutPreview/IdeLayoutDesigner 适配 XML 草稿、原生控件白名单、层级/属性/资源、原生拖放、有限历史和一次编辑器撤销；不是直接引入整个 uidesigner/xml-inflater/AAPT 项目资源引擎。默认资源读取及渲染边界见产品说明；项目主题、复杂布局、自定义控件和配置资源仍待迁移。未知 XML 数据保留，编辑后由 DOM 序列化可能归一化格式，未修改/撤销回初始时保留原文。

运行日志导出固定ShareableOutputFragment和EditorBottomSheet的输出分享参考原字节及GPL许可，不参与编译。宿主适配为用户显式选择的SAF文档导出：原子捕获当前会话及筛选结果、独立有界只读私有快照、选择器重建恢复、忙状态排队、取消/失败清理；不修改日志客户端AAR、项目源码、编辑器草稿或撤销。
