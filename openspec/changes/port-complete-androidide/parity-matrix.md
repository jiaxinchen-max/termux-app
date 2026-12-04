# 能力对照

可选 IDE 引擎及模板缩略图由按需组件提供。ARM64 交付已通过彩色 Vulkan 贪吃蛇在模拟器内的构建、保留数据安装和启动。固定上游 58 个模块的处置见 upstream-modules.json，剩余功能和兼容验证见 tasks.md。

|编号|上游能力|目标代码与验证|状态|
|---|---|---|---|
|P01|欢迎页、模板、打开和最近项目|IdeWelcomeView/IdeTemplateClient/IdeTemplateWizard/IdeWorkspace；原八模板/模型/recipes/assets外置插件实际编译，五参数/Compose Kotlin-only及原子发布，30组生成、源码字节复现、32.001s真实向导、Java/Compose生成输出SDK构建通过；三资产公开、APK增8083B|原模板引擎已接通；八张原始模板缩略图由 75,612 字节按需组件提供，首次公开下载、选择和重建通过；导入范围与兼容继续验证，Java/Compose生成示例已实际安装运行、临时包已回收|
|P02|界面内 Git 克隆|原生Git前台任务、暂存发布、日志/取消/超时/中断清理；11项Git宿主及3项HTTP(S)设备测试通过，含公开HTTPS和Android DNS适配|Android 35 验证配置 Termux 公钥和已知主机后，从 IDE 克隆 OpenSSH 私有仓库并打开文件。见 evidence/git-ssh-private-verification.json。更多托管环境待验证。固定上游无交互认证界面、递归子模块/LFS专门集成，不计移植缺口|
|P03|文件树新建、重命名、删除、路径复制及打开方式|已接入项目内重命名/删除/双路径复制，9项文件操作宿主及真实UI回归通过；草稿、撤销及导航路径随操作迁移|打开方式已接入：只读精确URI/系统选择器/磁盘版本确认，4项新宿主及9.14s真实跨UID设备流程通过（写入/相邻文件拒绝、草稿撤销保留），无需同步或组件；项目根重命名已接入：7项新宿主及19.189s进行中跨重建设备流程通过，草稿/撤销/选区/导航/最近路径迁移，旧/新模型失效需重同步，活动任务拒绝；更多项目兼容验证仍待继续|
|P04|Sora 编辑、选择、缩进、片段、撤销与重做、主题、标签和旋转恢复|IdeCodeEditor、IdeEditorBuffer、IdeEditorSession；草稿/撤销/重建设备回归通过；新增关闭其他/全部标签、定向保存/丢弃/取消及保存失败保留草稿两项UI测试通过|内核、批量关闭与通用设置子集已接入；选区跨标签及重建恢复。自定义编辑器字体及同路径刷新/坏字体回退已验证；Java字符配对/引号包围选区及原子撤销已接入；Java注释/取消行注释已接入：4项新宿主及10.994s新设备流程通过，无需同步或组件请求，支持选区/CRLF/单步撤销/重建；新增Java AST扩大选区（v11已公开）、本地全选与长选，7项组件/3项宿主/14.078s新设备流程通过，草稿/光标收据、重建取消和不新增撤销记录已验证；自定义编辑器界面配色已接入：目录元数据/JSON、选择、宿主深浅变体及后台重载/整套回退，7项新宿主及93.502s新设备流程通过，草稿/选区/撤销和偏好保留，无组件变更；Java词法代码块粘滞滚动已接入：原Sora最多三层固定行/换行隐藏/选区收起，6项新宿主及16.369s新设备流程一次通过，草稿/选区/撤销/重建保留，无组件请求；Tree-sitter v1可选插件已接通五种语言原查询/局部作用域/跨度及原查询提供的语法块，三资产公开、源码JAR/ZIP复现和真实界面/生产下载通过，主APK仅增1988字节；v2原语言配色解析/StyleDef/HEX跨度与自定义局部规则已接通，3.556s引擎/14.454s热重载界面/3.831s受影响语言检查通过，三资产公开且主APK体积不变；v15补全API/type独立文字与实际平台元数据已交付，11项远程/4项宿主/41.222s设备流程和源码复现通过、三资产公开，主APK仅增1816字节；更多语言/精确语法范围、v3原Java括号换行已接通，12.126s引擎/28.084s真实IME/重建/单步撤销通过，JAR/ZIP复现、三资产公开、主APK体积不变；v4原Java查询缩进已交付：3.997s引擎/23.975s真实Enter与重建撤销通过，JAR/ZIP复现及三资产公开、主包体积不变；限32Ki UTF16/2048行与协作预算，其他语言/更大文件/增量树及其余动作/语言设置待迁移；autoSave在固定上游只有设置项定义，未发现执行接入，不计作已有执行能力|
|P05|Java 项目语义补全|原 javac + FindCompletionsAt；参照ImportCompletionProvider/ClassNamesCompletionProvider增加真实声明/依赖/平台导入库存，40项远程组件测试及native设备链路通过|手动/可选自动补全、跨草稿和退格刷新已接入；新增import包/类型/成员类型/静态成员及未导入顶层类型自动import，类型替换与导入单步撤销/重建通过；v3三资产已公开交付并验证设备正常下载，v27 接通未解析方法和静态字段的诊断自动导入。v28 输入静态方法或字段时可选候选，名称与静态导入作为同一次编辑。更多上下文及大型项目性能待验证|
|P06|Java 定义、重载、跨模块和依赖源码跳转及返回历史|固定 relocated javac 符号/源位置；扩展已同步二进制附件导航，59项Java与4项tooling远程测试、源码复现，真实Java Maven附件/只读历史/草稿设备通过|已提供Java源码附件的依赖定义及只读搜索/历史重开已接入；Java v5/tooling v3六资产已公开交付并验证设备正常下载；Java v26 完成构造器声明、new 与 Type::new 导航及引用。v27 支持带模块和源码集目录前缀的源码 ZIP，真实 Maven 依赖通过只读跳转和返回草稿验证。v28 接入对应 API 的已安装 SDK 源码，补齐 AGP 模型未提供的 Maven 同坐标或唯一 Gradle 缓存附件。v29 增加 SDK 扩展平台与分类 Maven 制品附件。v32 增加 SDK 源码 ZIP 与同类跨方法定义复用，后者通过模拟器专项。更多实际平台和 AGP 组合待验证|
|P07|Java 引用和参数签名|原 FindReferences；参照 SignatureProvider 的 javac 作用域/成员/构造器重载枚举，token/AST 参数定位；28项组件测试与真实native草稿/取消设备验证通过|手动引用/签名及可选自动参数提示已接入；括号/逗号触发、参数高亮、其他未保存草稿、变长参数/嵌套参数、撤销与重建取消设备通过；签名文档/依赖源码参数名及更广兼容待迁移；v17原文档摘要和项目/依赖源码参数名已交付，21远程/7宿主/27.527s设备及离线复现/三资产公开通过，手动和自动窗口支持，主包体积不变；更多兼容仍待；完整正文/继承文档属于固定上游缺口|
|P08|Java 诊断、导入、抽象方法实现和代码生成|原javac诊断、全草稿及Sora标注；可选自动诊断/类型导入；固定JavaPoet与javac成员/字段模型|诊断/导入、抽象方法占位、Getter/Setter、字段构造器及toString均已验证并公开，v9匿名摘要通过。新增选择覆盖继承方法：泛型/边界/重载/协变/varargs、可访问性/final排除、父类/接口默认委托及throws、抽象默认占位；10项新组件、1项新宿主、1条设备流程通过（21.209s，无新同步），预览/CRLF/选区/撤销/重建及零诊断通过，v10三资产已公开并通过匿名摘要核验（47个旧资产未变）。普通类空白final缺失构造器诊断入口已接通并经14.405s新设备流程验证（嵌套泛型目标、预览取消/应用、撤销重做、零同步/零诊断，非Java record语法）。新增未捕获异常声明throws：真实诊断/异常类型、嵌套方法/显式构造器、全限定追加与新错误拒绝，8项新组件/2项新宿主/15.91s新设备流程一次通过，跨草稿/选区/预览取消及重建/单步撤销通过，源码在6022离线复现一致；v12三资产已明确授权公开，匿名大小/SHA核验通过，53个旧资产未变，无旧下载UI回归。新增unchecked警告抑制：方法/显式构造器注解新增与语义合并（单值/常量/数组/注释/尾逗号），8项新组件/2项新宿主/15.395s新设备流程一次通过，跨草稿/选区/预览取消和重建/单步撤销通过；v13三资产已获本组授权公开发布，匿名大小/SHA核验通过，56个旧资产未变。新增未使用throws INFO与移除：类型观察/子类型/保守跳过、lexer保留注释/其他类型、新错误/catch冲突拒绝；8项新组件/2项新宿主/15.225s新设备一次通过，v14三资产待公开交付。更多代码动作/注解或附件参数名/重构及增量缓存仍待接入；v16精确单字符类型诊断导入已交付：7项远程/5项宿主/44.312s设备、远程复现及三资产公开通过，自动补全阈值保持不变|
|P09|可撤销 Java/XML 格式化|原 Google Java formatter 与原 XMLFormatter；资源混合文本/CDATA/xml:space、幂等性、native 设备协议及 Sora 单步撤销验证|手动格式化及真实宿主重建/撤销回归通过，完整设置待完成|
|P10|Android XML 标签、属性、枚举和资源补全|Lemminx DOM、AAPT 资源表、SDK 控件、项目文件级缓存及五类资源规则。复用原 ClassTrie、SDK API 表、资源引用模式和尺寸单位。|XML v13–v17 已公开。设备验证同名属性隔离、五类资源、Manifest 值和 API 提示、布局类标签，以及资源包/类型/条目和尺寸补全。多模块专项复用保存的真实 Gradle 模型。v19 已在编辑器验证主题属性引用、百分比和尺寸混合候选，并完成公开发布。更广值匹配及性能兼容待完成。|
|P11|Gradle 模块、依赖、类路径、SDK、变体、任务及取消重试|IdeToolingRpc、IdeToolingModel、IdeBuildService；真实上游服务两模块 JVM 集成测试通过；设备 native 两模块同步、缓存命中和取消回收通过|AGP 8.5.2／8.6.1、8.10.1 和 8.13.2 的应用／库双模块、两维度 flavor、debug／release 模型均已验证。Tooling v5 分离 Wrapper 安装日志和 JSON-RPC。任务、变体选择、构建和取消设备端到端通过。本地 AGP 测试夹具按已解析的依赖边匹配变体，模拟器验证了定制源集、精确重载及夹具到主源码跳转。|
|P12|项目、平台、资源索引与框架 API 版本|原 ClassTrie/JAR reader；模块隔离平台类路径、Gradle 项目与用户目录配置、Gradle 8.7 实际观察到的本地外部脚本和工具路径失效测试通过|源码、依赖、平台及草稿资源索引已接入。选中 AGP 变体补入自定义生成根。Gradle 8.7／8.11.1／8.13 验证了报告的文件读取、路径存在性、目录列表及输入变更失效。保留复合构建、buildSrc 与文件 Provider 跟踪。|
|P13|文件内和项目级搜索替换及结果跳转|原 Sora 字面、正则和捕获组替换。项目替换复用预览、版本校验和逐文件撤销。|12 标签之外的审阅草稿、16 文件保存冲突检查和 Java/XML 的第 17 份草稿验证已通过。最近一批可整批撤销，任一目标草稿变更时拒绝执行。15 文件设备流程通过，覆盖界面重建、未打开草稿的逐文件重做及再次保存。扫描容量继续生效。|
|P14|布局预览及已有设计器：拖放、层级、属性、资源、撤销重做、XML输出|原SDK白名单/adapter子集，v16 Spinner/ListView/GridView及SDK数组/默认示例行、v17三种SDK时钟/原格式及时区、v18原生数字滚轮/日历与命名样式及原日期函数、v19原图形/媒体叶控件与真实Surface释放、v20模拟时钟/手势容器原公开handler及只读事件、v21原AbsoluteLayout与SDK x/y、v22原WebView/资源上下文与显式SDK回收、v23原视图/namespace/属性模型真实分发、v24原XmlProcessor/XmlNode主/include预览、v25渲染树原模型持有/复用与addChild、v26原LayoutInflaterImpl快照递归/后序事件、v27原include/merge资源边界、v28原ID/relative规则/checkedButton与wrapper移除、v29原UiWidget面板/模板/默认属性，RelativeLayout/主题/textAppearance/include、原AGP源集/生成/依赖资源及构建后合并Manifest；v14原生图片/根主题XML桥，v15六边TextView图标/框架引用和原链接/跑马灯handler。28组两密度LTR/RTL严格像素及框架图标重建/单次撤销通过。见dependency-resource、merged-manifest、editable-images、text-drawables、collections、clocks、native-leaves、graphics-widgets、gesture-clock、absolute-layout、webview、model-core、original-xml、preview-tree、original-inflater、original-include、original-ids、original-palette-verification.json|完整inflater/项目资源接口/元数据及其余原控件仍待；可编辑字体/状态色为原上游无对应handler的可选增强。局部主题二进制图片、复杂namespace/AppCompat/Material/自定义View及Manifest实时失效/布局归属仍待|
|P15|构建变体、任务、监督、日志导出|原模型任务过滤和模块变体重同步、选定任务监督/取消、APK导出；18项定向宿主测试通过|任务/变体设备端到端通过；已结束任务轮转日志快照导出、8项宿主及真实ContentResolver/忙状态回归通过；系统文件选择器实体旋转及更多项目待回归|
|P16|应用运行日志及用户手动安装后启动|原模型应用ID选择/确认、配置/模型重检；真实native debug/release同步、未安装拒绝、API35跨UID启动及草稿保留通过；旧平台启动2项宿主测试通过|启动及运行日志首版已接入：4项新宿主、真实跨UID日志UI和AGP8.5.2 debug/release注入边界通过；另已接入筛选快照导出，4项新宿主及1条8.203秒系统旋转/跨UID文档写入流程通过；AAR/对应源码/pin已按持续授权公开；全新隔离私有目录的生产注入/公开下载入口3.323秒通过（未预置候选、用户缓存不改），LogSender v2 已通过 API 35 双进程与隔离验证，Android 12 起按 UID 采集；其余平台和 AGP/flavor 兼容待完成|
|P17|终端、工具、自定义环境及 IDE 设置|已复用 Termux 终端及 JDK/SDK 路径设置；通用编辑设置覆盖实际 Tab/退格、持久偏好、取消和重建。代码键盘选项已通过真实设备 `EditorInfo` 验证|通用设置子集已接入；其余 IDE/语言设置及环境兼容待完成|
|P18|全部模块迁移处置、许可证、依赖、ABI、体积及验证证据|58 个固定上游模块已清点，ARM64 宿主、按需组件边界和 Vulkan 游戏通过。|完整功能对照与其他设备矩阵待完成。|

