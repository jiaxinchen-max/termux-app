当前已交付：设计器ART v12（811,363字节）、资源合并JVM v3（7,518,253字节）；主APK48,893,757字节，release116资产。系统预览图片/状态色已真实AGP、SDK像素及保存输出构建验证，新增原Tree-sitter语法及配色插件v2，见文末。

# IDE 插件边界

IDE 新增功能优先采用按需插件；复用固定上游源码，避免把可选引擎和大资源加进主 APK。现有编辑器 UI 不在本轮整体拆包。

|范围|运行位置|宿主保留|
|---|---|---|
|Java/XML/Gradle tooling/源集资源合并|按需下载的固定 JAR，Termux JVM 独立进程/RPC|入口、协议、状态和必要交互 UI|
|设计器可选绘图引擎|独立 DEX JAR，应用私有 ART ClassLoader|小型 ABI、下载/校验/加载适配|
|后续资源索引、其他语言/渲染引擎、大型数据|优先复用现有组件或独立插件；逐项审计实际依赖|必要查询接口与 UI|
|Sora 编辑器、文件/项目基本交互、已有设计器 UI|当前仍在宿主|后续按依赖和实际体积决定拆分，不称为已全面插件化|

普通 APK 构建不触发可选插件构建或下载。主包只放协议、pin、许可等必要元数据，不嵌入可选 JAR/DEX/APK。`tools/ide/verify-host-apk.py` 检查实现类、可选载荷扩展名及改名后的 ZIP/DEX 文件头。

## 首个 Android 绘图插件

`third-party/androidide-designer-drawables` 编译固定 AndroidIDE VectorMaster 的11个Java文件及原IDrawableParser/ShapeDrawableParser/StateListParser/LayerListParser/InsetDrawableParser/ClipDrawableParser/ScaleDrawableParser七个Kotlin文件，不是 `termux-ui` 的 runtime 依赖。`DrawablePlugin` API 由宿主提供，consumer ProGuard 规则保留其二进制名称和方法。

`IdeDrawablePlugins` 复用 `IdeToolingRuntime.prepare` 的组件任务、下载/取消、私有安装、大小/SHA256/Manifest 协议检查。此版本插件限 2 MiB，只接受单 DEX 与许可/NOTICE/Manifest；复制到私有代码缓存时先打开文件并设只读，再写入、同步、复核。父委托共享 API，入口实现必须来自新加载器，不接受项目提供的代码或配置。

这是 SDK/D8 任务，使用本地 SDK；独立 JVM 组件按 `remote-only-build.md` 在 6013 执行。构建：

```sh
python3 tools/ide/build-drawable-plugin.py --java-home "$JAVA_HOME"
```

产物与构建报告在 `build/ide-plugins/designer-drawables-v18/`。专项测试通过 `-PideDrawablePluginTestAssets=<产物目录>/device-assets` 显式加入**测试包**，不进入主包。常规 APK 不依赖此属性。

宿主已接入默认 `res/drawable` XML 快照、`ImageView.src`/背景、shape矩形/椭圆/圆角/描边/尺寸/线性渐变、当前控件主题标量引用、`@null` 和 ImageView 缩放属性。用户点击“启用设计器预览”后才准备组件；有缓存时复用，普通文字布局不触发下载。关闭/重建会取消当前准备任务，已加载的无 Context 插件随设计器草稿保留。

生产pin当前指向公开v10载荷。支持vector/shape既有子集及selector/layer-list/inset/clip/scale引用和内联组合。宿主按每控件主题传递只读可达XML图，ABI通过默认Map方法扩展，旧vector/context-aware方法与协议1保持。每次创建独立Drawable；内联孩子仅在渲染副本分配私有名称，原项目XML不展开。

v5插件49,749字节，源码ZIP/配置已公开并验证匿名摘要、设备无私有候选的真实生产下载。18份上游源码真实编译，7份Kotlin类无Kotlin runtime调用/打包；SDK构建工具按SHA固定。圆角/size取像素尺寸，padding/inset取像素偏移，dash保留float；shape padding及自定义三色停靠点限Android10+。

非正方形嵌套填充vector采用双轴viewport缩放，设备原生对照的缓存/直接光栅化RGB最大取整差1级，alpha精确。非等比/组变换描边、更多层/状态/inset属性、更多clip/scale属性与非标准层ID、bitmap/状态色/限定符/依赖/框架资源，以及升级/卸载UI与完整设计器仍未完成。v1–v4交付原件保留，不能据此标记整个设计器移植完成。

ProgressBar/SeekBar使用宿主SDK控件与薄属性桥接；可选clip/scale/层叠引擎仍在插件。支持11个公开系统命名样式及本地继承，图形/属性预览不加载项目代码。min非零要求API26+，ProgressBar公开尺寸setter要求API29+；完整框架/依赖主题和其他API兼容仍待完成。下一步接入固定上游完整adapter通路，避免继续扩张宿主逐控件属性实现；依赖审计见openspec/changes/port-complete-androidide/evidence/inflater-adapter-dependency-audit.json。


## 原控件 adapter 通路（v6）

外部载荷另外编译原 IViewAdapter handler 注册/分发、AttributeHandlerScope、View/ViewGroup/LinearLayout/FrameLayout/RelativeLayout/ScrollView/HorizontalScrollView/GridLayout 八个 adapter 与原枚举解析。共享 `WidgetPlugin` ABI 只传 SDK View、字面值和尺寸/重力回调；不加载项目类，不保留 Activity/View。已有资源/主题展开、ID/相对锚点和布局参数继续复用宿主模型；KSP/UiWidget资源元数据/原项目 ViewImpl 包装未接入，用明确固定 SDK 注册表替代。

GridLayout 自动行列、通用变换/尺寸/方向/裁剪、容器测量/基线/viewport 等由原 handler 设置 SDK 控件，宿主只做委派/属性建议。无插件时显示启用入口并保持 XML；普通布局不准备组件。显式 Grid 子项行列/span/权重、完整资源表/原 inflater 主循环及其余控件仍待完成。

v6载荷660,525字节（含固定 stdlib1.9.24，不进入主APK），源码ZIP672,964字节、配置251字节，已公开新增且匿名逐字节核验；源码ZIP包含 stdlib 对应源码和许可。宿主仅增556字节。3项新宿主/2条18.725秒新设备流程、真实保存XML完整APK构建、离线源码复现通过；未重复旧下载UI回归。完整证据见 `openspec/changes/port-complete-androidide/evidence/layout-widgets-verification.json`。


## 文本/选择/评分控件（v7）

再编译原TextView/Button/CompoundButton/CheckBox/RadioButton/Switch/ToggleButton/RadioGroup/ProgressBar/AbsSeekBar/SeekBar/RatingBar，合计41份上游源/20个adapter。插件增加文本行数/行高/省略、Switch标签/尺寸及RadioGroup/ToggleButton/RatingBar构造和属性；既有基础文本/进度桥接继续复用。lineHeight改用SDK像素尺寸/API28+ setter，disabledAlpha私有字段反射明确删除。Resource ID/状态色/绘图tint等未暴露。

v7载荷674,439字节、源码ZIP690,906字节、配置251字节已公开，匿名字节/摘要和源码离线复现通过；主APK比v6只增24字节。3项新宿主、7控件原生属性/几何/逐像素与13类坏值、真实UI编辑历史/重建/保存、实际输出完整APK通过。RadioGroup加入子项前生成预览ID，原生修复后仅重跑受影响用例。见 `openspec/changes/port-complete-androidide/evidence/layout-text-widgets-verification.json`。


## 同一资源根的限定符（v8）

