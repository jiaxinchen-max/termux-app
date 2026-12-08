# AndroidIDE native Java 语言服务适配

当前运行版本为 v34。静态成员索引在独立后台线程构建，普通源码编辑复用同一类库索引。[v34 对应源码](https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/androidide-java-language-source-709acef65c48d68329ef919912c9761aa2174429792c37367ac48a0021d614da.zip)

使用固定上游 `77ee1a3` 的定制 javac 及原始 FindCompletionsAt、FindReferences 等 AST 访问器。
主机适配代码位于 src/，原始文件位于 upstream/ 并逐字节校验；保留 GPLv3 版权声明。

服务运行在现有 Termux native JDK 中，使用真实模块源码、编译依赖和 Android 平台类路径。
请求支持未保存文档覆盖、文档版本和项目身份，关闭 stdin 或显式 shutdown 即退出。
禁止注解处理和类文件生成，不初始化原 AndroidIDE Application、ToolsManager 或第二套 Termux。
这只是编译器和语义协议的适配，不代表完整 JavaLanguageServer、代码动作或 XML 服务已经移植。

Java 格式化使用固定上游 Google Java formatter。组件与对应源码由 `tools/ide/package-java-component.py` 打包。
发布构建前清理四个 JVM 工程，再执行 `:ide-java-language:test :ide-java-language:serverJar`；
Gradle 增量编译可能使用丢弃构造参数名的 ABI stub，使匿名类的局部变量调试表与干净构建不同。
对应源码包可独立构建，不依赖 Android Gradle 插件或完整 AndroidIDE checkout。

签名帮助参照固定上游 SignatureProvider 的 scope/member/constructor 枚举，复用原 javac 的可访问性、
成员类型替换、词法 token 和 AST 参数区间。支持已导入静态方法、实例/静态调用、继承重载、
泛型接收者与方法界限、new/this/super 构造器和 varargs；已解析重载排在前面，歧义或错误调用不标为已解析。
嵌套调用、字符串/文本块、注释、泛型、数组和 lambda 中的逗号不计作外层参数分隔符。
响应包含 label、parameters（参数类型）、activeParameter（0基，-1表示无对应参数）及 active。
元数据 signatureHelp=overloads-v1；至多256个重载、单个标签8192字符，超限明确失败，不静默截断。
签名文档/依赖源码补充未接入；自动交互由宿主消费本协议实现，不初始化原完整 LSP。

导入补全参照固定上游 ImportCompletionProvider/ClassNamesCompletionProvider：真实源码声明、依赖和平台类型形成有界类库存，import语句补包/类型/成员类型及可访问静态成员；标识符候选可携带importEdit，在宿主和类型替换一起单步撤销。显式导入/当前包/局部成员类型/类型形参冲突不重绑；通配歧义用显式导入消解。保留类JavaDoc、普通许可证头和CRLF，未加入原重构/代码动作全套。metadata completion=imports-v1；库存最多100000类型、结果最多1000，超限明确失败。

导入动作直接使用固定上游ImportOrderer（Google风格排序，不删未使用项）和RemoveUnusedImports（javac AST名称扫描，保留JavaDoc引用与星号导入，移除当前包/java.lang导入）。它不是完整符号绑定：同名的变量引用也会保留导入，不需要同步或平台/依赖类路径。返回formatted全量预览，不写盘；输入上限128Ki UTF16，解析错误或非连续导入分组按上游报错。metadata importActions=google-v1，操作sort-imports和remove-unused-imports。完整绑定下的导入消歧、批量补全与样式设置仍待接入。

## 依赖源码定义导航

`sourceNavigation=attachments-v1` 为宿主扩展协议。`module.sourceAttachments` 是同步模型提供的 `{binary,sources}` 数组，binary 必须属于本模块 classpaths/bootClasspaths。项目源码定义优先；二进制定义只读取 javac 实际选中 JAR/类目录对应的源码 ZIP/JAR，按最外层类型定位 `.java`，在独立的内存 javac 上下文中按声明类、成员名和擦除参数类型匹配。显式构造器跳到自身，隐式默认构造器跳到类。支持 Java 源码中的重载、字段、嵌套类、继承声明、泛型擦除和 varargs；不依赖源码名称猜测重载。

