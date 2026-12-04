# AndroidIDE Tree-sitter 可选插件

AndroidIDE 固定提交 `77ee1a315f34b9ed74a9da94f94a0dc276f72ff6` 的查询、语言捕获配置、`TsLanguageSpec`、`TsScopedVariables`、`LineSpansGenerator`、谓词及跨度工厂实际编译运行。`TsAnalyzeWorker.updateCodeBlocks` 方法由构建脚本提取，保留原版权。`upstream/` 全部文件逐份校验，不修改原文件。

SDK 适配器在现有后台快照任务里解析，返回纯 Sora `MappedSpans/CodeBlock`；所有原生树、查询、字符串、游标和 parser 在返回前关闭。保留宿主已有 `IdeCompletionLanguage`，不另开原协程分析器。共享已固定的 Sora、Kotlin 1.9.24 和 AndroidX collection 1.4.0 ABI。

支持 Java、XML、JSON、Kotlin（kt/kts）和日志。原语法产生代码块时直接用于 Sora 粘滞滚动；原 Kotlin/日志查询未提供代码块，不能称为已增加这两者的精确块查询。基础配色映射现有 Sora 角色。v2新增原语言配色解析、StyleDef及HEX跨度工厂：自定义前景/背景、粗体/斜体/删除线、completion、maybeHexColor和local.*规则均由固定原源码处理。v3增加Java原括号换行，完整查询缩进、注入、增量树和项目语义服务仍未迁移。

设置默认关闭，启用后经现有下载器校验并安装外部 DEX/JNI JAR。主 APK 不含实现、查询和 native 库。Android 8+；包内提供四 ABI，加载器只提取当前进程 ABI 的六份固定 `.so`，与 DEX 一起设为只读。只接收内置 pin，不加载工程提供的库或查询。

输入上限 128 Ki UTF16 单元、8192 行，原生解析超时 500 ms，游标每次 20 万匹配、输出 10 万跨度；编辑/切换/重建取消后拒绝过期快照。失败时保留文本、选择和撤销，使用原基础配色，提示重新打开或应用设置重试。

编译副本的显式变更见 `tools/ide/build-syntax-plugin.py`：使用原绑定默认非池化 factory；删除仅供原池使用的回收强转及日志依赖；增加取消/匹配预算；修复行相对跨度终点、根 scope 出栈边界、`#eq?` 字符串操作数及 `#any-of?` 最后一候选遗漏。没有引入另一套 parser 或语法模型。

绑定和 native 库采用官方 Maven Central `4.3.1` AAR，逐份固定 SHA256；对应源码标签 `fb827ceac87a675284eb72c03251524f6ebdd34a`、六个引擎/语法子模块提交、原始源码和逐份摘要在 `native-source/` 与 lock 中。保留各自 LGPL/GPL/MIT 许可。**这里没有从 C/C++ 重建原 AAR**；离线复现证明的是 SDK 适配器及整个交付 JAR 的字节复现，native 字节复用已固定输入。

SDK 构建使用现有宿主产生的、SHA 固定的 Sora ABI JAR：

```sh
python3 tools/ide/build-syntax-plugin.py \
  --java-home "$JAVA_HOME" \
  --sora-jar /path/to/verified/sora/classes.jar
```

需要 Android SDK 34/build-tools 34.0.0、JDK17 及 lock 所列的 Kotlin 编译器缓存；不联网、不启动 Gradle、独立 JVM 服务、容器或 VM。源码 ZIP 解压到新目录后执行同一脚本即可复现，指定外部 Sora ABI 路径和 SDK/Gradle 缓存路径。


## v2 配色快照

宿主已有配色目录/元数据/深浅变体选择不变。仅启用Tree-sitter时读取根JSON的`languages`数组；允许内联对象及当前方案目录内的`@文件`，每份64KiB、最多16份、合计256KiB；definitions仍限256项。未启用插件时不读取这些引用，不触发下载。引用越界/坏JSON/无效语言配色整套回退，保留所选键与正文。