共享 `ResourcePlugin` ABI 传 SDK Configuration 和目录限定符；原 AAPT 负责解析、match、自然配置顺序及 isBetterThan。宿主仅负责有界目录/文件准入和不可变快照，按配置选择 values/style、include 和 drawable；跨配置 style 整体替换；跨资源根处理必须保留 source-set 分组与优先级。6022 原 AGP 运行已确认源集间 style 同样整体覆盖，库链接阶段的 bag 合并另行处理。当前画布固定浅色360×640dp手机，采用当前首选locale/density；手动配置选择随后接入。

132个依赖类来自6022构建的固定 XML v4/tooling JAR，SDK D8转换，未在本地编译独立JVM依赖。XML v4修复原ResTableConfig脚本比较转写错误，原始文件保留、生成编译副本；普通XML JVM服务仍pin v3。来源/每类摘要与对应源码许可随插件源码ZIP交付。

插件799,650字节、源码ZIP2,816,224字节、配置251字节；连同XML v4输入三资产已公开，旧83资产保持，release共89。两层源码ZIP离线复现、4项新宿主/2项相关style/5项远程检查、8配置原生对照及真实UI流程通过，实际20份输出XML完整APK6秒构建。主APK增加612字节。见 `openspec/changes/port-complete-androidide/evidence/resource-qualifier-verification.json`。


## 输入与图像控件（v9）

另编译七份原输入/图像adapter，共48份上游源/27个adapter。AutoComplete/MultiAutoComplete/CheckedTextView/ImageButton进入palette，原EditText/ImageView/Space使用对应原adapter；提示/正数阈值/下拉尺寸、图像基线/裁剪/最大尺寸、字面颜色tint/mode和@null清除接入。CheckedTextView图标使用已有宿主绘图快照，输入预览禁焦点/独立View状态，不运行项目候选Adapter或Tokenizer。

阈值仅1..1000：SDK XML构造器与公开setter对0语义不同，0明确提示且不改XML；资源ID/dropDownAnchor和状态色XML仍不暴露。插件802,407字节，主APK体积不变；三资产已公开，匿名逐字节与源码离线复现通过。3项新宿主、2条22.447秒新设备流程（7类控件属性/几何、6类×2状态严格像素、13类坏值及真实UI历史/重建/保存）、实际输出完整APK7秒构建通过。见 `openspec/changes/port-complete-androidide/evidence/layout-input-image-verification.json`。


## 切换容器（v10）

原ViewAnimator/ViewSwitcher/TextSwitcher/ImageSwitcher/ViewFlipper编入插件，共53份上游源/32个adapter；SDK原生切换和autoStart/flipInterval复用原handler。宿主准入限制switcher两直接子项及文字/图像类型，已有非法XML保留并提示；include在展开后按实际SDK类型检查。预览flipInterval限制100..60000ms，资源动画及项目ViewFactory未接入；SDK自身attach/detach回收翻页调度。

载荷803,127字节、源码ZIP2,832,738字节、配置253字节已公开；源码离线复现、匿名逐字节及92旧资产保持通过。4项新宿主/2条21.956秒新设备流程验证五容器×两显示项严格像素/子树几何、坏树/属性、真实翻页与detach停止、历史/重建/保存，实际输出完整APK6秒构建。主APK体积不变。见 `openspec/changes/port-complete-androidide/evidence/layout-switchers-verification.json`。


## 同模块源集资源合并（JVM v1）

`ide/resources/component.properties` 固定独立资源合并JAR，按需在Termux JVM运行，使用原AGP sdk-common31.6.1 ResourceMerger/ResourceSet。宿主保留小型源集选择/快照适配与UI，ART内原AAPT负责配置选择；两个插件分别计量，不把普通JVM JAR装入ART。正常APK构建不下载/编译该组件，设备测试只经 `-PideResourceMergerTestAssets=...` 放入测试包。显式SDK验证下载可用 `python3 tools/ide/fetch-components.py --resources`，不启动组件构建。

源集顺序直接沿用已同步真实AGP模型，同一source set多个res根同等优先级并拒绝重复；后续source set覆盖前者，普通style整体覆盖，declare-styleable使用原合并。输入仅项目内、无符号链接的values/layout/drawable XML，只传有界文本快照；16源集/64根/128文件/每份64KiB/合计1MiB，沿用节点/深度限制，输出values按文件/节点预算分块。生成/依赖/框架/二进制资源、外部根与合并Manifest未接入。只在存在多个实际选定资源根或显式打开非所选根时准备新组件，未同步项目继续当前目录预览；过期模型明确提示重同步。

资源准备复用现有下载、私有原子安装、协议/SHA/大小校验、原生JVM进程组、RPC取消与回执；tmp归属任务目录，重建取消后清理。准备完成只替换资源快照，保留设计器草稿/选区/历史，未保存引用和项目类不参与；资源或模型变化拒绝结果。

载荷7,517,284字节、完整源码ZIP3,934,359字节、pin249字节公开并匿名验证；11组运行库及对应源码/许可锁定，6022新目录离线复现JAR相同。10新组件/6新宿主+4受影响配置检查、真实同步+264.717秒设备流程（3根、2配置×4原生控件严格像素/历史重建保存）、实际12份输出完整APK8秒构建通过。主APK增加2,919字节。见 `openspec/changes/port-complete-androidide/evidence/resource-source-sets-verification.json`。

## 系统资源预览 v11

`LayoutArchivePlugin` 是可选SDK ABI，入口仍由同一尺寸/SHA/协议下载器和只读DEX缓存加载。设计器“系统预览”以有界私有XML快照调用设备Termux AAPT2，生成不安装的无DEX资源APK，由公开PackageManager Resources API和独立主题交给系统LayoutInflater；当前设计稿独立编译为根，不改变设计器/编辑器/磁盘历史。SDK34编译，API35设备验证，拒绝自定义View/反射属性/循环include，取消和重建回收原生进程及快照。实现不在宿主运行依赖或主assets中。

v11载荷809,241字节，源码2,839,555字节；三资产公开且匿名逐字节验证（release101资产），源码ZIP离线重建JAR/ZIP一致。主APK48,891,769字节，比前版增加1,468字节。设备引擎3配置×2状态整图像素和当前草稿/重建清理流程通过，证据`system-layout-verification.json`。多源集color XML、依赖/生成/二进制/字体资源和更多Android API尚未完成，不把只读系统预览等同完整原可编辑inflater移植。

## 原AGP资源合并 v2 颜色XML

继续使用原ResourceMerger/ResourceSet合并color XML，capability `colorXml=source-set-v1`，源集相同优先级/跨源集覆盖与限定符规则不改。v11系统预览可直接消费完整选中XML表；宿主旧可编辑预览仍报告状态色未解析。v2 JAR、对应源码及pin已新增公开并匿名核验，101旧资产未变；13项远程、8项受影响宿主和1条224.397秒真实三根设备流程通过，横竖×启用/禁用像素及实际界面color引用通过。设备15份输出完整APK6秒构建。源码ZIP留远程/公开release，本地主包没有增加字节。见`resource-color-verification.json`。

## 系统预览图片 v3 / v12

原AGP只选择并保留PNG/JPEG/WebP/九宫格和mipmap字节，JSON图片为单base64对象；`binaryImages=source-set-v1`。ART `compileSnapshot`用公开SDK头信息限制静态图片（每图片1MiB/边2048/像素总8Mi），再交设备AAPT2/Resources/DrawableInflater，不增加解码器或合并算法。图片引用可在属性选择器选择；原编辑画布仍提示未解析，系统预览显示原生图片。API28+支持静态WebP，本轮验证API35；生成/依赖/字体和完整原可编辑inflater仍待完成。

JVM v3、ART v12及对应源码/pin六资产已公开并匿名校验，104旧资产保持；JVM源码ZIP留6022/公开release，SDK源码JAR/ZIP离线字节复现通过。18项远程/11项宿主、独立SDK预检与真实三根设备流程，密度/九宫格/自适应图标/状态像素、边界及实际图片选择/历史保存通过；26份实际输出完整APK6秒构建。主APK体积不变，证据`binary-verification.json`。