外部 location 附带 `source={archive,entry,text}` 和该文本内的 UTF16 start/end；不解包、不修改依赖、不把附件注入工程诊断/补全。单文件上限 128 Ki UTF16 字符，读取字节有界，非 UTF8/含 NUL 拒绝。缺少附件、缺少对应文件或找不到精确声明时返回空结果。只消费 Gradle 已提供的附件，不下载猜测坐标的源码，不提供反编译、SDK/JDK 源码自动发现、Kotlin 导航或依赖文件内继续查询。上游 `findAnywhere`/RemoteDefinitionProvider 未实现这一二进制附件链路；本部分是适配器扩展，仍使用固定的 relocated javac 解析符号。

## 实现抽象方法

`codeGeneration=abstract-methods-v1` / `language/implement-methods` 对当前光标所在类或匿名类生成继承抽象方法占位实现，返回 `formatted` 与 `generatedMethods`，沿用请求文件、版本及项目身份收据。按原 ImplementAbstractMethods 的 javac 成员枚举思路，复用同提交的 JavaPoet MethodSpec/类型模型/写出器；Android 绑定的原 Rewrite 与 JavaPoetUtils 保留为锁定参考，不编译进 native 服务。

适配器按接收类型替换泛型，合并同签名及协变返回，跳过已有/默认实现，保留重载、varargs、嵌套类型及递归泛型边界。生成 public、无 checked throws 的合法 override，占位体抛出 UnsupportedOperationException。类型全部限定，避免用户同名声明；原 JavaPoet 隐式缩写 java.lang 的行为由 source-adaptations.json 只在远程生成编译视图中修正，原源码哈希不变。仅插入方法，不重排原正文/导入，沿用 CRLF 和宿主缩进；最多100个方法及原128Ki UTF16 文档上限。不处理接口/enum/record、自身已声明的 abstract 方法体转换或有冲突/未解析的继承签名。

JavaPoet 原 Apache2/GPL 修改头与完整 Apache2 许可随源码及 JAR 保留；JetBrains annotations 24.0.1 仅为编译依赖，不进入运行组件。本轮测试可运行 `:ide-java-language:test --tests com.termux.ide.java.JavaImplementMethodsTest`，组件构建及测试限远程 Linux。

## 按字段生成 Getter/Setter

`accessors=fields-v1` 宣告 `language/accessor-fields`（列举当前类实例字段）及 `language/generate-accessors`（`selectedFields` 为字段名数组）。参照同一提交的 FieldBasedAction/GenerateSettersAndGettersAction，两个 Android 绑定 Kotlin 文件作为锁定参考，不进入编译。使用 javac 字段类型和 JavaPoet；遵循上游 `getX`/`setX` 命名（boolean 也用 `getX`），生成 `return this.x` / `this.x = x` 实际方法体。只处理当前普通类/嵌套类的声明字段，不含 static 或继承字段；final 字段只生成 getter。已有或继承的相同擦除签名保持不变，可补齐缺少的一侧；全限定类型避免导入遮蔽。用户勾选后再生成预览；空/过期字段、命名冲突或未解析类型拒绝生成。沿用 CRLF、宿主缩进及128 Ki UTF16容量，最多100字段；不提供自定义命名前缀、fluent setter、record/interface/enum或更广代码生成。定向组件测试为 `com.termux.ide.java.JavaAccessorsTest`。

## 按字段生成构造器

`constructors=fields-v1` 宣告 `language/constructor-fields` 和 `language/generate-constructor`，后者接收非空 `selectedFields`。固定 GenerateConstructorAction 为Kotlin参考，使用原javac字段类型和JavaPoet生成public构造器，参数按声明顺序排列，依次执行`super()`和`this.field = field`。排除static/继承字段及声明时已初始化的final；所有未初始化final必须选中。已有擦除参数签名（包括泛型/varargs）拒绝重复；父类必须具有可访问的非泛型无参构造器，按接收类型替换其throws。候选在同一组源码/打开草稿和类路径中重新分析，新增Java错误会拒绝返回编辑（包括移除隐式无参构造器导致的调用方错误）。不写磁盘、不运行注解处理或生成class。