语言解析及HEX跨度代码仍在可选DEX内，使用Android SDK JsonReader适配原流式解析器，不增加Gson依赖。样式/局部规则最多256项，颜色最多2048个；分配1024..3071的独立ID，宿主只接收整数颜色并在应用方案前一次性设置。配置快照在插件中只缓存最近一份，无Context/文件句柄；颜色更新经原Sora事件使旧分析失效，不改草稿/选区/撤销。

`ThemedSyntaxPlugin`独立扩展原v1 ABI，避免依赖宿主D8对接口default方法的改写行为。原v1基础接口保持，旧插件仍能提供基础语法。AndroidX core的ColorUtils与宿主共享，编译ABI固定1.13.0 AAR摘要。

显式适配另含：Span接口静态工厂改用具体SpanFactory；Sora快照重复列边界保留最后生效的跨度并保留常量颜色resolver；同起点先解析局部引用、其余按后定义捕获优先；Kotlin nullable_type标点用原节点实际尾部问号范围，避免覆盖整个类型。原语法把`?`隐藏为`_quest`，所有查询SCM仍保留原字节，不伪造新的token或语法。原始文件及生成副本摘要均在构建锁/报告中。


## v3 Java括号换行

编译原BaseNewlineHandler、TSBracketsHandler和TSCStyleBracketsHandler，保留括号相邻空白检测、completion=false跨度门禁、tabSize缩进及光标回移算法。只把TreeSitterLanguage依赖改成不可变useTabs函数；生成副本额外保留当前行或EOF前一行的LF/CRLF/CR，并按分隔符实际长度回移光标。默认string捕获遵循原配色completion=false，用户自定义语言样式仍可覆盖。

NewlineSyntaxPlugin是独立可选扩展接口；旧v1/v2仍可加载而无该能力。宿主保留IdeCompletionLanguage并转发处理器，设置变更/关闭插件/文档销毁立即清理，当前快照完成后才挂接本语言处理器。处理器不解析语法、不做IO；普通与IME Enter均走原Sora处理链。按原JavaLanguage，只有Java注册这组规则；XML/JSON/Kotlin/日志不冒充已接入同一规则。完整TreeSitterIndentProvider、查询缩进、增量树与其他语言换行继续待移植。


## v4 Java查询缩进候选

原TreeSitterIndentProvider、contentExt与nodeExt编入SDK插件，总38份原源码/提取面。复用原Java indents.scm。Sora在插入换行前询问缩进，因此薄适配只构造虚拟目标行，再调用原provider求绝对缩进并转成相对空格数；不替换原补全Language，原括号双换行仍优先。原生树/查询/UTF16缓冲均在返回前关闭，不跨ABI保存原生句柄；查询文本在工作线程准备。

同步请求限32Ki UTF16/2048行，原生解析20ms、请求预算50ms、游标4096匹配状态/2万工作单元及最多256空格。超限、取消、AUTO/ERR哨兵和坏语法回退Sora基础缩进，不生成巨大空格串；大文件继续原基础行为。独立IndentSyntaxPlugin扩展保留旧v1/v2/v3基础ABI；共享Sora IntPair/AndroidX集合ABI明确保留，不加重复工具实现。

显式生成副本修正：前一非空行定位按实际空格+Tab的UTF16字符数，避免把视觉Tab宽度当字节；修正原表达式二次左移；行处理标记按Boolean值和逻辑或传播，保留原Lua语义，false标记不能遮住同起点祖先。KTX trimmedLength直接调用其对应Android SDK TextUtils方法，不增加KTX库。固定XML/JSON查询仍使用旧indent/outdent捕获，原provider只识别新捕获，故本轮仅声明Java；完整增量树与其余语言缩进继续待迁移。验证/交付记录在宿主迁移变更中。


## v5 per-editor incremental native trees