## Tree-sitter v1

按需DEX/JNI插件2694196字节，官方4.3.1四ABI固定AAR输入及对应源码/许可随交付ZIP保留。26份原源码/提取方法实际提供Java/XML/JSON/Kotlin/日志查询、局部作用域、跨度和原查询的语法块；宿主保留原补全Language，通过后台不可变快照接收纯Sora结果。私有缓存只提取当前进程六库，DEX/JNI只读；主APK仅增1988字节。默认关闭的编辑器设置按需启用，失败/取消回退基础配色。三资产已公开；新目录离线JAR/源码ZIP复现、2项定向宿主及引擎/真实UI/无候选公开下载三流程通过。完整语言捕获配色、缩进/newline、注入/增量树等仍待，不称整个语言模块已移植完成。见third-party/androidide-treesitter/README.md及evidence/treesitter-verification.json。

## Tree-sitter 语言配色 v2

独立ThemedSyntaxPlugin扩展基础ABI，原LanguageParser/StyleDef/颜色函数及HEX跨度工厂进入可选DEX，共32份原源/提取面。宿主只读取最多16份/256KiB配色快照并应用独立整数颜色ID；前景/背景、字体样式、补全标记、HEX常量resolver与local规则、同路径重载/坏方案回退恢复、草稿选区重建及一次撤销均经真实设备验证。JAR2704637字节、源码ZIP4648088字节及pin已公开；JAR/ZIP离线字节复现，113旧资产不变，主APK体积不变。SCM保持上游字节，元数据/重叠捕获和D8工厂兼容在编译副本适配；完整范围见README和treesitter-palette-verification.json。


## Java API信息 v15

可选Java组件增加独立ide-api-versions模块，编译七份固定AndroidIDE API解析/注册表/模型；Kotlin1.9.24/annotations13的运行字节、对应源码与许可固定。实际符号须来自已选android.jar，再查相邻data/api-versions.xml；方法描述符复用原javac生成器，不给项目/其他JAR或合并静态重载猜测版本。坏/缺数据不抑制候选。宿主原布局候选分别应用label/detail/type/API颜色，API引擎和数据库不进APK。JAR9766679字节、源码ZIP3329659字节/pin三资产已公开；11项远程/4项宿主及41.222s真实API表设备专项、离线复现通过，主APK仅增1816字节。每请求重解析表，尚无跨进程持久API索引。见completion-api-verification.json。


## Java括号换行 v3

NewlineSyntaxPlugin单独扩展ThemedSyntaxPlugin，插件返回原三份Java换行处理器，宿主不替换IdeCompletionLanguage。规则只读当前文本/跨度，不做IO或同步原生解析，复用原Sora IME/硬件Enter路径；生成副本替换完整语言对象依赖并修复LF/CRLF/CR光标长度。原JavaLanguage只注册Java，其他语言保持原空列表；完整TreeSitterIndentProvider/查询缩进/增量树未宣称完成。12.126s引擎/28.084s真实UI及源码JAR/ZIP字节复现通过，三资产公开、119旧资产保持、APK体积不变。见newline-verification.json。


## 系统预览本地字体 JVM v4 / ART v13

复用原AGP FONT文件项及Android SDK Typeface.Builder/AAPT2/Resources/FontResourcesParser，不添加字体解码器或选择模型。宿主只传有界字体字节/XML并列出fontFamily资源；字体族限直接本地二进制32项，provider、TTC/WOFF及字体族链不支持。TextView在restricted Context跳过getFont，只有已校验的本地字体资源档案启用字体查找；provider/主动属性拒绝、BootClassLoader/SDK控件白名单仍生效，无码资源APK不安装。6项远程/2项宿主、3.047s引擎及27.456s实际设计器流程、JVM JAR与SDK JAR/ZIP离线复现通过；六资产公开，122旧资产不变，宿主APK体积不变。字体资源仍仅在系统只读预览渲染，原可编辑画布继续提示未解析。证据fonts-verification.json。


## Java查询缩进 v4

独立IndentSyntaxPlugin扩展ABI，原TreeSitterIndentProvider及两份工具进入SDK插件，共38份原源码/提取面。Sora换行前构造虚拟行并调用原provider，返回相对空格数；原树/查询/缓冲立即关闭。限32Ki UTF16/2048行/20ms原生解析/50ms协作预算，回退0保留基础缩进；实际暖请求最大56ms，不作硬实时保证。3.997s引擎及23.975s真实Enter/设置/重建单步撤销通过，首UI Enter25ms，零同步。JAR2714830字节/源码ZIP4665169字节/pin公开，新目录JAR/ZIP离线一致、128旧资产保持、主APK体积不变。原XML/JSON旧捕获缺口明确保留；其他语言/更大文件/增量树待迁移。见indent-verification.json。


## Java精确诊断导入 v16

language/add-import及metadata diagnosticImports=exact-types-v1复用现有原生编译器/JavaImports库存与编辑，先校验实际诊断和IdentifierTree范围再按完整simple name过滤，支持单码点，自动补全阈值不变。宿主仅传不可变诊断副本并接回已有候选选择/单步撤销路径。7项远程/5项宿主/44.312s真实设备流程及远程源码离线复现通过；三资产公开且131旧资产不变，独立JVM源码ZIP不落本地，主APK体积不变。见exact-import-verification.json。


## 生成资源组 tooling v4

保留原源码锁，通过两处生成副本适配，让原AndroidProjectImpl把实际main artifact generatedResourceFolders作为单个资源专用DefaultSourceProvider输出，ideGeneratedResources=true，按原AGP8.6.1顺序放于build type后/专用variant前。宿主快照和既有原ResourceMerger/SDK预览直接复用，不增加并行解析/合并器；不运行隐式生成任务。旧模型缺组标记时要求重新同步。7项远程/3项宿主、实际resValue完整APK构建和2组严格像素、最终宿主22.358s复用原件重验通过；三资产公开、134旧资产保持，JVM源码ZIP不落本地，主包体积不变。见generated-resource-verification.json。


## 签名源码信息 Java v17

原MarkdownHelper实际编译为独立JVM载荷内的有界适配类，原DocTrees摘要与代码/HTML转换保留；移除未用模型包装并修复游标停滞、关闭XML外部输入。复用定义导航的二进制归属、擦除签名和ZIP读取；每附件编译一次立即关闭，只缓存有界字符串。旧label/parameters ABI不变，documentation/parameterNames可选；宿主只排版/高亮及容量回退，原引擎不进APK。21项远程/7项宿主/27.527s设备和源码字节复现通过，三资产公开、137旧资产不变，主包体积不变。正式release须清理语言模块输出后打包，避免匿名构造器调试参数名受增量编译影响；证据signature-documentation-verification.json。


## LogSender公开下载入口验收

全新隔离私有目录、不预置候选，调用真实IdeLogInjection.prepare，从公开release下载18,304字节AAR。设备3.323秒通过SHA/协议、VERIFIED任务和debuggable注入脚本检查，原有组件缓存未改。证据logsender-public-metrics.json；debug/release原AGP注入和跨UID日志沿用已有验证，不重复构建。


## AGP依赖资源输入（JVM v5）

SDK同步job的私有init脚本直接调用项目AGP8.6.1 DependencyResourcesComputer.compute(false,null,renderscriptGeneratedResDir)，导出真实选定main变体的原ResourceSet顺序/同优先级根/dependency标记，不隐式构建。模块/变体须与tooling一致；不读取HashMap顺序或自写DFS。宿主只快照项目根和明确导出的Gradle caches依赖根，拒绝符号链接并保留现有数量/字节限额；library packaged_res缺失提示先构建。资源JVM把严格boolean原样交给原ResourceSet.setFromDependency，metadata.dependencyResources=agp-ordered-inputs-v1。无依赖模块在hook不兼容时保持旧预览；有依赖时拒绝静默缺资源。