仅支持有名普通类/嵌套类；interface/enum/record、匿名类、非static成员父类、泛型父类构造器及“空白final+实例初始化块”须手动处理，不自动生成空参数构造器。最多100字段/128Ki UTF16，保留CRLF/缩进/旧正文，类型全限定。JavaPoet构造器名字通过source-adaptations.json向生成编译视图增加emitConstructor重载传入，原上游字节不改。定向组件测试为`com.termux.ide.java.JavaConstructorTest`。

## 按字段生成 toString()

`toStringGeneration=fields-v1` 宣告 `language/to-string-fields` 和 `language/generate-to-string`（非空 `selectedFields`）。固定同提交 GenerateToStringMethodAction.kt 为未编译的Kotlin参考。按当前有名普通类/嵌套类的字段声明顺序生成 `@java.lang.Override public java.lang.String toString()`，格式为 `ClassName[field=value, other=value]`；使用 `this.field`，沿用上游Java字符串拼接语义（null显示null，数组显示Java对象标识，不展开元素）。final字段可选，排除static/继承字段，不支持空字段选择、匿名类/interface/enum/record。已有本类零参数toString（含abstract）或继承final实现时拒绝，不覆盖已有正文；带参数重载不阻止生成。

使用真实同步模型及全部打开草稿，候选复用构造器的同类路径编译诊断比较，拒绝新增错误；字段选择和预览保留收据、取消及重建隔离，确认后只插入草稿，可单步撤销，不保存。最多100字段/128Ki UTF16，保留CRLF/宿主缩进/旧正文/导入。定向组件测试为`com.termux.ide.java.JavaToStringTest`，其中一个用例仅在远程Linux用系统javac编译并执行生成结果，核对实际值/null/数组输出。

## 覆盖父类方法

`overrideGeneration=methods-v1` 宣告 `language/overridable-methods` 及 `language/generate-overrides`（`selectedMethods`为查询返回的擦除签名id数组）。固定OverrideSuperclassMethodsAction/JavaParserUtils为Kotlin参考，不编译Android依赖。基于javac继承成员、接收类型替换、可访问性及覆盖关系，过滤final/static/private、已有本类签名和直接来自Object的方法；按重载分别选择，保留泛型/方法边界、协变返回、varargs及可用符号参数名。最多1000候选、100选中方法和128Ki UTF16文档，空/过期/冲突/未解析签名拒绝生成。

生成public、全限定Override/类型的覆盖方法。具体方法调用super并保留返回值和checked throws；直接接口默认实现使用合法的Interface.super，继承自父类的默认实现通过super。抽象方法遵循上游默认占位行为：void空体、boolean false、数值/char 0、引用/数组null，须用户填写业务逻辑；不拷贝原实现正文或注解，不自动补取附件中的参数名。仅支持有名普通/嵌套类，不支持匿名类/interface/enum/record；复杂冲突、捕获类型或无法生成合法super调用的情况须手动处理。候选用同一源码/草稿/类路径再分析，拒绝新增Java错误。沿用预览/收据/取消/CRLF/宿主缩进/选区和单步撤销，不改旧正文或imports、不保存。定向组件测试为`com.termux.ide.java.JavaOverrideMethodsTest`，包括远程编译并执行具体/抽象方法结果。

## 语法扩大选区

`language/expand-selection`接收offset/selectionEnd（UTF16半开区间），metadata selectionExpansion=ast-v1。固定JavaSelectionProvider、FindBiggerRange、Locations及IDEEditor/ExpandSelectionAction原字节为未编译参考；native scanner保留后序最先命中、方法体/try/finally和顶层类/package特判及Range原行列包含规则。空树/合成位置忽略，反向/越界/拆分代理对拒绝，未找到更大范围返回原选区；源文件末尾注释空白不保证纳入编译单元范围。不改变正文或撤销记录，不提供缩小/选择历史。宿主核对全部草稿和原选区，移动光标/换标签/重建后拒绝旧结果。定向组件用例为JavaSelectionTest。

## 声明抛出异常