Compiles the complete pinned TsTextDocument.kt without source modifications and the original TextInit/TextMod message classes extracted from the already pinned TsAnalyzeWorker.kt. Its doInit/doMod/reparse methods actually own and update the original UTF16String, TSParser and TSTree. The transport derives one bounded changed interval from consecutive immutable snapshots and delivers original delete/insert messages after original TSTree.edit calls; the next parse receives that edited old tree. Native point columns use UTF16 bytes and LF rows; boundaries expand around surrogate pairs and CRLF so editor snapshots with CR-only delimiters also remain correct. No replacement parser or syntax model is introduced.

IncrementalSyntaxPlugin adds an explicit per-editor Session. Queries, locals, spans, HEX handling and blocks still use the original compiled pipeline; each result is fully detached before returning, with no native handle in host styles. Same-text palette updates reuse the native tree. Stateless v1-v4 analyze entry points open and close a temporary session, preserving old callers. At most16 live documents,128Ki UTF16/8192 lines per document,500ms native parse and existing query/span budgets apply. Each session has one owning editor worker and closes on disable, detach, cancellation failure or lexical fallback; the host queues close before shutting down that worker. Newline and indentation retain their previous independent bounded behavior.

The SDK adapter and complete delivery are reproduced locally with fixed Sora/SDK ABI inputs. All six JNI libraries/four ABIs remain the existing SHA-pinned upstream AAR bytes; no standalone JVM engine or native library is compiled on the host.

## v6 query indentation and v7 JSON bracket newlines

XML and JSON indentation queries are adapted from the pinned captures to the original `TreeSitterIndentProvider` vocabulary. Virtual indentation snapshots normalize line separators to LF. The editor retains its original separators and UTF-16 offsets.

JSON uses the original `TSBracketsHandler` for indentation, line separators, and caret movement. Before expanding a pair, the adapter verifies the empty object or array against the current text with the pinned JSON grammar. This check excludes brackets in strings or comments while highlighting catches up with edits. The check is limited to 32 Ki UTF-16 units and a 20 ms parser timeout. JSON rules run when the optional plugin is enabled, independently of the Java options.

The compiler stage runs on Linux with `--compile-only` and the pinned Android 34 API JAR. The Android SDK stage uses `--compiled-input` to verify the source and API inputs before D8 packaging. Both stages can run offline with the pinned dependencies.

## v8 editor language coverage

Kotlin query indentation uses the original AndroidIDE provider and a small query for the pinned Kotlin grammar. Kotlin sticky ranges use the nvim-treesitter folding query at `cf12346a3414fa1b06af75c79faebe7f76df080a` with its Apache 2.0 license. The generated block adapter maps native byte offsets through the Sora indexer, including CR-only documents.

Kotlin bracket pairs and matching XML tags reuse the bounded parser check and the original newline formatter. Query indentation indexes the temporary LF text without constructing an editable Sora document. It supports snapshots up to 128 Ki UTF-16 units and 8,192 virtual lines, with a cursor range around the target for Kotlin and larger documents. After preparing the bounded input and fixed query, parsing keeps its 20 ms timeout and query evaluation uses the original cooperative 50 ms deadline and work limit.

When the latest analyzed LF snapshot matches the editor, Enter edits a native copy of that tree before parsing the virtual newline. The editor worker keeps ownership of its original tree. Unmatched snapshots and CR text use the bounded cold path.

JSON highlighting keeps detached per-line query results for the current editor and palette. A same-line edit within a valid scalar can reuse unaffected rows when Tree-sitter reports no structural changes. Structural edits, invalid syntax and palette changes rerun all queries. Block ranges continue to be recomputed.

## v9 incremental highlight queries

The detached row cache now covers Java, Kotlin, XML, JSON and logs. The edited span must stay inside a recognized token, JSON pair, XML element or log record with matching old and new boundary positions. Both trees must be valid and Tree-sitter's structural change ranges must stay inside that region. All rows intersecting the region are queried again. Unchanged suffix rows move with the line count, including changes to multiline comments or nested JSON values.

Java and Kotlin name edits, string interpolation, custom local rules, and unsafe structural changes rerun the full highlight queries. Palette changes invalidate the cache. The per-document cache is capped at 24,000 spans. The original local scopes and sticky block queries are recalculated.