本地字体补充：系统只读预览已实际接通TTF/OTF路径及直接本地字体族，字体选择/原生渲染/重建/编辑器撤销保存通过，六资产公开。原可编辑画布字体、依赖资源/更多生成输出和更多字体/API仍待，见evidence/fonts-verification.json。


2026-11-30 框架表增量：原ProtoDeserialize的显式type/entry身份、LinkedResourceTables原配置筛选与真实android表/数字索引已在外置XML v6/ART v35运行；原lookup/flags与框架scalar/array/alias已驱动真实设计器重建/刷新。10远端/3新ART及JAR/ZIP复现通过，六资产公开，APK体积未增长。完整框架主题/父样式、应用/依赖链接表与qualified native View ID仍未闭合，不能据此标记整项资源/设计器移植完成。证据：evidence/linked-framework-verification.json。


2026-11-30 原生主题范围增量：ART v36把已验证私有资源档案的Android原生Theme/Context接入原可编辑树，支持framework父主题、局部/兄弟范围、stateful文字颜色和复杂局部/直接framework绘图。7宿主/4设备路径与SDK源码JAR/ZIP复现通过，三资产公开，APK未增长。明确保留完整widget显式style/textAppearance、应用/依赖链接ID与其余module/Manifest待办，见evidence/native-theme-verification.json。