JAR7,518,514B/源码3,939,820B，远程离线JAR/ZIP一致，三资产公开且140旧资产保持。真实四模块设备同步294.080s/构建235.216s，原顺序shared→second→first、外部AAR布局include/颜色及3组实际APK严格像素通过。主APK仅增675B；source ZIP不落本地。复杂namespace/style-bag/框架父主题及更多AGP未宣称覆盖，合并Manifest为下一独立任务。见dependency-resource-verification.json。


## 所选构建产物的合并Manifest主题

同一同步私有hook使用AGP8.6.1公开SingleArtifact.MERGED_MANIFEST，选择与tooling一致的main变体，不猜build目录或执行新任务。宿主复用现有有界XML解析/application与Activity主题选择，将AGP输出连接到已有资源合并和SDK主题预览。旧缓存无字段时保留同源行为，重同步后启用；缺少已导出输出时提示先构建。输出只读/项目内/无链接/64KiB；不执行项目类。

5项新宿主及8项原Manifest、首次设备freeDebug同步331.162s/构建246.232s、variant覆盖main/依赖Activity主题占位符及2组原生严格像素通过，选择跨Activity重建。无新组件资产，主包体积不增。修改Manifest/占位符后须重新构建；实时失效、未保存Manifest、布局归属及复杂namespace/框架父主题继续待。见merged-manifest-verification.json。


## 可编辑图片与原生根主题绘图 v14

LayoutArchivePlugin.Images复用原SystemLayoutArchive资源打开器，不构造项目View或新增解码器。宿主显式加载资源后，私有快照经设备AAPT2编译，SDK Resources负责密度/九宫格与Drawable XML；可编辑画布接收fresh mutate实例。原XML adapter保留为回退，局部主题XML沿用旧子集；二进制局部主题明确转系统预览。初次载入后重建自动再准备；主题/配置不匹配的档案被关闭，IO/UI交接用归属槽回收被移除的回调结果。facade.close释放Context引用，避免主动关闭框架可能共享的AssetManager；关闭后图片对象按正常SDK寿命回收，主机删除自有临时文件。

SDK组件812,996B/源码2,844,141B，新目录离线JAR/ZIP一致，固定132份远程JVM资源类仅重用未本地重编。27项受影响宿主；18组两密度严格像素和真实UI17.213秒（7图/自动重建/快速重建清理/属性/单次撤销）通过，零新增Gradle同步/构建。vector非等比组/描边/clip及ring/radial额外SDK专项8.637秒通过。三资产公开且143旧资产不变，主APK增1056B。字体、状态色、直接框架图片与完整原inflater/元数据继续待。见editable-images-verification.json。


## TextView 原 handler v15

原六边 compound Drawable、autoLink/linksClickable/marqueeRepeatLimit 已接入按需 ART。WidgetPlugin.Values 仅传 fresh Drawable，applyDrawables 整组执行原 physical handlers 后执行 relative pair；SDK 源码确认 RTL 下任一非空 relative 值整体覆盖左右，缺边保持空。宿主只传属性快照并在 detached 构造前解析继承方向，图片/框架引用复用 v14 SDK 档案。重建自动加载复用保留需求，修复 Dialog.onShow 异步刷新时序；加载失败保留状态栏信息。

3 项受影响宿主、两密度×两方向 28 组严格原生像素（16.925s）及真实编辑器 83.665s 流程通过；框架图标首次/重建、@null、独立实例、链接 spans/禁焦点、跑马灯无限、属性应用单次撤销/重做、不写盘与清理验证，零项目同步/构建。JAR 813,883B、源码 ZIP 2,846,129B，JAR/ZIP 干净复现；三个新增公开资产匿名核验，146 旧资产保持。主 APK 48,897,304B，体积不增，可选实现隔离。见 text-drawables-verification.json；其余原 AdapterView 控件继续推进。


## 原集合控件 v16

编译六份原AdapterView/AbsSpinner/Spinner/AbsListView/ListView/GridView源，共59份固定上游源/38个adapter。保留原默认三项生成器与simple_list_item_1，entries通过既有AAPT2/Resources.getStringArray档案读取，不加数组解析器；最多64项、每项256/总8192 UTF16单位。可选引擎自己的SDK行Inflater仅构造TextView/CheckedTextView，不继承宿主AppCompat工厂。集合节点保持叶节点，SDK行不是XML身份；保留默认逻辑padding，原gravity接线，dividerHeight晚于divider。局部主题数组/动态项目Adapter/spinnerMode仍不支持。

2项新宿主、6组SDK严格像素与本地化数组/空数组/65项拒绝（5.097s）、真实数组专用画布重建/添加撤销/entries应用单次编辑历史（14.928s）通过，零项目同步/构建。Spinner参照显式使用原行布局，未冒称平台XML默认行样式；两profile为en160LTR/zh320RTL。SDK JAR820,554B、源码2,856,381B全新目录字节复现，三资产公开匿名核验、149旧资产保持。主APK48,897,320B，增加16B，独立引擎隔离。见collections-verification.json。


## 原SDK时钟 v17

增加原Chronometer/TextClock/DigitalClock adapter，共62份上游源/41份adapter。保留SDK自动文字，接原countDown/format、12/24小时pattern/timeZone；Chronometer编译副本设置format后重用未变base，修复停止时SDK setter不刷新文字，不启动计时器。格式限文字/一个%s/%%，时区限SDK ID或有界GMT偏移，沿用256单位限制。SDK拥有clock attach/detach/observer/ticker，宿主不加定时线程或全局时间修改。

2项新宿主、6组严格SDK像素/格式和时区边界（0.210s）及真实挂载/重建/时区选择/单次撤销（16.817s）通过，无新资源档案/项目同步/构建。原生TextClock参照调用公开refreshTime；Chronometer基准对齐，DigitalClock像素仅未挂载初态，真实UI验证挂载后的SDK文字，不夸大回调级别清理证明。JAR822,286B/源码2,861,109B干净复现；三资产公开匿名核验，152旧资产保持。主APK48,897,320B，体积不增，五工程/偏好保留。见clocks-verification.json。


## 原生生成叶控件 v18

新增原NumberPicker/CalendarView adapter及basicParseUtils的parseDate编译副本，共65份输入上游源/43份adapter；只选取原日期函数，原文件字节保持。通过新增styles/create重载传命名SDK构造样式，7日历/2数字滚轮；原样式展开器接插件元数据并保留本地父链，SDK ID/实现不进宿主。旧版日历字段只在明确旧版样式执行原handler，Material静默no-op改为提示。SDK内部Inflater仅接受bootstrap View，隔离Activity/AppCompat工厂；只读子类拦截原生交互，模型保持叶子，系统入口复用相同子类。

4项新宿主和原样式检查通过；6组挂载真实窗口的严格SDK像素及颜色/周数/日期、事件/数值不变、SDK私有编辑器bootstrap来源、系统只读入口通过（1.272s）。NumberPicker oracle的数据仅通过SDK设置，不冒称原XML min/max；真实屏幕变换坐标注入、样式/首日选择、重建、添加/撤销、单次编辑历史通过（26.779s）。引擎与UI为同一主APK/JAR的分别成功运行，失败测试环境/坐标日志保留；1次资源档案编译，零项目同步/构建。

JAR825,963B/源码2,870,208B干净复现，三资产公开匿名核验且155旧资产不变，release158。主APK48,897,320B/17DEX/15,697类，体积不增，原五工程/偏好保留。见native-leaves-verification.json。