`exceptionFix=add-throws-v1` 宣告 `language/add-throws`。请求附诊断身份 `diagnostic={file,start,end,code,message}`，仅接受当前文件真实 `compiler.err.unreported.exception.need.to.catch.or.throw` 错误；服务重新编译全部草稿并精确核对，异常类型从javac诊断参数取得，不解析或信任UI传入的类型名。固定AddThrowsAction.kt/AddException.java原字节为未编译参考；按诊断位置定位最近的方法/显式构造器，以全限定类型加入throws，不自动改imports或格式化正文。已有throws时在最后类型后插入，保留尾注释/CRLF/Unicode和其他正文。

使用同一来源/类路径重新分析修改后的代码，要求选中诊断减少且不新增错误；若破坏override约束或使调用者产生未捕获错误则拒绝，不自动传播到调用者、不生成try/catch。lambda、字段/初始化块及隐式构造器须手动处理；当前只接已解析的声明异常类型，不支持类型变量/capture、implicit-close专门诊断或移除unused throws。单文档128Ki UTF16上限，宿主预览/确认只改草稿，保留选区、单步撤销和全部打开草稿收据，取消/重建不应用。定向组件测试为JavaThrowsTest。

## 抑制 unchecked 警告

`warningFix=suppress-unchecked-v1` 宣告 `language/suppress-unchecked`。与throws修复一样提交诊断file/start/end/code/message，在全部来源重新分析后只接受实际WARNING/MANDATORY_WARNING及`compiler.warn.unchecked.*`代码。固定SuppressUncheckedWarningAction.kt/AddSuppressWarningAnnotation.java为未编译参考；按诊断AST定位方法或显式构造器，在其声明前加`@java.lang.SuppressWarnings("unchecked")`，不修改方法体、imports或其他方法。lambda中的警告抑制到所在方法；字段/类初始化块不跨类边界寻找外层方法。

已有注解通过符号核对是否为java.lang.SuppressWarnings；同名自定义注解不覆盖。原注解为单值/常量时包装成数组，已有数组则追加，保留value=形式、其他值、注释和尾逗号。保留原CRLF/CR/LF和Tab缩进；Unicode转义形成的数组分隔符等无法安全定位的源码拒绝。共享重编译检查保持新增错误拒绝，并将目标诊断计数检查扩展到警告，必须确认选中警告减少。单文档128Ki UTF16，预览确认才改草稿，保留选区/单步撤销与全部打开草稿收据，取消或重建不应用。

本轮只接unchecked警告抑制，不消除泛型类型不安全，也不处理rawtypes/deprecation或包装成compiler.warn.prob.found.req的其他诊断。原上游仅对raw成员调用代码开放入口，宿主扩展到compiler.warn.unchecked.*。定向组件测试为JavaSuppressUncheckedTest；包含一条共享throws诊断计数的窄验证，不跑旧全量套件。

## 未使用 throws 提示与移除

`unusedThrows=checked-v1`宣告`language/remove-unused-throws`；`language/diagnostics`显式传`includeUnusedThrows=true`才附加`ide.java.unused.throws` INFO，旧直接API默认保持原始javac诊断。宿主根据metadata显式开启提示；最多100条，INFO使用低优先级标记。固定DiagnosticVisitor/DiagnosticsProvider、RemoveUnusedThrowsAction/RemoveException为未编译参考，原异常名与消息文本保留。

当前分析无ERROR时，对有源码方法体/显式构造器的已解析受检异常声明，检查throw、方法调用及构造器调用的类型；使用子类型关系而非异常名相等判断观察到的异常。lambda及内部类方法独立，未知类型/类型变量、资源关闭或局部/匿名构造器等无法可靠判断时保守跳过；abstract/native和RuntimeException/Error不提供提示。捕获掉的异常也保守视为观察到，尚非完整异常效果/控制流分析。

按真实INFO的file/start/end/code/message重新分析并匹配候选。使用javac lexer删除所选异常类型token和对应逗号；最后一项同时删除throws关键字，保留注释/空白、其他类型、方法体及CRLF，包括类型名内部注释和转义关键字。源码和所有已知草稿重新编译，要求目标提示减少且不新增错误，调用方catch因删除声明变成非法时拒绝；不重写调用方或传播到外部分析范围。单文档128Ki UTF16，沿用预览/取消/重建、全部草稿收据和单步撤销。定向组件测试为JavaUnusedThrowsTest。