2026-12-01 ART v37：原生二进制属性驱动平台控件构造，framework/项目style、TextAppearance及TTF/XML字体接入原可编辑树；原Inflater首次bind显式保留SDK默认值。草稿重编译与重建、7宿主/4设备路径及JAR/ZIP复现通过，三资产公开、APK不增。父容器LayoutParams和完整依赖/链接ID仍待，见evidence/native-text-verification.json。

2026-12-01 ART v38：可编辑树父容器通过实际SDK/binary AttributeSet生成LayoutParams，接通Grid跨距/权重、RTL、include回退及merge根。两条新设备路径含四配置原生树对照与真实草稿重建/刷新，JAR/ZIP复现和三新资产公开，APK不增。完整依赖链接ID/Manifest/其余整体任务继续，见evidence/native-params-verification.json。

2026-12-01 Manifest JVM v6：实际AGP8.6.1任务源与原ManifestHelper/ManifestMerger2接通，项目依赖Manifest草稿及应用placeholder进入原生主题预览；实际任务完整语义树对比、取消准备恢复/重建/源监听、源码复现及三资产公开通过，APK不增。生成依赖/导航输入、其他AGP/自动归属及完整链接ID仍待。见evidence/manifest-source-verification.json。

2026-12-01 ART v39：私有AAPT/框架真实ID进入原IDTable，模块限定锚点、同名隔离、include/style ID与单选组接通；原生循环准入、两配置SDK对照/草稿历史、源码复现与三资产公开通过，APK不增。独立依赖linked tables/任意依赖包与更多兼容仍待。见evidence/native-ids-verification.json。