### 图形/媒体叶控件：ART v19已交付

原SurfaceView/TextureView/VideoView/QuickContactBadge四adapter及原DesignerTextureView真实编入按需插件，共70份上游源/47份adapter。Texture原postCreateAttrHandlers保留；原工厂hook由固定注册表调用原DesignerTextureView，子类派发映射回TextureView。原ic_android.xml单独SHA锁定，经既有VectorMaster渲染，不把资源计成源代码。两入口移除SDK联系人启动监听，不查询/打开真实联系人。Surface/Texture/Video只预览SDK表面；固定上游没有媒体URI或项目producer handler，界面明确提示，不声称播放或项目帧。Texture背景/前景XML保留、编辑入口提示不支持；两入口由原类忽略不支持的SDK setter。新增默认尺寸、叶节点/选择/拖放、属性与一次编辑历史，首次插件图片按源标签发现资源需求，同时修复ImageButton同类情况。

4项新宿主检查通过。实际硬件窗口两入口的4次Surface创建/销毁、2次SurfaceTexture创建/释放及QuickContact无监听、原图标类和Texture通用属性通过；真实缩放画布Texture物理点击/重建、添加撤销、alpha修改重建和单步编辑器历史通过。最终同轮2个设备方法成功，初次资源需求遗漏日志保留；无旧语言/游戏全量回归，零项目同步/构建。JAR827,942字节/源码ZIP2,878,778字节干净字节复现并公开匿名核验，158旧资产保持、release161资产。主APK48,897,320字节/17DEX/15,697类，体积不增；现有工程/偏好保留。其余4个原adapter和完整inflater/元数据继续InProgress。见openspec/changes/port-complete-androidide/evidence/graphics-widgets-verification.json。


### 模拟时钟/手势容器：ART v20已交付

原AnalogClockAdapter和GestureOverlayViewAdapter编入按需SDK插件，共72份上游源/49份adapter。AnalogClock原API31边界保留，四组tint/BlendMode和timeZone由原handler调用SDK；旧系统仅通用View handler，具体字段提示。手势原公开setter覆盖颜色、阈值、scalar strokeWidth、orientation、flags和fadeOffset；原fadeDuration写私有mFadeDuration无公开setter，编译副本明确排除，XML保留并提示；系统档案构造仍可由SDK自行解析该原生属性。手势是实际FrameLayout容器、子节点保留XML身份。小型只读SDK子类在事件期间经公开isEnabled门控走SDK FrameLayout/子控件分发，避免SDK先于宿主OnTouchListener录入手势；finally恢复门控，无私有反射或自写识别/绘图/坐标分发算法。

3项新宿主检查、两密度LTR/RTL共4组严格SDK像素及原字段/6种BlendMode、手势父子选择/拖放且零录入/监听事件、系统预览无手势录入、坏值拒绝和fadeDuration提示通过。时钟oracle手针透明以消除时间竞态，不声称移动手针时间像素已对照；真实设计器父容器物理点击、添加撤销、fadeOffset属性重建/单步编辑历史通过。2个设备专项成功，零项目同步/构建。JAR831,660字节/源码ZIP2,883,414字节新目录字节复现并公开匿名核验，161旧资产不变、release164资产。主APK48,897,320字节/17DEX/15,697类，体积不增；既有项目/偏好保留。更多旧API/OEM兼容、AbsoluteLayout/WebView及完整inflater/元数据仍待，见evidence/gesture-clock-verification.json。


### 绝对布局：ART v21已交付

原AbsoluteLayoutAdapter实际编入按需SDK插件，共73份上游源/50份adapter。固定注册表和系统档案白名单接真实SDK AbsoluteLayout；宿主只把layout_x/layout_y按当前密度写入公开SDK LayoutParams，位置、父padding、测量和绘图交给原生控件。模型支持容器/子节点，坐标属性提示限该父类型；margin/weight/layout_gravity保留XML并提示不支持。空palette容器默认160dp高度。原TOP_LEFT只代表拖放追加索引，本轮不声称拖放自动写x/y。

2项新宿主、160LTR/320RTL两整布局严格SDK像素/4子控件bounds及原生LayoutParams、选择/拖放/坐标撤销、系统资源入口通过；真实画布子控件物理点击/添加撤销、layout_x修改重建与单步编辑器历史通过。2设备专项成功，零项目同步/构建。JAR831,788字节/源码ZIP2,884,861字节干净字节复现并公开匿名核验，164旧资产不变、release167资产。主APK48,897,320字节/17DEX/15,697类，体积不增，现有工程与偏好保留。WebView及完整原inflater/资源接口/设计器元数据继续InProgress。见evidence/absolute-layout-verification.json。


### WebView及预览资源回收：ART v22已交付

原WebViewAdapter真实编入按需SDK插件，共74份上游源/51份adapter。固定上游仅继承AbsoluteLayout，无网页URL/HTML/JavaScript加载handler；本轮接真实SDK空白WebView和原生覆盖子控件，不伪称项目网页预览。实例关闭脚本、文件/content与页面/图片网络加载、存储/地理位置/多窗等；不清共享缓存、cookie、历史或用户资料。SDK事件用于XML容器/子控件选择拖放。小ABI新增默认release(tree)，宿主先分离预览根，插件递归快照子树、移除WebView父关系并调用SDK destroy；刷新、重建、应用/取消、系统预览关闭与部分失败均回收，重复回收可用。计数仅是成功SDK销毁前的本插件视口数，不声称provider全局线程/进程退出。

资源档案绕过已观察到provider注册失败的getPackageArchiveInfo路径，使用已知私有生成包元数据；API31+公开配置Resources、旧版fallback，保留BootClassLoader和字体限制。SDK二进制XML读取器通过根布局TypedValue.assetCookie选定本APK，核验包/无代码/SDK/组件；ZIP拒绝任意DEX并要求Manifest/resource table，根资源ID匹配包名。避免WebView共享库同名Manifest干扰，不新造通用APK解析器。

4项宿主、2条设备专项通过：先开关两密度图片/数组/主题档案，再从资源Context首次创建真实硬件窗口WebView；原生覆盖子节点/通用属性/父子选择拖放、SDK destroy幂等、两入口部分失败回收、4类坏Manifest/DEX拒绝，结束计数0（引擎32.833s）。真实画布物理选择、旋转、添加撤销、系统关闭保留编辑视口、alpha重建、应用/不改动取消及单步编辑历史通过（UI17.400s），磁盘不写、五工程/偏好保留。2次快照资源编译与3次坏Manifest重链接，零项目Gradle同步/构建。初次测试目录与系统未返回记录保留；最终两方法同轮通过，不重跑旧游戏/语言。

JAR835,198字节/源码ZIP2,888,776字节新目录字节复现并公开匿名核验，167旧资产不变、release170资产。主APK48,897,320字节/17DEX/15,697类，体积不增。51份原adapter均进入编译清单不等于全部原属性/applyBasic/元数据或完整inflater已迁移。更多旧API/OEM/provider，以及原主循环/视图包装/资源项目接口/元数据仍InProgress。见evidence/webview-verification.json。


### 原视图/namespace/属性模型：ART v23已交付

21份原SDK模型/工厂/辅助源进入插件，共95份上游源/51份adapter/26份模型runtime。恢复IView/IViewGroup、IAttribute/INamespace、ViewImpl/ViewGroupImpl及不可变/转发/Include包装、LayoutFile、默认工厂、原newAttribute两个重载和LayoutStrategy。IViewAdapter恢复原namespace准入/supportedAttributes/apply/doApply，原required-attribute、子节点准入/布局策略及Texture创建hook编回。当前生产按字段调用改经原DefaultComponentFactory/ViewImpl.addAttribute/applyAttribute到原IViewAdapter.apply，再进原handler；结果回传保持现有Boolean ABI。全局Lookup换成每模型显式factory/adapter；日志依赖和不跨宿主ABI的Parcelable去除，namespace常量等值内联。原高亮shape另行SHA锁定，经既有原Shape parser与SDK主题值绘制并恢复旧foreground。无全局View/Context缓存。