## Android API completion information (v15)

metadata.apiInformation=android-platform-v1. Completion kind remains unchanged; optional api={since,deprecated,removed} comes from actual javac symbols and the SDK platform data/api-versions.xml next to selected boot android.jar. Original AndroidIDE API parser/registry/models are compiled in ide-api-versions. Binary ownership is checked against selected android.jar; source and other binary symbols do not receive platform metadata. Member lookup uses erased JVM descriptors including nested/array/generic types and implicit enclosing constructor parameters; API inception-only information is omitted. Static overload groups without a unique member do not receive guessed metadata. Missing/invalid API data keeps normal completions working; cancellation remains cancellable. No API database or SDK is embedded. Only Kotlin runtime is added to this optional JVM payload; host APK has no parser dependency.


## Exact diagnostic imports (v16)

language/add-import revalidates an actual current compiler error and unqualified identifier AST range, then reuses JavaImports inventory/accessibility/conflict/header edits with exact simple-name filtering before resolving symbols. Single-code-point names (including supplementary letters) work without broadening normal completion prefixes. Metadata diagnosticImports=exact-types-v1. Public top-level source/platform/dependency types only; no new nested/static/batch import claim. All drafts and compiler limits remain in force.


## Signature source information (v17)

Optional documentation and parameterNames fields preserve existing label/parameters/active fields. Original AndroidIDE MarkdownHelper.asMarkdown(DocCommentTree) is compiled in an explicit generated copy; unused MarkupContent models/factory are omitted. Original raw bytes remain pinned. JDK DocTrees supplies the summary; inline-tag punctuation may be segmented differently by this pinned compiler. No separate sentence splitter or markup engine is added. The adapter limits summary length/nodes and brace nesting, retains plain text on malformed markup, and keeps signatures/names without oversized documentation. The generated copy rejects a stray closing brace and disables XML external inputs.

Project source and other open drafts use actual attributed method declarations. Binary methods use the exact selected binary's existing source attachment, keyed by owner/name/erased parameter types through JavaSourceNavigation's existing bounded ZIP reader. No metadata is borrowed from another overload or binary. Within a request, each source file is compiled once and immediately closed; only bounded immutable strings/maps remain (16 files, 1024 methods and32Ki summary per file). Missing/bad attachments retain typed signatures. Parameters keep caller-substituted types/varargs; source names are separate optional values. This is not a persistent/incremental compiler service or a full JavaDoc body renderer.




## v18 original formatter style preferences

metadata.formattingStyle=original-google-aosp-v1; language/format and language/sort-imports accept formatterStyle=GOOGLE/AOSP. The original JavaServerSettings.getFormatterOptions/getStyle method bodies are compiled in JavaServerSettings, with only Android preference access replaced by the validated RPC boolean. formatJavadoc remains true. The complete fixed original source/preference file and adaptation SHA are archived and build-verified. Old callers with no field retain the old GOOGLE wire default; current SDK host uses the original AOSP preference default. Invalid style type/value returns an RPC error without changing text. No Android SDK or Gradle model is required for formatting.


## Batch diagnostic imports (v19)

metadata.autoImports=diagnostics-exact-v1. Mirrors the pinned AndroidIDE AutoFixImportsAction interaction (all NOT_IMPORTED names, exact lookup, one choice per ambiguous name, cancel all, one edit), using the already compiled relocated javac and existing JavaImports exact engine. AutoFixImportsAction.kt is an interaction reference, not newly compiled runtime code. Compiler-owned type inventory is shared only within this request. No new type resolver or persistent index.

language/auto-imports returns deduplicated groups (max128); language/apply-auto-imports recomputes groups against all current source drafts and accepts exactly one current candidate per name. Existing ImportEdit offset/prefix/suffix and line endings determine a single combined insertion, then all inputs are recompiled to reject new ERROR diagnostics. No file writes; UI receipts reject stale document/project/peer drafts.


## Original unused-declaration diagnostics and actions (v20)