2026-12-01 Tree-sitter v5：完整原TsTextDocument和原消息类型接通每编辑器增量树；165组五语言/三分隔符冷解析等价及真实会话回收/草稿历史首次通过，源码字节复现与三资产公开、APK不增。查询结果仍全快照，完整worker、其他语言/大文件缩进及语义缓存仍待。见evidence/incremental-verification.json。

2026-12-01 Java v18：原AOSP/Google格式化选项方法及偏好接通格式化/导入排序，默认AOSP、旧RPC默认兼容；6远端/1宿主/23.535s实际UI及源码JAR复现、三资产公开通过。APK仅增2284B设置接线，XML完整设置/语义缓存仍待。见evidence/java-format-style-verification.json。

2026-12-01 XML v7：共同编辑器缩进设置进入原formatter/builder，2/4/6/8空格和Tab、错误恢复/保真及真实草稿历史通过；源码JAR/ZIP复现与三资产公开，宿主仅增1100B。其他原XML选项与语言缓存仍待。见evidence/xml-indent-verification.json。

2026-12-01 Java v19：批量诊断导入接通现有精确javac引擎及原交互流程，歧义选择/一次预览/取消/草稿事务；7远端、源码复现、fat JAR与22.319s真实UI通过，三资产公开、APK仅增1464B。未使用声明/缺失方法和其余语言范围继续。见evidence/auto-imports-verification.json。