两条ART设备专项通过：别名前缀/错误URI保留、重复添加和update/remove/reset、原属性监听顺序、默认工厂/属性复制、不可变包装已有guard、原生父子关系/替换/层级事件、namespace继承/覆盖、原生bounds/最近子节点/方向策略、Scroll/Radio/Grid准入、原高亮恢复及Texturehook（0.826s，零新资源编译）；直接受影响的真实设计器原属性分发、物理选择/重建/添加撤销、系统关闭/应用取消回收和单步编辑历史通过（23.298s）。主机实现/API未变，仅pin更新，未为此重跑旧语言/游戏/全控件或增加重复宿主测试。五工程/偏好保留。

JAR853,428字节/源码ZIP2,920,894字节新目录字节复现并公开匿名核验，170旧资产保持、release173。主APK48,897,320字节/17DEX/15,697类，体积不增。当前host仍构建结构，每字段用私有preview LayoutFile/新原模型；持久模型树与真实模块/源身份、XmlProcessor/LayoutInflaterImpl、完整AbstractParser资源接口、applyBasic和palette元数据仍待。原immutable仅保证源码列出的变更guard，不把底层SDK View当安全隔离。见evidence/model-core-verification.json。


### 原 XML 处理器：ART v24 已交付

真实可编辑预览的主布局/include快照已接入原AndroidIDE/AAPT XmlProcessor→protobuf XmlNode，通过小SDK桥转为渲染DOM；编辑原文、序列化和历史不变，旧插件无该能力时沿用现有路径。JVM解析核心直接取既有远程XML/tooling固定JAR字节，经SDK D8打包，本地未编译独立JVM组件。新增固定反射消息bundle和19个SHA锁定JAXP资源，原factory禁用DTD/外部实体并串行使用；SDK预检限制完整文档、大小/事件/节点/深度/属性及取消。原aapt:attr产生多个资源时明确报错，完整内联资源桥仍待。依赖来源含51份已保存AAPT/resources输入与远程对应源码包URL/摘要。

两条ART专项通过：真实原解析器别名/外namespace、Unicode/实体文本、独立快照、非法XML/DTD/外实体/大小/深度/节点/取消，以及主/include实际预览；受影响真实设计器选择/重建/编辑/撤销/回收通过，零新同步/Gradle构建，用户五工程/偏好不变。JAR 1,399,784字节/源码ZIP 3,094,812字节新目录字节复现、公开匿名核验，173旧资产未覆盖、release共176项。宿主48,897,320字节/17DEX/15,698类，字节数不增，解析核心未入主包。完整LayoutInflaterImpl主循环、持久原模型树/真实module资源接口、applyBasic/palette仍待。见evidence/original-xml-verification.json。


### 原模型树生命周期：ART v25 已交付

可编辑预览中，每个已知XML控件在一棵渲染树生命周期内持有同一个原DefaultComponentFactory/ViewImpl/ViewGroupImpl及adapter，源快照属性/namespace复制入原模型；同一原属性在分发中更新，值回调每次调用后换成无宿主引用的sentinel。原ViewGroupImpl.addChild实际执行原生插入和模型父子记账，原LayoutFile绑定选中主文件/资源名，include明确保留快照资源身份。宿主keyed tag记录所属插件实例，先detach后按子树回收，即使关闭时未传plugin仍能释放旧owner；不使用全局View表，也不保留DOM。容器拒绝创建好的子控件时立即释放，避免WebView/模型遗留。未知占位/SDK内部子节点不伪造源模型：父模型与原生children不完整时保留宿主append顺序，防止后续已知子节点被原索引提前插入。

两条ART专项通过：真实预览原模型/native层级与父身份、主/include源身份、同模型/属性复用、外namespace保留、回调作用域结束、多棵树独立回收、未知占位顺序、拒绝WebView后live计数/模型归零；受影响真实设计器选择/重建/编辑/撤销/关闭回收通过，五工程/偏好保留。JAR 1,401,413字节/源码ZIP 3,098,363字节新目录字节复现并公开匿名核验，176旧资产未覆盖、release共179项。宿主48,897,380字节/17DEX/15,698类，可选模型实现未嵌入。此处持久为渲染树存续期，不是跨刷新/历史的可变源模型缓存；完整原LayoutInflaterImpl主循环、模块资源接口、applyBasic/palette与宿主拖放策略替换仍待。见evidence/preview-tree-verification.json。


### 原 LayoutInflaterImpl 递归主循环：ART v26 已交付

新增8份原SDK输入，合计103份：ILayoutInflater/LayoutInflaterImpl、InflateException、3份事件源、IDTable和WidgetTable。真实可编辑预览默认由原inflate/doInflate/onCreateView接管逐节点创建、namespace设定、递归、原模型挂接及后序OnInflateViewEvent，宿主已拆为单节点创建/属性准备/参数准入/完成回调；旧递归仅在插件缺失能力时兼容保留。原XmlProcessor处理选中后已展开的快照，WidgetParser/DefaultWidget/WidgetType取既有远程固定字节；未本地构建独立JVM组件。全局Lookup/startParse改为显式SnapshotModule，原IDTable改每实例并在close清空；默认ViewFactory引用换公开SDK构造/参数桥，原ViewFactory不计编译复用。原未知View hook开放给既有占位构造，原ViewGroupImpl native子节点offset保留标签/SDK内部孩子顺序。

不是完整原始项目/资源路径：include/merge/主题/样式先由宿主资源快照展开，原applyAttributes覆写为既有受限属性/参数回调，再由原ViewImpl/adapter分发；原完整AbstractParser、原始文件include/ID/模块资源语义和applyBasic/palette仍待，未伪造原AndroidModule。源路径只作元数据，不由插件打开。

3条ART专项通过：12次真实原onCreateView调用栈与子先父后事件、源/属性/树复用、未知占位顺序、调用前后回调失败/取消/重复快照拒绝及Web/模型回收；针对先挂接再递归的RadioGroup checked层级、RelativeLayout ID规则及实测位置、Grid容量拒绝Web回收、NumberPicker内部子节点不当XML膨胀通过；真实设计器选择/重建/编辑/单步撤销/关闭回收通过。五工程/偏好保留。首轮因验证脚本读取可变打包输出而在装载前404，已换摘要交付原件、仅修复自有候选缓存并定向重测，见cache-repair记录。

JAR 1,414,014字节/源码ZIP 3,122,715字节独立目录字节复现并公开匿名核验，179旧资产未覆盖、release共182项。宿主48,897,380字节/17DEX/15,703类，较v25字节数不增，引擎未嵌入。见evidence/original-inflater-verification.json。


### 原 include/merge 资源边界：ART v27 已交付

宿主在可见children旁保留解析后的include/merge结构；按需resourcesProtocol=1将其交给原onCreateIncludedView/onCreateMergedView，0仍送展平快照兼容旧引擎。SDK SnapshotModule复制精确引用/processor表，以内部别名连接每次include的独立原XmlProcessor结果，原代码负责资源跳转、调用方LayoutFile恢复、IncludeView父模型替换与merge直接挂接；源路径仅元数据，不打开文件。编译副本让LayoutFile跟随当前ResourceFile.Source，单节点merge也不包装/不套include参数。原include包装保留作者属性，已由宿主准备好的主题/参数不二次执行或重置。现有可见路径、历史与拖放列表不变，空merge边界也保留。