Full original DiagnosticVisitor.kt, DiagnosticsProvider.kt and DiagnosticCode.kt compile without body changes. Immutable compiler/source/model/cancellation facades replace Android task and FileManager access. Output is opt-in, limited to 100 current-file hints and suppressed when compilation has errors; original unused-throws output is filtered in favor of the prior conservative typed checker. Four original rewrites compile via package-only copies with Android NonNull annotations removed; original removeTree/findMethod/isSameMethod bodies are extracted by the generator. RPC checks exact current hint, accepted kind, source-only target, edit bounds and a full no-new-error compile before returning a single-file draft. Unsupported initializers/multi-declarators fail without mutation. No host analysis engine or persistent global source state.

Original rewrite Range columns expand tabs. Exact monotone inversion of native getColumnNumber transports them back to UTF16 offsets, avoiding the upstream getPosition Tab inverse defect; no original rewrite body is changed. Nine remote cases include exact CRLF/leading/inline Tab conversions/removal.


## Original missing method generation (v21)

CreateMissingMethod and FindMethodCallAt run on the request-owned original compiler. Rewrite body retains original header/parameter/return/TODO and target-source logic; only package, Android NonNull and SLF4J transport are adapted. Full original editorUtil.kt and original EditHelper type/insert/indent methods compile. Scoped preference facade supplies host indentation; Range and line-ending transport preserve target CRLF/Tab. Exact current missing-call diagnostic is revalidated; the one existing source target must belong to current source inputs and fit editor limits. Full compilation of all current inputs rejects new errors and requires the selected missing call to disappear. No parser or parallel method generator. Original unsupported contexts (e.g. duplicate guessed parameter names, unknown target/imports or insertion locations) fail without mutation. Host stages changes as preview/draft transaction, including another source file; no source disk writes.


## Original method-reference completion (v22)

Full original MemberReferenceCompletionProvider compiles with only the logging line removed. Its type dispatch, method-only/accessibility/instance-static filters, overload grouping, upper-bound recursion and constructor-keyword branch now handle JavaAnalysis MemberReferenceTree; ordinary dot-member completion stays on its existing path. Native prefix-only MatchLevel/Item facades preserve the existing RPC ABI and original javac owns types/members. Generic details use existing Types.asMemberOf; overload groups do not borrow one member's API metadata. No new parser, type inventory or persistent compiler. Original unsupported array-value/upper-bound intersection cases and permissive constructor-keyword behavior remain; no target-functional-interface inference or full fuzzy provider claim.


## Compilation cache v23

The running upstream JavaCompilerService cache keeps one compile when all sources match. The original needsCompilation method is locked under upstream/compilation-cache. The compiled adapter keeps that check with canonical file paths and exact editor text in place of timestamps. One stdio client can opt into snapshot-v1 for read-only queries. The cache also checks the model scope and ordered binary classpath identities, including Unix change time, and closes on change, failure, or EOF. The pinned upstream disables method-body partial reparse.

## Identifier class completion (v24)

The optional boolean matchLowercaseClasses follows the pinned IdentifierCompletionProvider class-query gate. Unspecified requests keep the previous exact-prefix behavior for earlier clients. The original Completions.kt matchLevel function and enum are extracted in JavaClassCompletionMatch.kt; the bundled AndroidIDE GPLv3 FuzzySearch inputs are pinned in upstream-lock.json. Only class inventory lookup uses this match policy. Scope, member and import queries retain their existing rules.

## Project replacement draft overlays

The component accepts up to 512 overlays per request with a cumulative 8 Mi UTF-16 character limit. Each editor overlay remains capped at 128 Ki UTF-16 characters. The JSON-RPC frame limit stays 16 MiB.

## Method snapshot coverage in v32

Constructors with explicit this or super calls use the existing javac attribution and class flow pass when the delegation kind and resolved constructor are stable. Changed targets fall back to full javac so overload changes and constructor cycles are checked by the original compiler.

Named local classes can be added, removed or renamed when their names do not overlap other methods. Error-free method snapshots can answer completion and definition in other method bodies of the same type. Bounded syntax errors confined to a closed method body can be diagnosed by the original parser while the last valid attributed snapshot is retained. Unsupported parser errors and declaration changes use full compilation.