2026-12-01 Java v20：完整原未使用声明诊断器和四个原重写器接通菜单；Tab列号传输修复、9远端/1宿主/36.979s最终设备与干净源码字节复现通过，三资产公开、242旧资产保持，APK仅增2976B。原Java菜单剩余缺失方法；其他编辑/资源范围仍InProgress。见evidence/unused-declarations-verification.json。

2026-12-01 Java v21：原缺失方法生成器/定位器/缩进工具接通当前及另一源码草稿，预览与receipt/目标磁盘版本/撤销事务；7远端/2宿主/39.458s实际UI及干净源码复现、三资产公开通过，APK仅增1508B。固定菜单22项动作入口闭合，完整语义服务/缓存与其他XML/资源范围仍InProgress。见evidence/missing-method-verification.json、java-registered-actions-coverage.json。

2026-12-01 XML v8：完整原preferences/options/枚举编译并接通全部15项格式化偏好及独立设置页，保留数据保护/旧默认/自动缩进；8远端/1宿主/42.001s真实UI、双JAR与干净JAR/ZIP复现通过，三资产公开、248旧资产保持，APK仅增11816B。语义缓存/其余XML和资源范围仍InProgress。见evidence/xml-format-options-verification.json。

2026-12-01 Java v22：完整原方法引用完成器及第二冒号触发接入既有pipeline，原javac方法/静态/访问/重载与泛型信息复用；7远端/1宿主/56.458s实际窗口、干净源码复现和三资产公开通过，251旧资产保持，APK不增。原fuzzy/交集等边界及8工程模板/缓存/资源范围仍InProgress。见evidence/member-reference-verification.json。