两条ART专项通过：15次创建处于原include调用栈、6次处于原merge调用栈；重复/嵌套include、主merge、空/单节点merge、完整/缺半include尺寸、原IncludeView及原属性、RadioGroup重挂接、旧协议展平、循环提示及include内失败回收通过。真实设计器显式启用插件，断言IncludeView/单merge模型类型，并与原生Android的9节点主题/文字/颜色及include尺寸/边距对照；属性选择、重建、编辑器单步undo/redo、保存与资源/Manifest不变通过，零Gradle同步。五工程/偏好保留。

JAR 1,415,173字节/源码ZIP 3,125,026字节独立目录字节复现并公开匿名核验，182旧资产未覆盖、release共185项。宿主48,897,380字节/17DEX/15,706类，较v26字节数不增。原始项目/完整AbstractParser、有效样式准备与实际ID分配仍在宿主/快照接口；原IncludeView.removeFromParent委托embedded而父表存wrapper的模型API待修，当前生产删除/历史/teardown不走此API。applyBasic/palette和资源实时失效/归属继续处理。见evidence/original-include-verification.json。


### 原ID解析/布局规则与checkedButton：ART v28 已交付

原IDTable记录生成的原生预览身份，原viewParseUtils.parseId与basicParseUtils.parseResourceReference进入实际ID/RelativeLayout目标解析；tryParseReference通过小Java桥调用原远程ResourceUtilsKt字节，未另造引用解析器或本地构建JVM组件。编译副本注入每渲染/声明/兄弟作用域表，解析失败尊重fallback；原ViewAdapter.id和relative参数处理器真正赋值View.id/原生规则。现有宿主重复/缺失/自身/循环校验选择安全规则，不把作者引用改成内部ID。原RadioGroupAdapter.checkedButton在子节点挂接后执行，支持@null；目标必须是唯一直接RadioButton，缺失/重复/非radio保留当前状态并提示。属性引用选择器复用当前资源展开，包含include内RadioButton。原IncludeView.removeFromParent修正为移除父表持有的wrapper，原生/模型层级一致，重复移除无副作用。ID表在最后一棵所属树释放时清空，值回调每次分发后归还。

两条ART专项通过：原生生成ID及原规则、include前向锚点/实测几何、checkedButton覆盖子默认/清空、重复/循环/self/missing保护、原IncludeView移除、两棵树ID隔离及最后释放、拒绝框架/外包/错误类型ID、源引用不变；真实界面选择include中的ID、撤销/重建/单步编辑器历史及保存原引用通过，包含资源不变、零同步/项目构建，用户五工程/偏好保留。JAR 1,417,689字节/源码ZIP 3,128,912字节独立目录字节复现并公开匿名核验，185旧资产未覆盖、release共188项。宿主48,897,380字节/17DEX/15,712类，较v27字节数不增。此处为生成的预览ID，不是链接后的project/framework R.id；原inflater导出符号表与本预览身份表仍分开，完整原AbstractParser/项目资源接口、applyBasic/palette及实时失效/归属继续处理。见evidence/original-ids-verification.json。


### 原UiWidget控件面板与默认属性：ART v29 已交付

恢复原IViewAdapter.getUiWidgets/createUiWidgets、43个具体适配器的44个原UiWidget（含横/纵LinearLayout）及5份原applyBasic。原模板真实创建SDK View/原模型/布局参数，提取原默认text/checked/统一8dp padding与属性，finally回收临时原生树/WebView；真实预览执行原applyBasic，缺失属性保留其默认，作者显式text/checked优先。元数据由固定源码生成，未带分组注解的ProgressBar/ToggleButton同样保留；String资源键替代原R句柄，固定43个原图标通过既有向量引擎显示，primaryIconColor映射上下文textColorPrimary；原简中没有控件标签翻译，按原英文回退。标签/图标/模板/引擎均在插件；宿主只持小ABI、字符串key的Spinner与交互，旧插件和AbsoluteLayout/include仍兼容。新增模板一次文档事务，保留原surface/collection可见尺寸预设。

两条新ART专项通过：44模板真实构造/属性/回收、原native默认与作者覆盖、图标与标签回退，真实Spinner横向布局/CheckBox、每次添加单步undo/redo、重建、单步编辑器历史及保存；零项目构建/同步，用户五工程/偏好保留。JAR 1,433,925字节/源码ZIP 3,204,789字节独立目录字节复现并公开匿名核验，188旧资产未覆盖、release共191项。宿主48,897,380字节/17DEX/15,714类，较v28字节数不增。完整AbstractParser/项目资源与链接R.id、资源/Manifest实时失效和归属仍待，未计完整设计器完成。见evidence/original-palette-verification.json。


### 设计器资源/Manifest事件失效与重载：已验证

宿主使用有界FileObserver监听选中资源集（含模型给出的现有依赖/生成资源根）、源Manifest/已验证选中merged Manifest路径和祖先Gradle配置名；250ms合并文件写入/原子重命名/增删事件，新增限定符目录后重建监听，关闭设计器即释放监听。重新读取既有资源/Manifest快照，复用原AGP资源合并器、配置选择器与图形档案；准备期间再次修改会取消旧结果并处理最后一次变更。重载不改设计草稿/选中/历史或文件，Manifest application/activity主题选择按新快照重解；资源按钮常驻且复用已加载插件，未启用时自动刷新不下载插件。超过256目录或监听不可用会提示并保留手动刷新。

两条新ART专项通过：真实CLOSE_WRITE/原子rename、Manifest/新增目录事件、无关文件忽略、close后无回调、拒绝symlink；真实设计器连续values/include修改、values-v1新增/删除、源Manifest主题变化、原草稿与单步历史/旋转重建/手动刷新及保存通过，零项目同步/构建，用户五工程与偏好不变。宿主48,898,412字节/17DEX/15,719类，较v29增加1,032字节；复用已公开v29外置载荷，无新JVM组件或资产发布。未保存外部编辑器输入、未生成输出、完整布局归属/AbstractParser/链接ID及更多AGP依赖/merged Manifest设备覆盖仍待。见evidence/resource-reload-verification.json。


### 原AAPT values表/类型解析与数组：ART v30 已交付

SDK插件增加实际运行的原TableExtractor/ResourceTable/ResourceEntry/ResourceValues/IResourceTable字节，来自既有SHA固定的远程XML/tooling输入；当前打包1,011个远程资源依赖类、56份固定对应源码，原SDK输入仍104份，未本地编译独立JVM组件。补齐ResourceVisibility固定源码，org.w3c.dom/org.xml.sax由平台提供，不重复打包。OriginalValues只接收有界选中values XML，用原表存储、原match/isBetterThan逐资源选择配置；只读快照不持Context、不打开Source路径，与原XmlProcessor在同一共享JAXP factory监视器内关闭DTD/外部实体。

源/合并资源快照实际使用原标量结果：字符串转义/Unicode/别名、十六进制和负整数、布尔/颜色/尺寸。类型化字符串引用保留至最终native setter，避免\@string/x字面量被二次解引用；原数组直接交给原widget handler及原生Spinner/ListView，不再为纯字符串数组创建aapt图形档案。样式/主题条目仍保留现有有界宿主parser；不猜测外部namespace、框架或链接后ID。老插件compile默认为null继续兼容，原values编译失败会提示并保留既有有界回退。

两条新ART专项通过：真实原表解码、locale/night逐名称选择、typed值/字面引用、不可变快照与新数组、DTD/非法根/坏XML/重复/取消保护；真实界面转义文字/颜色/数组、无native档案、资源事件重载、草稿undo/redo/重建、单步编辑器历史及保留引用保存通过，零项目同步/构建，五工程与偏好保留。JAR 1,483,634字节/源码ZIP 3,217,882字节独立目录字节复现并公开匿名核验，191旧资产未覆盖、release共194项。宿主48,898,412字节/17DEX/15,722类，较前一资源重载宿主字节数不增，可选原表/提取器未嵌入。完整AbstractParser/basicParseUtils绑定、原style-bag/项目namespace/框架表与链接R.id继续处理。见evidence/original-values-verification.json。


### 原AbstractParser/基础解析与选中表查找：ART v31 已交付

新增固定原AbstractParser与lookup.kt，原SDK输入106份。真实IViewAdapter经仅绑定/弹窗扩展的AdapterValues继承原AbstractParser；原basicParseUtils和lookup函数体编译到实例BasicParserRuntime/BasicParseLookup，SelectedValuesModule每次借用当前不可变快照的真实原ResourceTable接口，无全局ProjectManager/Context。原未限定名搜索、类型resolver、配置选择实际进入原生赋值，匹配类型的原模型属性保留@integer/@dimen等引用。只有原widget注册属性延迟至原setter，宿主Progress/include/layout参数继续原准备路径，旧enum/兼容输入保留字面量。

SDK编译副本修复原digits-only整数与首字符数字尺寸分支，支持符号/十六进制和符号/前导小数尺寸，保留零/wrap/match及XML像素尺寸取整；显式空字符串、原数组item别名和@null颜色别名正确保留。AAPT makeNull为空Reference，不能当缺失引用。ID继续原作用域表回调；图形继续已有验证快照，不打开FileReference路径；框架gravity attr缺失时明确用现有flags回调，不伪造框架表。回调finally归还NO_VALUES，SDK sentinel显式实现共享方法以兼容宿主desugar；旧rawValues/compile可选方法有缺失保护。

三条ART专项通过（两条新用例+直接受影响44模板核心回归）：反射确认真实parser声明于原基类，原查找/float/long/int/bool/color/尺寸/数组/date/ID及图形边界赋值、十六进制literal、原模型保留引用、literal clock/数组、null tint、异常后无快照和树回收；真实界面资源重载、草稿历史/重建、保存原引用及资源源文不变；44原UiWidget模板仍能创建/释放，零项目同步/构建，五工程/偏好保留。JAR 1,496,313字节/源码ZIP 3,228,719字节独立目录字节复现并公开匿名核验，194旧资产未覆盖、release共197项。宿主48,898,412字节/17DEX/15,723类，较v30字节数不增，原解析实现未入主包。原style-bag/项目namespace/框架表与链接R.id及更广模块/设备语义仍待，未计完整AndroidModule完成。见evidence/abstract-parser-verification.json。


### 原样式cooked字符串元数据：XML v5 / ART v33已交付

在6022对固定原编译副本做三项显式适配：RawString增加可空cookedString，clone传递；TableExtractor在去raw外引号前保存已有flattenXmlSubTree.styleString.str。raw值/equality/flatten保持原行为。SDK直接消费原结果，移除v32二次XmlStringBuilder解析；原typed主题/include/native传递保持。5项远程定向测试与独立源码ZIP离线复现JAR/ZIP通过，JVM源码归档始终远端。SDK同样独立目录JAR/ZIP字节复现。

2条ART专项9.495s通过：同raw XML直接由设备AAPT2编译后的TextView文字/hint、TextClock hint/format与原可编辑预览一致，覆盖quoted空白、普通空白折叠、Unicode/引号/换行、literal @/?和include克隆；原selected bag核心通过，作者XML/用户工程偏好不变，无Gradle同步/构建。原生参考绕过会预先折叠空白的Gradle测试资源合并器。资源档案仅测试使用、未安装。六新资产匿名HTTPS核验，200旧资产未改、release206项；远端release下载超时用临时SSH回环SOCKS中转，远端校验，结束后监听已确认移除。宿主48,898,412字节、实现仍在外置载荷。见evidence/raw-style-verification.json。


### 布局直接资源根归属已接通

布局选择不再仅依赖projectDir最长前缀：原模型直接selectedSourceSets/resDirectories和mainArtifact/generatedResourceFolders构成归属根，传递依赖资源不认领布局；优先最深声明根，等深不同模块共享根显式报歧义。资源源集、merged Manifest、Manifest监听与XML/资源native请求统一使用该归属。Java文件规则和显式打开非活动源集的目录fallback保持既有行为。

3项新宿主通过共享根/嵌套/生成根/依赖排除/歧义及资源-Manifest一致性；1条新界面专项14.401s通过：缓存AGP结构fixture中布局物理位于app内、实际由library/release声明，原AGP merger给出library文字与主题色，重建/values观察器刷新仍正确。零新增同步/构建，未声称执行新Gradle模型同步。宿主APK48,898,412字节、体积不增，仍用已发布ART v33，无新增载荷。见evidence/resource-ownership-verification.json。未保存资源输入、完整namespace/框架与链接ID等继续推进。


### 未保存资源输入已接通

设计器receipt单独记录进入时未保存的可编辑文档；小型输入流适配器把项目内XML草稿送入既有values/include/drawable读取、单根原AAPT及多根原AGP合并/系统预览快照。没有新增资源解析器或载荷。干净标签不覆盖磁盘，保留FileObserver刷新；外部缓存/源码附件/二进制仍从受控磁盘读取。物理文件准入、每文件/总字节预算、严格UTF8编码、符号链接和取消限制保持；不从标签虚构不存在的文件。

3项新宿主通过不可变receipt、直接资源与跨根/项目依赖覆盖、外部缓存排除及UTF8/符号链接边界；1条新界面专项22.324s含单根无模型与缓存AGP结构双根两场景：真实编辑器三种草稿进入可编辑和设备AAPT2原生预览，文字/hint/颜色/背景一致，重建保留；干净资源标签仍随磁盘刷新。预览不隐式保存，撤销重做及既有显式“保存全部草稿”正确，零新同步/Gradle构建。APK48,898,412字节/17DEX/15,729类，体积不增，用户五工程/偏好保留。见evidence/resource-draft-verification.json。未保存源Manifest、占位符/已合并产物及完整namespace/框架/链接ID继续推进。


### 真实模块namespace：ART v34已交付

沿用原getProjects/getMetadata导出的AndroidProjectMetadata.namespace，经直接资源根归属/SourceSets传入原TableExtractor快照。原ResourceTablePackage.name绑定实际namespace，原entries/config/reference和限定名lookup实际运行；不以applicationId或Manifest package猜测，不给未知框架/依赖包建立别名。显式ModuleCompiler/ModuleSnapshot/ModuleResources能力避免default ABI；宿主仅结构性style/include/drawable归属适配，typed literal文本保持原样。

原生AAPT2以实际namespace链接资源表，--rename-manifest-package仅将Manifest固定为私有预览包。平台二进制XML读取有界生成metadata，结合root资源private asset cookie复核表包名；ApplicationInfo/Context仍私有包/BootClassLoader，不安装档案、不加载项目代码、不调用PackageArchiveInfo。include/font限定引用先验证当前归属再走已有循环/二进制字体限制。

2项宿主、5条ART专项30.935s通过：真实原表包名/alias/父style/theme attr/include/array/drawable/scalar、literal与原模型raw限定引用、native对照及释放；外包/appId/framework不冒充当前包，两个namespace档案可并存，namespace等于宿主包名也不泄漏宿主资源；真实界面原AGP双根合并/重建/刷新与系统预览，以及直接受影响的旧未命名档案路径。另只读核对13份既有缓存中12个Android模块均有非空namespace；未执行新Gradle同步。SDK JAR 1,498,840字节/源码ZIP 3,234,043字节独立目录逐字节复现，三新资产公开匿名核验、206旧资产不变、release209项。宿主48,898,412字节/17DEX/15,734类，体积不增。独立框架/依赖表、真实链接与qualified ID及其余module接口未计完成。见evidence/namespace-verification.json。