2026-12-01 模板v1：原8注册模板与75原Kotlin/权限模型/六个AndroidUtils纯函数实际编译，五参数向导与私有生成/进程退出后校验发布接通。JAR541,528B、对应源码345,777B均离线字节复现；5远端覆盖30配置、3宿主和32.001s设备专项，Java/Groovy与Compose/KTS真实生成输出均通过SDK构建。三新资产公开、254旧资产保持，APK48,927,643B（仅增8083B）。后续示例安装检查遇到ADB shell无响应，未声称已运行两个新APK；整体仍InProgress。见evidence/templates-verification.json。

2026-12-01 AGP8.5.2输入兼容：已证明与8.6.1的ResourceComputer源码相同并接通精确版本门禁；真实app/library/debug/release导出、原空库Manifest生成以及6022既有原合并器/SDK输出语义差分通过，19宿主检查和APK打包通过，体积不增/无新组件。新版本设备同步预览待现有ADB shell恢复，不能计作该设备路径完成；见evidence/agp852-resource-verification.json。

模板安装补充：现有AVD的adbd恢复后，设备生成的Java/Compose工程经SDK构建所得APK均已安装启动并核验Hello World!/Hello Android!，临时应用已回收，无AVD重启/清数据；原八模板该附加验证项闭合。

AGP8.5.2设备闭合：67.555s真实native同步+原资源任务、双模块原Manifest完整语义差分、库草稿/占位符/主题选择及重建通过，五工程/偏好保持。该版本输入兼容已完成，独立依赖表/原module资源接口候选继续。

2026-12-01 XML v9/ART v40：四原AndroidModule选表方法及原tooling包名提取接通独立项目/AAR values表，qualified标量/数组与原parser实际驱动设计器。9远端/3宿主、两端源码JAR/ZIP复现及43.79s设备通过，六资产公开、257旧资产保持、release263，宿主不增；原模块/registry、应用依赖链接ID与任意依赖XML/native档案仍待。qualified style parent/item已导出，宿主样式准入下一项继续，见evidence/module-resource-graph-verification.json。

2026-12-01 依赖style宿主接线：实际原表导出的qualified样式进入app/source/AAR父链、默认style及局部主题，XML优先级/literal/布局参数/循环与兄弟隔离通过；2新宿主/1真实原生树专项（含独立原生包探针共3.737s）、无新组件或APK增长，五工程/偏好保持。二进制依赖包仅SDK编译+公开加载探针通过，生产链路仍待，见evidence/dependency-styles-verification.json。

2026-12-01 ART v41：独立项目及 AAR 的公开 values 使用 AAPT2 原生资源包，实际可编辑与系统预览、草稿及重建撤销通过。引擎专项、源码复现、三资产发布和匿名校验通过。真实应用 R ID、任意依赖绘图与布局文件仍待。见 evidence/native-packages-verification.json。

2026-12-01 ART v42：独立项目及 AAR 的跨包布局、绘图及资源归属已接入两种预览，源码复现、真实工程与公开交付通过。见 evidence/native-package-files-publication.json。

2026-12-01 ART v43：主预览档案使用 AGP 原始 stableIds.txt，已有布局、样式、View ID 及草稿 ID 无碰撞经实际工程验证。12 项宿主检查、两种预览和重建、源码复现及三资产公开核验通过。见 evidence/linked-resource-ids-verification.json。

2026-12-01 ART v44 可编辑设计器按模型和包复用原 AAPT 表。已验证包更新、删除、变体隔离、失败回退、界面重建和清理。见 evidence/designer-registry-verification.json。
