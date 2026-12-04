## 当前执行状态与授权（2026-11-30）

完整 AndroidIDE 移植继续进行。用户要求持续推进；组件及后续版本JAR/AAR/DEX、源码ZIP、固定配置已持续授权公开发布到jiaxinchen-max/termux-app-packages的ide-components release，保留旧资产。历史逐组三资产“待授权”不再是当前门禁。不提交/推送，不启动本地容器/VM，不清理用户数据或既有脏改动。独立JVM组件工作仍在6022，SDK/ART插件/设备工作本地；编译机失联每5分钟重试并继续独立工作。

用户指定的Java+C/C++、真实Vulkan、每节彩色身体、Java界面/存档/设置贪吃蛇端到端验收已通过：设备IDE真实界面同步/构建，安装设备产物，24项运行与14项进程重启检查通过。工程examples/vulkan-snake；设备工程RainbowVulkanSnake；证据evidence/vulkan-snake-acceptance.json。此为项目级clang recipe，通用externalNativeBuild/NDK/CMake仍未完成；游戏通过不等同全部移植完成。

最新组件交付为 XML v19、Java v32、Tree-sitter v9 及设计器 ART v48。贪吃蛇验收已通过，完整移植仍在推进。剩余实现和兼容验证见 tasks.md 及 parity-matrix.md。


## 最近完成：系统预览图片资源 v3 / ART v12（2026-11-30）

原AGP ResourceSet/ResourceMerger扩展原字节PNG/JPEG/WebP/九宫格和mipmap传递，JSON仅增加单base64字段对象；仍由原库负责文件名、同源集等优先级、跨源集覆盖及限定符，不写新合并算法。JVM不解码图片或安装SDK；capability binaryImages=source-set-v1防止旧载荷静默丢数据。按需ART新增兼容compileSnapshot接口，复用公开BitmapFactory尺寸/MIME与ImageDecoder头回调，在分配像素前拒绝无效/动画图片，再交设备原生AAPT2、Resources/DrawableInflater编译和渲染。源集图片引用进入属性资源选择器，当前设计草稿可直接系统预览，不改写原图或加载项目类。

图片1MiB/文件、边长2048、总像素8Mi；输入总4MiB/128文件，XML仍64KiB/文件及1MiB总量，合并JSON6MiB。SDK编译快照6MiB/256文件，XML2MiB，资源APK4MiB。API28+静态WebP，API26/27明确拒绝WebP；本轮仅API35既有模拟器验证。原可编辑近似画布仍对图片/状态色显示未解析提示，系统预览可正确显示，不宣称原完整inflater/依赖/字体已完成。

18项远程组件检查（新5项）、实际fat JAR二进制/旧XML/回执/shutdown及完整对应源码ZIP离线JAR字节复现通过；仍11组固定库和对应源码/许可。11项直接受影响宿主检查（新3项）通过。v12完整SDK源码ZIP在新目录离线重建JAR/ZIP均字节一致；普通同名onClick字符串不再误当反射属性，Android inputMethod/style onClick仍明确拒绝。

2条不同设备流程通过：7.895秒SDK预检、316.3秒真实AGP8.5.2三根完整流程，均首次通过。图片校验核对6份实际选中字节；mdpi调试源与xhdpi主源的PNG像素和8/16内在宽度正确。7控件×2密度档（160竖屏、320横屏）、启用/禁用4组整图像素一致，含tile、JPEG/WebP、原生NinePatchDrawable类型/内边距、mipmap PNG及AdaptiveIconDrawable；4类图片错误拒绝，合法AOSP动画WebP先由独立SDK解码确认为动画再验证拒绝。选择器实际选择@drawable/bi_png，系统预览确为BitmapDrawable；准备中重建重试、设计器历史/重建/一次编辑器撤销/显式保存和任务清理通过，其他23份资源字节不变。SDK预检使用预选夹具，只算引擎预检；真实流程确用原JVM选中的真实模型输出。原服务Project read=247239ms；real_sync_ms=278907含原生预检，不能当作纯同步耗时。

固定像素由API35 Bitmap编码器一次生成，夹具生成0.215秒不算产品测试。动画拒绝夹具固定AOSP CTS提交1daba777、保留Apache-2.0许可继承/来源/SHA；本地ffmpeg没有WebP编码器，未安装新依赖。测试包minSdk24首次链接因adaptive-icon未限定失败，补齐mipmap-v26后14秒构建通过；主包版本门槛未调整。真实26份保存输出（17 XML资源+7图片+Manifest+Java）完整AGP8.6.1/SDK34工程6秒构建，未安装额外fixture。系统预览截图已读取确认调试标题状态色与紫黄PNG棋盘，原画布占位提示保持。

JVM v3 JAR7,518,253字节，SHA256 3f5389eb37cd85da5b20fea18d4e295bbcce02900fd34320d2bf3780c074198d，源码ZIP3,936,868字节；ART v12 JAR811,363字节，SHA256 1eba0006672ba664741ead2d653c01231bc317ae9229d9b12cf9a5928ade7de0，源码ZIP2,841,413字节；两份pin为249/253字节。六资产持续授权新增公开并匿名大小/SHA核验，release110资产、104旧资产ID/大小/更新时间保持，JVM源码ZIP仅内存转发未落本地磁盘。主APK48,891,769字节、SHA256 40a226e409f54070fdab708b2b8b381b46b13d020d8a03e910fab812d8c2a1cb，17DEX/15,669类，体积不变；签名/实现隔离/安装摘要/600组件/400代码缓存核对。6工程/13模型/8偏好、原任务和游戏保持，缓存/非活动同步任务及重复本地/远程复现目录清理，6022无Java进程残留。未提交或推送。

完整迁移仍InProgress。接下来转向原Tree-sitter语言接口及其他编辑器剩余功能审查；生成/依赖/字体与Manifest资源关联等继续保留在任务清单。证据evidence/binary-verification.json、binary-publication.json及同前缀指标/模型/输出/截图。


## 最近完成：多源集状态色与系统预览闭合 v2（2026-11-30）

资源JVM桥在6022扩展color XML传递，选择与覆盖继续由原AGP ResourceMerger/ResourceSet负责，不增合并算法；metadata colorXml=source-set-v1防止旧组件静默丢数据。宿主快照和有界输出接纳color，系统预览实际消费三源集/限定符结果；原可编辑近似预览仍明确提示未解析状态色，不把它误报为完整原inflater。

13项远程组件测试（新3项）通过，实际fat JAR metadata/覆盖/限定符/回执/shutdown和完整源码ZIP新目录离线复现通过，JAR字节一致，依赖仍11组固定原库及对应源码/许可。初次打包编排遇到远程Python3.6不支持text/compresslevel参数，已改兼容参数，组件编译和测试未失败。全部独立JVM工作只在6022，subreaper回收后Java进程为0。

8项直接受影响宿主检查通过；扩展1条真实AGP8.5.2流程224.397秒首次通过：main双根+debug根、原4控件×横竖2配置像素与整体style覆盖保持，另将真实合并输出送入设备AAPT2及v11系统inflater，2配置×2启用状态整图像素与颜色一致，main横屏颜色胜过debug默认值。真实设计器设置@color/ss_state后系统预览确得debug状态色；准备中重建重试、历史/重建/一次编辑器撤销/显式保存及任务清理通过，12份其他资源不变。real_sync_ms=197571包含原生合并/像素/资源APK预检，不能称纯同步耗时。实际15份设备输出（13 XML+Manifest+Java）完整AGP8.6.1/SDK34三根工程6秒构建，未安装额外fixture。

v2 JAR7,517,326字节，SHA256 c77d79064f7b4347a14f523ec42ea0fe051caa2109f768cba2aeeb2b5cd85e76；源码ZIP3,935,952字节、pin249字节已公开并匿名大小/SHA核验，release104资产，101旧资产ID/大小/更新时间保持。源码ZIP仅由6022经内存转发至公开release，未存本地磁盘。主APK仍48,891,769字节，SHA256 d38999de133e011d3ab83abe304ec9efce81b9698a31db95dc9b03893fb7d224，签名/实现隔离/设备摘要和600组件核对。v11 ART不变；6工程/13模型/8偏好、原任务和游戏保持。测试缓存/非活动同步任务、旧本地备份和重复远程复现目录已清理。

下一项已审查原AGP ResourceSet文件资源路径，复用其二进制资源选择；图片边界验证与AAPT2/系统图片解码放在按需ART，避免再写bitmap renderer。尚未开始该新组件实现。完整移植仍InProgress，未提交或推送。证据evidence/resource-color-verification.json、binary-resource-source-audit.json。


## 最近完成：按需系统资源预览 v11（2026-11-30）

设计器新增“系统预览”，显示当前未保存设计稿的独立只读快照。外部ART插件使用设备原生AAPT2 compile/link无DEX、hasCode=false的资源APK，再用公开PackageManager Resources API、独立Theme/Resources/BootClassLoader和系统LayoutInflater构造SDK白名单控件。系统实现负责include、资源ID、平台父主题、状态色及ring/radial/sweep等原生绘制；未复制或重写另一套资源表/inflater。原可编辑预览、草稿和历史保持，资源APK不安装、不写项目或加载项目类。

XML/文件/展开节点/深度有界，构造前拒绝fragment/view class、onClick/inputMethod（含style）、不支持的动画入口、循环/动态include与自定义绘图类；只反射SDK白名单的公开构造器，网格/评分数值额外限界。直接原生AAPT2进程不经shell或项目脚本，60秒/步骤超时，取消中断并回收；关闭和Activity重建清理快照/APK。默认根另存保留资源名，保证当前草稿成为预览根。

2项新宿主边界检查及同类共5项通过；10.369秒设备引擎流程通过，设备AAPT2编译链接3295ms、5001字节资源APK，3配置×2状态严格整图像素、9类拒绝输入及中断检查通过。真实设计器草稿/重建关闭清理/重开/设计器历史/一次编辑器撤销流程首次22.91秒通过，但首截图早于布局绘制；补充正尺寸及idle等待后26.13秒复验通过，最终截图已读取确认原生彩环和未保存文字。没有新增Gradle同步或全量旧回归。

v11插件809,241字节，SHA256 b5cd63c1a616583873e9e84dd39150f46b6503e19375f9745790feb410eeb437；源码ZIP2,839,555字节、pin253字节已公开并匿名逐字节验证，release101资产、98旧资产保持。完整源码ZIP新目录离线SDK重建JAR/ZIP均字节一致；最终包仅补NOTICE，DEX与引擎验收候选完全相同。主APK48,891,769字节、17DEX/15,668类，比上版增1,468字节；已保留数据安装且摘要/600安装/400只读DEX核对，6工程/13模型/8偏好及原任务和游戏保持。测试缓存、旧私有候选/主包备份和重复复现目录已清理。

当前系统预览只接有界XML；单资源根可收color XML，多根沿用AGP v1仍只收values/layout/drawable，未宣称多根状态色已完成；生成/依赖/二进制/字体、合并Manifest/theme及更多API仍待处理。下一项在6022扩展原合并器color传递，验证实际多源集到系统渲染的组合链路。完整AndroidIDE原可编辑inflater/元数据及任务清单其余项目仍InProgress。证据evidence/system-layout-verification.json。


## 最近完成：原 AGP 源集合并器 v1（2026-11-30）

复用sdk-common31.6.1原ResourceMerger/ResourceSet，独立按需Termux JVM服务；无需在6022安装SDK。源集顺序来自已固定AGP模型，每个source set的多根保持同等优先级，重复拒绝，跨源集普通style整体替换、declare-styleable用原联合逻辑；库链接bag规则另行处理。预览以minSdk1保留全部API配置，再由v10 ART插件内原AAPT选择限定符。DTO只传私有有界XML快照，拒绝DTD/路径越界/符号链接，沿用文件/节点/深度限额并将合并values分块；不读取任意项目路径或运行项目类。NativeLanguageClient复用既有进程组/取消/RPC/模型/草稿回执，tmp位于该任务目录，重建取消不留孤立快照。

10项新远程组件检查、实际fat JAR协议与完整对应源码ZIP新目录离线复现通过；裁掉无关设备/分析/加密传递库，11组运行库及其对应源码/许可摘要固定。源码实现/编译/测试/复现在6022，本地只消费验证JAR并做SDK宿主适配；工作区只存审查源码/锁/许可，完整JVM源码ZIP留远程/公开release。

6项新宿主及4项直接受影响限定符检查通过。1条264.717秒设备流程首次通过：真实AGP8.5.2同步导出main双根+debug根，横竖2配置×4控件的原生几何/严格像素、跨根共享资源、style不错误继承main字号、限定符main胜过debug默认值；准备中重建后重试、属性/历史/重建/一次编辑器撤销与显式保存通过，9份资源未改写，JVM任务目录清理。metrics.real_sync_ms在原生预检结束时采样，包含同步和原生预检，不能当作纯同步耗时。设备实际12份输出（10 XML+Manifest+Java）完整AGP8.6.1/SDK34三资源根工程8秒构建，未额外安装fixture。

JAR7,517,284字节，SHA256 e9bf20d7329b8faa73e92bd1e8537060a0d3666d599b32703261fe8c7940b95c；源码ZIP3,934,359字节、pin249字节已公开并匿名逐字节验证，release98资产，95旧资产ID/大小/时间保持。主APK48,890,301字节、17DEX/15,658类，比v10增2,919字节；核心流程验收后仅调整准备阶段提示，重建/签名/保留数据安装通过，未再同步。APK更新清空代码缓存后，单条5.308秒v10真实公开下载/只读ART加载通过，400代码缓存重建；新JVM安装600并摘要一致。6工程/13模型/8偏好、原任务状态和游戏保持。

范围只覆盖项目内当前模块已选源码集，当前目录Manifest主题仍未合并；生成/依赖/框架/二进制资源、外部资源根、多模块共享布局归属与完整原inflater仍待完成。下一步SDK原型验证资源APK与系统inflater，尽量复用系统开源渲染实现。证据evidence/resource-source-sets-verification.json及同前缀模型/日志/输出/像素截图。


## 最近完成：原切换容器 adapter v10（2026-11-30）

编入原ViewAnimator/ViewSwitcher/TextSwitcher/ImageSwitcher/ViewFlipper五份adapter，共53份上游源/32个adapter，原handler负责SDK animateFirstView、measureAllChildren和autoStart/flipInterval。宿主只做固定SDK构造委派及子项准入：switcher最多两个直接孩子、文字/图像类型，include按现有展开后实际控件校验。已有非法结构保留XML并提示；flipInterval限定100..60000ms，资源动画/项目ViewFactory未接入。自动翻页使用SDK自身attach/detach生命周期，不增定时器。

4项新宿主1.808秒、2条新设备流程21.956秒首次通过；五容器×两个显示项的子树几何/可见性/严格像素一致，三类坏树/六类坏属性拒绝；实际界面autoStart翻页、旧预览移除后连续700ms未再切换，以及属性历史/重建/一次编辑器撤销/显式保存通过。实际4份输出XML完整AGP8.6.1/SDK34工程6秒构建，未额外安装fixture。源码ZIP新目录离线SDK重建JAR/ZIP均一致。截图已查看。

插件803,127字节，SHA256 cdc88492d8462339780a92c69406d8a6bc75737d66e659d7312334cfc5ab1f74；源码ZIP2,832,738字节、配置253字节已公开新增并匿名逐字节验证，release95资产，92旧资产ID/大小/时间保持。主APK仍48,887,382字节、17DEX/15,654类，安装摘要/签名/实现隔离/0400代码缓存和6工程/13模型/8偏好通过，游戏保持。6022在线/约54GiB空间正常，无本地JVM组件/容器/新AVD/提交推送；继续原AGP资源合并器最小验证，SDK相关任务本地。


## 最近完成：原输入与图像 adapter v9（2026-11-30）

新增编译七份固定原EditText/AutoCompleteTextView/MultiAutoCompleteTextView/CheckedTextView/ImageView/ImageButton/Space adapter，共48份上游源/27个adapter。接入自动完成提示、正数阈值和三种标准下拉尺寸，CheckedTextView勾选/图标快照、图像基线/裁剪/最大尺寸、字面颜色tint/mode与@null清除。输入预览禁焦点和独立View状态，保留SDK输入/图像按钮默认padding；不绑定项目Adapter/Tokenizer、不加载项目代码。SDK XML构造器阈值0保留0，公开setter却变1，原adapter因此只暴露1..1000并提示0；原XML保留，无私有反射。状态色XML、资源ID/dropDownAnchor等仍待接入。

3项新宿主1.920秒通过；2条新设备流程22.447秒通过，7类控件原生属性/几何，6类×2勾选状态严格逐像素、13类坏输入、tint清除与真实界面阈值/tint编辑/历史/Activity重建/一次编辑器撤销和显式保存。实际保存4份XML完整AGP8.6.1/SDK34工程7秒构建。源码ZIP新目录离线SDK复现JAR/ZIP均一致；修复复现脚本在macOS /var与/private/var别名下的相对路径处理，不影响已测试载荷。

插件802,407字节，SHA256 7dfda9c8e4944801c08efe88ea956a6f011f0ef95e2542b6090cf5f70dc3e3fa；源码ZIP2,826,208字节、配置251字节已持续授权新增公开，匿名逐字节验证，release92资产且89旧资产ID/大小/更新时间保持。主APK仍48,887,382字节（比v8不变），已保留数据安装；6工程/13模型/8偏好及游戏保持。截图已查看。未重复旧全量回归或生产下载UI。完整移植仍InProgress，接下来补齐原ViewAnimator/ViewSwitcher/TextSwitcher/ImageSwitcher/ViewFlipper容器及原生子项约束。证据evidence/layout-input-image-verification.json。

---

## 最近完成：原文本、选择和评分控件 adapter（2026-11-30）

6022再检查Linux及约54GiB空间正常；本轮仍为本地SDK/ART工作，未启动容器/AVD或本地独立JVM构建。新增编译TextView、Button、CompoundButton、CheckBox、RadioButton、Switch、ToggleButton、RadioGroup、ProgressBar、AbsSeekBar、SeekBar、RatingBar的原源码，保持原handler继承/分发。原lineHeight把像素值当行数，改用API28+ setLineHeight并补标准lines；原私有mDisabledAlpha反射路径删除且不暴露。评分先设置步长再量化rating、开关标签先于checked，复用SDK构造语义。

3项新宿主1.699秒通过。UI首轮通过，实际评分1.25→2.75与Toggle标签ENABLED→ACTIVE、撤销重做/重建/一次编辑器撤销/显式保存完成。原生首轮七控件/子树几何、文字属性和逐像素已通过，随后发现程序化RadioGroup检查checked时子项尚无ID；宿主在加入前生成预览ID，最终原生专项2.616秒通过（含13类坏值、行高与评分/标签顺序、选中节点登记）。未重复已过UI、旧全量或下载UI。保存布局/Manifest两份XML完整AGP8.6.1/SDK34工程6秒构建，截图已查看。

源码ZIP离线复现JAR/ZIP均相同；JAR674,439字节（SHA256 0b93d010b4e293cf94db4c4ebf15c58c4e895cb4082e2709f1f0cef6c261c512）、源码ZIP690,906字节、配置251字节已新增公开发布并匿名逐字节验证。原80资产保持。最终主APK17份DEX/15,650类，组件隔离/签名/安装摘要和0400代码缓存通过，用户数据摘要保持；只清理本轮导出的临时副本、未使用候选和复现临时目录，保留公开安装及交付原件，未提交/推送或操作X11子模块。

状态色/绘图tint、RadioGroup checkedButton资源ID、完整原inflater/资源/项目接口、其他控件、限定符/依赖/框架资源与全局剩余任务仍待完成。下一阶段审计现有远程构建XML JAR的ConfigDescription/ResTableConfig，考虑把已验证类经SDK D8转成独立ART依赖；不在本地重新编译独立JVM组件。

---

## 最近完成：原 adapter 运行子集与 GridLayout（2026-11-30）

6022经密码认证、Linux/Corretto17和约54GiB可用空间检查通过；SDK/ART工作本地完成，无独立JVM组件本地构建、容器启动或新AVD。固定原8个adapter与IViewAdapter注册/dispatch、AttributeHandlerScope、view枚举解析：去掉原项目ViewImpl/UiWidget资源元数据，以固定SDK注册表及共享WidgetPlugin ABI替代；原handler与SDK setter实际运行，不宣称完整xml-inflater模块已移植。既有主题/资源快照传已解析字面值，仅尺寸/重力使用小型回调。Kotlin stdlib1.9.24放外部载荷，其对应源码及Apache许可完整收录。

原生对照修正上游minWidth/minHeight互换、fillViewport拼写、animateLayoutChanges=false忽略，以及translation/pivot误按无单位浮点解析。最小尺寸使用SDK像素尺寸规则，包括0.1px至少1px；变换保留有符号float。GridLayout使用SDK自动行列布局并支持行列数/方向/默认边距/对齐/顺序，超容量只提示且原XML不变；显式孩子行列/span/权重尚未支持。

3项新宿主最终1.647秒通过；两条新设备流程18.725秒通过，包含六控件及子树几何、属性和严格像素、13类坏输入、无项目类加载、动画true/false、容量提示与XML不变，以及真实UI插件启用/属性/撤销重做/重建/一次编辑器撤销和显式保存。保存布局和未改写Manifest两份XML进入完整AGP8.6.1/SDK34工程，6秒产出APK。初次失败日志保留：先发现单位解析的真实上游问题；随后原生测试Context未启RTL、UI fixture引用未支持框架主题造成不可比条件，已仅修正测试条件后通过。未跑旧全量回归，下载器未变，因此沿用既有生产设备下载证明；本轮新资产匿名逐字节与SHA核验通过，不声称重跑设备无缓存下载。

v6 JAR660,525字节、源码ZIP672,964字节、配置251字节已新增公开发布；JAR SHA256 96838648d120bbf176692cda234dae7402372a7fd0d6ad7007d46a755b043355。从仅包含交付源码ZIP的新目录离线SDK重建，JAR/源码ZIP摘要均一致。原77个release资产ID/大小/更新时间未变。宿主17份DEX/15,650类，组件/API边界及签名校验通过；用户数据摘要保持，不提交/推送，7个脏X11子模块未操作。下一批原TextView/选择/RatingBar等adapter已开始只读审计，继续使用相同插件通路。


---

## 最近完成：级别绘图与原生进度控件（2026-11-30）

6022密码认证/Linux/Corretto17与56,468,400KiB空间检查通过；本轮SDK/ART插件工作本地执行，无独立JVM组件构建、容器或新AVD。固定原ClipDrawableParser/ScaleDrawableParser字节、模块tree与Git blob，编入外部插件v5：共18份上游源、7份Kotlin，无Kotlin runtime。编译副本补组合clip flag、SDK枚举/百分比桥接及原LayerListParser的3个标准Android进度层ID/nest与stack模式；绘制/级别更新完全由Android ClipDrawable/ScaleDrawable/LayerDrawable实现。

宿主增加SDK ProgressBar/SeekBar与小型属性桥接、palette/属性建议/绘图及系统样式选择。支持范围/主次进度/确定与不定模式、绘图引用、字面颜色tint与常见模式、min/max尺寸、thumb/tickMark/offset/splitTrack；11个公开系统命名样式及本地样式继承可投影到真实SDK构造器，不代表通用框架/依赖主题已接入。原ProgressBarAdapter/AbsSeekBarAdapter只作API审计，未宣称编译；后续转向完整原adapter插件通路。

新增5项宿主最终2.008秒通过；直接受影响10项样式检查首次0.426秒通过，不跑旧全量回归。设备首轮25.684秒在SeekBar逻辑padding失败：系统样式paddingStart/End覆盖XML物理padding。核对Android15 AOSP View构造/resolvePadding/setPaddingRelative后补齐新控件相对padding，并核对minWidth/minHeight同时作用于View和ProgressBar；修复后的中间流程30.696秒通过，最终含两个最小尺寸getter的同一流程27.459秒通过。6控件范围/模式/固有配置/几何一致，4确定控件×4级别整控件像素严格一致，静态不定绘图、RTL scale gravity、标准层ID、thumb/tick/offset、10类拒绝、撤销重做/界面重建/一次编辑器撤销和显式保存通过。新控制源码、样式、Manifest保持原引用，仅布局progress由74编辑为128。

实际9份输出XML与原Manifest经完整AGP8.6.1/SDK34工程6秒构建，Activity引用输出布局；未安装额外fixture。最后一次UI输出与已编译9份XML逐字节相同。插件49,749字节、SHA256 5a8987470273fb60bfc1a6022501727612774c5dc55a20b5d4690384db087da2；源码ZIP77,657字节、SHA256 773b48b19f9edda64e4c7d182f2ec31b6ac6cafb6df3fa5270819f44571155ec；配置250字节。最终源码ZIP离线重建JAR与ZIP摘要一致，最终UI使用交付载荷。三资产按持续授权新增公开，匿名逐字节核验，74个旧资产ID/大小/更新时间未变，release共77。设备无私有候选/安装/代码缓存的生产HTTPS下载、SHA/0400 DEX及渲染3.931秒通过。

最终宿主48,886,190字节（减少36），17份DEX/15,646类（增加4类SDK桥接/合成类），实现/载荷隔离与签名通过，已保留数据安装并核对设备SHA。5工程/13模型/8偏好保持，游戏工程与数据保留；精确清理本轮已替代私有候选、下载及导出，旧公开插件保留。未提交或推送。完整inflater仍未接入：固定模块依赖AppCompat/Kotlin/utilcode、annotations/core.common/core.projects/core.resources/xml.aaptcompiler/xml.utils及KSP注册表；ViewAdapter依赖IViewAdapter/AttributeHandlerScope/IView/INamespace及解析接口，需整体插件桥接审计，不能靠只复制源码宣称已移植。证据evidence/layout-progress-verification.json与同前缀来源/复现/源码DEX身份/主包/宿主及设备/输出/公开下载/状态保留；下一步依赖审计见evidence/inflater-adapter-dependency-audit.json。

---

## 最近完成：内联组合绘图与v4公开交付（2026-11-30）

6022密码认证/Linux/Corretto17检查通过，可用56,468,636KiB。本轮仅SDK/ART插件工作，无独立JVM构建或本地容器。selector/layer-list的item与inset内联孩子在渲染副本中分配本次解析私有引用，仍由同样16份固定上游源和Android原生Drawable组装；支持内联shape/vector/组合与磁盘引用混用。拒绝多子节点/引用与内联冲突、未知类型/命名空间/容量深度；名称与项目资源重名时独立分配，不覆盖用户资源或原XML。

首轮原生对照发现VectorMaster对非正方形层边界使用居中等比缩放，已在编译副本改为双轴viewport缩放。核对Android15 AOSP VectorDrawable::Tree::updateBitmapCache的独立scaleX/scaleY与位图缓存来源。最终新设备流程13.419秒通过：4绘图实例×4状态，shape像素/固有尺寸/padding/布局几何严格一致；嵌套vector缓存/直接路径仅16个跨状态像素样本存在最大1级RGB取整差，alpha完全一致，单独计量而非声称逐字节像素全等。16类拒绝、私有名称冲突、控件主题/独立实例、撤销重做/界面重建/一次编辑器撤销及显式保存通过。非等比/组变换描边仍未验收。

保留首轮几何差异、严格像素量化差与一次测试方法前启动ANR记录。系统ApplicationExitInfo确认是APK替换后failed-to-complete-startup；停止并发本地编译、不再重装后进入用例。未重建AVD/清数据，不跑旧全量回归；相关7项宿主沿用v3已通过结果。实际保存9份XML与原Manifest经完整AGP8.6.1/SDK34工程7秒构建，Activity引用实际输出布局。

最终源码ZIP独立离线复现JAR及ZIP，摘要相同；最后仅更正NOTICE/README描边范围，交付DEX与原生测试载荷SHA相同（22b4e147ae93a833cfc4ff924866097c3ab32b90a116eb2494ae8a3bdcb4bea4）。插件47,136字节、SHA256 0f074e8daddcece837ea233a33b185055bbe6bd88f5d8d95089baffe67171d2b；源码ZIP72,732字节、SHA256 85b1f19737810d1d1b762902102f43a1802ed24075661d91da60243d843a18b7；配置250字节。按持续授权新增公开，匿名逐字节核验，release71→74，不覆盖旧资产。

最终pin对应宿主签名/组件隔离通过，48,886,226字节不增大，已保留数据安装并核对设备SHA；生产下载检查无私有候选/安装/代码缓存，2.625秒通过真实HTTPS、摘要、0400外部DEX和组合渲染。5工程/13模型/8偏好保持，游戏工程与存档保留；精确清理本轮失败私有候选、导出及下载副本，所有旧公开插件保留。clip/scale、ProgressBar/SeekBar固定源码仅完成下一步审计，尚未接入；其他资源/描边/完整设计器和全部AndroidIDE移植继续InProgress。证据evidence/layout-inline-verification.json及同前缀日志、复现、AOSP引用、DEX一致性、截图、输出ZIP、公开下载与数据保留记录。

---

## 最近完成：原组合绘图解析器与公开插件v3（2026-11-30）

固定上游StateListParser/LayerListParser/InsetDrawableParser三份原字节与Git blob/SHA，实际编入按需DEX插件，连同既有13份共16份上游源。移除编译副本框架/日志依赖，保留StateListDrawable/LayerDrawable/InsetDrawable原生组装，层叠与inset按原生XML像素偏移截断；Java标量/引用桥接避免Kotlin运行时，5份Kotlin类字节码无runtime代码调用。

宿主按每控件自身主题生成只读可达绘图图，解析所有引用子XML的主题/标量，最多32文件/512KiB/单份64KiB/深度8；拒绝循环/缺失，插件最多64次展开，不缓存Drawable实例。支持selector引用项、正负状态/顺序，layer-list引用层及四边inset、inset包装。内联子绘图、layer ID/重力/尺寸、相对/负/百分比inset、constantSize/variablePadding/淡入淡出明确拒绝。共享ABI仅增默认map方法，旧vector/shape方法及协议1保持；实现和载荷不进入宿主。设计器长说明缩为实际操作提示。

7项宿主测试通过；1条新增设备流程首次8.186秒通过，4个绘图实例×4状态同源AAPT原生像素/固有尺寸/padding/几何一致，主题隔离/子实例独立/12类拒绝/历史重建/一次编辑器撤销与保存通过。实际保存9份XML（Manifest未改写）完整AGP8.6.1/SDK34工程6秒生成APK，未安装额外fixture。原生资源初次AAPT检查发现测试把literal color写到reference-only drawable属性，已改为@color引用；未因此修改产品解析逻辑。

从源码ZIP离线复现JAR与源码ZIP，SHA均一致。插件45,454字节、SHA256 e2341656e410fee671ccac1eb74bf7a81e372109fc3a66a8b6dece6196cddbc6；源码ZIP70,273字节、SHA256 77fb7ee5847e6e0f72dc451b923c9136ecc5a0196b6be3b78112c14263247c8d；配置250字节。三资产按持续授权新增到ide-components，匿名逐字节/SHA通过，release68→71资产，旧版本均保留。

设备暂存本轮私有安装及代码缓存且无下载候选，生产HTTPS下载/摘要/只读DEX/组合渲染3.703秒通过。首次尝试在测试方法前发生startup ANR，日志显示新游戏前台SwiftShader仍占CPU；仅停新游戏后重试成功，未停止用户Termux会话或清数据。最终宿主48,886,226字节（减少976）、SHA256 7b554a7fc8042dd0e33e2621ce3fbfe79070e832429ed0647d8c7ae6b0e086a9，17份DEX/15,642类，边界与签名通过，保留数据安装。5个工程/13份模型/8份偏好保持，7个脏X11子模块未改；无独立JVM组件构建、容器/新AVD、提交或推送。证据evidence/layout-composite-verification.json及同前缀来源/复现/测试/公开下载/像素截图/输出构建。完整移植继续InProgress。

---

## 最近完成：原 shape 解析器接入外部绘图插件（2026-11-30）

6022既有密码认证成功，Linux/Corretto17.0.10+7及56,377,028KiB可用空间检查通过。本轮只进行需要Android SDK的本地宿主/ART插件构建和现有模拟器验证，无独立JVM组件构建、Docker/VM/AVD启动或7022备用。

审计固定AndroidIDE xml-inflater的DrawableParserFactory、IDrawableParser及ShapeDrawableParser；两份原Kotlin文件按Git blob和SHA验证后保留原字节，加入现有11个VectorMaster文件的编译清单。真实编译13个上游源文件。编译副本将AbstractParser资源框架依赖替换为显式SDK字面值桥接；保留原protected构造器，通过Java同包入口调用。不新增shape绘图算法，使用原解析器和Android GradientDrawable。

支持矩形/椭圆、solid、常规/分角corners、实/虚stroke、size、Android10+padding及两/三色linear gradient。按Android15 AOSP核对并修正上游颜色数组长度、centerY默认值/三色停靠点、圆角回退及底角顺序、dash浮点尺寸和padding像素偏移。首轮设备对照发现XML圆角使用getDimensionPixelSize，不能直接采用浮点setter；已恢复该原生取整后通过。圆角/size/stroke宽度按像素尺寸取整、dash保留float、padding取偏移；非默认三色停靠点限API29+，ring/radial/sweep/level/tint/selector及未知内容明确拒绝。

宿主增加context-aware drawable默认方法，保留vector方法及传输协议1，组件版本2区分载荷；旧vector测试负例更新为尚不支持的selector。背景先读取drawable默认padding，再由XML通用/分边padding覆盖，避免新shape覆盖显式XML值。Kotlin1.9.24工具仅使用已有SHA锁定缓存，删除无用companion、改写等价比较/also表达式并关闭隐式断言，javap验证两份Kotlin类没有Kotlin runtime代码调用；插件和宿主均不新增Kotlin runtime。

5项直接相关SDK宿主测试通过；新增1条设备流程最终8.897秒通过：6个shape及1个vector与同源AAPT原生资源逐像素一致，含非对称/小数输入圆角、两/三色渐变、ARGB缩写、虚线、固有尺寸、父背景padding与XML覆盖、控件主题、14类不支持输入拒绝；编辑/撤销重做/Activity重建/一次编辑器撤销及保存保持引用，资源与Manifest未改写。初次圆角失败日志保留，不跑旧全量回归。截图已查看：圆角、渐变、椭圆、虚线和vector显示，状态无遗漏提示。

设备实际保存的含原Manifest在内10份XML经AGP8.6.1/SDK34最小完整工程7秒完成APK构建，未安装额外fixture应用。从仅含24文件的源码ZIP离线复现JAR及源码ZIP，SHA均一致，无依赖下载。v2插件41,280字节、SHA256 fa1234a86435e4587aec3f7c79a73b90fbc45c1249e4074a339dd3fd649e919b；源码ZIP61,740字节、SHA256 f4ff3e41a98d4b4b2c8954acbd83fd238b793f55fea16e524fbff6836c6dfd76；配置250字节。候选位于build/ide-plugins/designer-drawables-v2/delivery，旧v1原件未覆盖。

最终主APK48,887,202字节（仅增加16字节），SHA256 618707d3e2f28a5b05f7edc865acf9be9ed9d00e2c9693615da1502c05e923ec，17份DEX/15,642类；实现类/载荷隔离及签名通过，已保留数据安装并核对设备摘要。原工程目录、12份模型与全部偏好摘要保持，7个脏X11子模块未操作；只清理本轮失败探针/重复候选、测试项目/导出/指标/截图，保留已校验v2安装及0400代码缓存供当前设备使用，也保留原v1安装/交付原件。未提交或推送。

只读核对目标release仍有59资产，v2三个新名称无重名，未上传；源码公开授权未作扩大解释，本轮不重复请求旧v1授权。宿主pin已指向v2私有候选，其他设备首次公开下载仍不可用；v1/v2及Java v14/LogSender未获其对应公开授权的状态保持。完整移植仍InProgress，其他绘图类型、限定符/依赖/框架资源、完整原inflater/设计器及其余移植任务继续待完成。证据：evidence/layout-shape-verification.json、layout-shape-provenance.json、layout-shape-host-tests.xml、layout-shape-device.log、layout-shape-reproduction.json。

---

## 上一阶段：设计器按需矢量绘图接入（2026-11-30）

6022经已有密码认证，Linux/Corretto17.0.10+7及56,376,380KiB可用空间检查通过。本轮继续使用本地SDK处理Android宿主与ART插件，没有独立JVM组件构建、新容器/AVD或7022回退。

默认res/drawable XML纳入已有只读快照：每类32文件、单文件64KiB、总量512KiB，拒绝目录/文件链接、非法UTF-8及超限内容。沿用已有有界XML和主题解析，在渲染副本解析vector内部@color/@dimen/?attr；使用控件自身环境而非LayoutParams父环境，include/merge保留上下文。ImageView.src、View背景、@null、绘图/颜色资源选择、scaleType和adjustViewBounds接入；未另写路径解析或绘图算法，仍由固定上游VectorMaster插件绘制。不支持的shape等保留原XML并提示。

新增“启用矢量预览”入口，仅在引用可识别vector且插件未就绪时出现，用户点击才在后台调用既有下载/校验/加载链路，可取消；关闭/Activity重建会取消当前准备，完成结果不回写销毁界面，已就绪无Context插件随设计器草稿保留。普通文字布局不准备插件。主包只增加接口适配、pin和许可/NOTICE，没有嵌入插件引擎或可选载荷。

4项新SDK宿主测试通过，首轮发现adjustViewBounds(true)会重置scaleType，已按原生Inflater顺序先设置adjust再设置显式scale。新增1条设备流程首次10.528秒通过：先不安装插件，点击启用后通过生产prepare链消费已校验私有候选缓存；5个ImageView/背景实例与同源AAPT原生资源逐像素一致，主题/标量引用、include/merge、ImageView缩放属性、实例不共享、shape提示、@null资源选择、属性编辑/撤销重做/重建、一次编辑器撤销重做和显式保存通过，资源与Manifest未改写。未跑旧全量回归，也未验证未发布URL的真实首次网络下载/进行中网络取消。

设备实际保存的main布局、merge布局、values、vector、shape及Manifest共6份XML进入AGP8.6.1/SDK34最小完整工程，7秒完成APK构建，Manifest原样使用；未安装额外fixture应用。截图已查看，蓝/红vector及选中轮廓正常，不支持shape使用占位并提示。对应插件、源码ZIP和配置已备妥；从只含18文件的源码ZIP离线重建，JAR及再次生成的源码ZIP SHA均一致。

主APK48,887,186字节（增加2,526字节），SHA256 e422f077af1f45c55b12b8b06d2964358d1a703a038bdb64218cc4608a946c93；17份DEX、15,641类，插件实现/载荷隔离检查及签名通过，已保留数据安装且设备摘要一致。测试APK最后仅调整旧隔离测试为跳过并保留已安装插件，避免后续测试清理用户插件，未改已通过的产品或UI流程。原工程目录、12份模型和全部偏好摘要保持；临时工程/导出/指标/截图及重复下载缓存清理，保留SHA匹配的候选插件安装与0400代码缓存供当前设备使用。7个X11脏子模块未操作，未提交/推送。

绘图插件JAR35,065字节，SHA256 f9dbdab3e1a1ad1290f832c690f257530a5c98e1abdfe2f713a4a1d520afd9cc；源码ZIP50,097字节，SHA256 47adf55d498b695dd4129f14133067a80727e89cc99bdaf68374291ab955795b；配置250字节。只读核对jiaxinchen-max/termux-app-packages的ide-components release，现有59个资产与本组三个名称无冲突，尚未上传。本组三资产含源码公开，待本组授权，既有其他资产授权不作扩大解释。宿主pin指向此候选，当前设备可用私有缓存，其他设备首次公开下载仍不可用；Java v14/LogSender六资产待授权状态保持。

完整移植继续InProgress：其他绘图类型、tint/clip-path/autoMirrored、更完整vector数值/尺寸、限定符/变体/依赖/框架资源、自定义控件、完整原inflater，以及其余Java/XML/编辑器功能仍待完成。详见evidence/layout-vector-verification.json、layout-vector-host-tests.xml、layout-vector-device.log、layout-vector-reproduction.json及layout-vector-release-preflight.json。

---

## 上一阶段：IDE 插件边界与首个独立绘图载荷（2026-11-29）

按最新要求将可选IDE引擎/大资源优先按需插件化，写入AGENTS.md及docs/development/ide-plugins.md。6022经已有密码认证，Linux/Corretto17.0.10+7检查通过，可用56,376,532KiB；本轮只进行需要Android SDK的本地ART插件/宿主工作，没有构建独立JVM组件、启动容器/AVD或使用7022备用。

固定AndroidIDE 77ee1a315f34b9ed74a9da94f94a0dc276f72ff6的11个VectorMaster源码文件，保留原字节及GPL许可证SHA。真实编译这些源码，编译副本仅删除注解依赖/未用FileIOUtils便利方法、将两条SLF4J警告桥接Android Log；路径和绘图算法未改。独立D8载荷35,052字节、14类，SHA256 7bad2d82dda0bcb6b9f3459544570d1081f1697e4ef53c6a8ab230a8f7172a09；不作为宿主Gradle运行时依赖，不嵌入主APK。

宿主新增DrawablePlugin ABI及IdeDrawablePlugins加载器，复用既有组件下载/任务/取消/私有安装及大小/SHA/Manifest协议校验。仅接受有界单DEX插件；私有代码缓存先打开描述符、设只读、写入同步并复核，再通过父委托DexClassLoader加载，拒绝宿主误嵌入的实现类。补充release ABI keep规则，未额外构建release APK。打包检查拦截插件实现类、IDE assets内JAR/APK/AAR/ZIP/DEX与改名载荷，4类负向检查通过。

仅新增1条专项设备测试，最终0.127秒通过：同源XML既由AAPT编译给原生VectorDrawable，也作为原文输入插件，矩形/平移group/evenOdd三份48×48位图逐像素一致；9类不支持输入明确拒绝。共享API类身份、真实外部DEX/只读权限、离线复用、安装损坏修复、取消、普通JVM JAR拒载和SHA破坏通过。前两轮分别修正测试原生对照必须使用编译资源，以及适配器尾部IGNORABLE_WHITESPACE事件；未跑旧全量回归。

主APK48,884,660字节（相对前版文件大小增量0），SHA256 852a95cb0286affa58e321eef0afd623c493ec0ca56111141a78baef084bfb4a，17份DEX、15,633类（只增加API与加载器2类）。测试APK1,215,908字节、SHA256见证据；签名与原证书一致，两包保留数据安装且主包设备摘要一致。专项插件安装/下载/代码缓存和指标已清理，原工程目录、12份模型及全部偏好摘要保持不变；本地约62GiB可用。原源码和7个脏X11子模块未操作，未提交/推送或公开发布。

本轮完成的是插件基础和固定字面vector子集，不是设计器绘图功能交付。尚无生产pin，生成的URL未发布；设计器drawable资源快照、主题引用与下载交互仍待接入。现有编辑器/设计器交互UI仍在宿主，后续按依赖和体积逐步拆分。完整移植保持InProgress；Java v14/LogSender六资产待本组公开授权状态不变。详见evidence/drawable-plugin-verification.json。

---

## 上一阶段：父容器主题布局参数（2026-11-29）

6022既有控制连接可用，Linux/Corretto17.0.10+7与约54GiB空间正常。按最新授权仅进行本地SDK宿主实现/编译/测试/装机；无独立组件构建、新VM/容器/AVD或7022回退。

将每个渲染节点的widget属性与layout参数分开投影：控件属性沿用自身Inflater覆盖，layout_*按XML>显式style>父主题直接参数解析，不使用textViewStyle等widget默认style。style=?attr在控件与父上下文中分别解析，允许body采用After样式而布局仍来自Before。include的双尺寸完整覆盖与根参数回退均使用真实父容器环境，未解析尺寸也整组回退；merge展开保留独立Inflater环境与真实父环境。嵌套容器创建后成为其子节点的参数上下文。Relative规则读取父环境的锚点，ID投影保留控件环境解析结果。支持的尺寸按sp/dp/px分别换算、正尺寸至少1px并按XML取整，布局枚举整数与integer像素资源按已支持形式解析。

7项新测试与17项直接相关测试首次通过，不跑旧全量回归。更正旧include主题测试fixture：此前把根尺寸/边距放在textViewStyle中，不符合原生LayoutParams读取规则；现在放入根XML，保留该测试对主题覆盖和include参数替换的断言，并另用72dp父默认与777dp widget默认对照验证两者不同来源。

首轮APK流程20秒在测试布局的View Binding代码生成失败：android:id=?attr无法生成静态绑定字段。对本轮仅供原生Inflater对照的布局增加标准tools:viewBindingIgnore，不改产品绑定策略；随后主包/测试包17秒组装通过。签名、arm64、17份DEX/组件边界及设备SHA核对。新增1条设备流程首次8.538秒通过，同一XML编译给原生LayoutInflater并作为项目文本打开，逐层比较17个视图的宽/高/左/上、LP尺寸及四边距、左内边距、文本/颜色；覆盖显式子主题、动态style、include覆盖/单尺寸/未解析尺寸回退、merge、嵌套LinearLayout、Frame重力、Relative锚点/控件ID、父主题默认参数与被忽略的widget布局默认。随后通过参数编辑、设计器撤销重做、重建、一次编辑器撤销重做与保存；资源和Manifest原字节不变，无Gradle同步。

设备实际保存main.xml和原panel/merge/styles/Manifest五份XML在AGP8.6.1/SDK34最小完整工程7秒完成资源/Java/DEX/APK构建，Manifest未改写，未安装额外fixture应用。截图已读取确认宽度编辑、不同主题面板、Frame/Relative定位及来源caption。固定尺寸样例有文本裁切；有意缺失的include属性触发提示并正确回退，tools元数据保留并提示未用于渲染。

最终主APK48,884,660字节，SHA256 981a899c6a61ae114e27a8c5af6724fd57085941d718e36c8449d2b3d56d7955；测试APK1,215,179字节，SHA256 735589b2487526ba33e80339819311e21d034e51eb1eed96b287b8f51c7c666c。原4工程、12模型、两份偏好摘要及7个脏X11子模块保持，测试工程/缓存精确清理，无Termux原生java进程，本地约61.69GiB可用。未下载旧APK、未公开发布、未提交或推送。

完整移植仍InProgress。父上下文参数只覆盖当前白名单/已支持属性，负边距、其余类型/容器/RTL/API兼容仍待扩展；外部/Material主题、合并/变体Manifest/资源关联、布局归属、其余控件/资源/字体/状态色/自定义控件仍未完整。Java v14/LogSender六资产仍等待本组公开授权。完整证据：evidence/layout-params-theme-verification.json。

---

## 上一阶段：style 提供 android:theme（2026-11-29）

6022经已有授权密码认证，Linux/Corretto17.0.10+7及约54GiB空闲正常。SDK宿主实现、测试、APK和设备验收继续在本地完成；无独立组件编译、新VM/容器/AVD或7022回退。

新增style提供的android:theme，支持父style继承及?attr间接引用。按原生Inflater顺序，在继承上下文中从XML显式theme（含阻断style覆盖的@null）、显式style、继承主题中的android:theme选择覆盖，随后用新环境解析控件style/default/textAppearance。主题只选择一次：覆盖可改变style=?attr的最终style，但新style的theme不再次触发覆盖，避免循环套用与兄弟串色。原style缓存保持原始items与相对父链深度，不缓存主题解析结果。

include经XML/style选择的覆盖抑制引用根自己的Inflater覆盖，merge子节点继承include主题；根只准备一次，整组layout参数覆盖后不重新带回根style边距。默认widget style和textAppearance的android:theme不创建Context，与原生白名单控件行为一致；merge wrapper style的非主题参数及textAppearance内theme仍提示忽略。仅修改渲染副本，原XML/style/theme引用、暂存历史和单次编辑器撤销保持。

7项新增style主题用例和16项相关主题/include用例首次通过，未跑旧全量回归。主包与测试包24秒组装通过，签名/arm64/17份DEX/组件边界和设备SHA核对。新增1条设备流程首次9.442秒通过：同一XML既编译给原生LayoutInflater又作为项目原文交给设计器，对照9个原生TextView的颜色/文本和3组include/merge宽度/左边距；覆盖style继承子树、XML优先、@null、主题只选一次而style重新解析、include根抑制、merge传递及默认widget/textAppearance不创建主题上下文。随后验证style选择、设计器撤销重做、跨重建、一次编辑器撤销重做与显式保存，资源/Manifest原字节未变，无Gradle同步。截图已读取确认编辑后绿色子树、蓝/绿include、红色@null/忽略项和来源caption。

设备实际保存main.xml和原panel/merge/styles/Manifest五份XML进入AGP8.6.1/SDK34最小完整工程，7秒完成资源/Java/DEX/APK构建；Manifest原样使用，未安装额外fixture应用。原生对照中的layout参数均为字面dp，不把该样例扩展为父容器上下文?attr布局参数已完整兼容，也不宣称AppCompat/Material或外部主题引擎完成。

最终主APK48,884,660字节，SHA256 9a0fa85b8c3f2ef879b8523b1fb761adce02e4b294f1be5a1858680458fe2731；测试APK1,210,085字节，SHA256 9821e0f8ab94935ceddc318783d0e0683d7be2860c025edd48a03b83bd8ae168。原4工程、12模型、两份偏好摘要和7个脏X11子模块保持，测试工程/缓存精确清理，无Termux原生java进程，本地约61.81GiB可用。未下载旧APK、未公开发布、未提交或推送。

完整移植仍InProgress。待补合并/变体Manifest与资源关联、实际布局归属、外部及AppCompat/Material主题、完整父上下文布局参数、其余控件/资源/字体/状态色/自定义控件及更广兼容；Java v14/LogSender六资产仍等待本组公开授权。完整证据：evidence/layout-style-theme-verification.json。

---

## 上一阶段：Manifest 主题来源与默认预览（2026-11-29）

6022重新认证成功，Linux/Corretto17.0.10+7与约54GiB空闲正常。此前两次使用BatchMode，仅验证非交互认证，未尝试用户已提供的密码；本次以已有授权密码登录并建立控制连接，没有绕过主机密钥校验。后续SDK宿主实现、测试、APK和设备验收均在本地执行，无独立组件构建、新VM/容器/AVD或7022回退。

新增与资源目录同源码集的AndroidManifest.xml只读磁盘快照，默认采用application的声明主题；主题选择器列出Activity自身主题，无主题或@null时继承application。来源caption明确当前application/Activity/手动style/None；来源键与样式引用分离，因此相同引用的Activity和手动选择不会混淆，明确None和所有选择跨Activity重建保留，不改XML、Manifest或撤销历史。

只读取资源目录旁的单个Manifest，项目外路径与Manifest文件链接拒绝，最多64KiB/64个Activity，复用XML的256节点/24层/64属性与4096字符属性值限制。命名空间别名可用，已知package时规范化Activity名称；等价重复/非法名称不任意绑定，重复application/无效XML/DTD/实体/编码/超限会提示并回退可预览状态。既有快照不随磁盘改动漂移，保存引用后重开刷新。没有合并main/debug/flavor/依赖Manifest，不替换占位符，不处理未保存Manifest、不从AGP namespace补包名，也不通过tools:context或源码猜测实际布局归属；Activity由用户明确手选，activity-alias不作为主题来源。

8项新Manifest测试与7项直接受影响的主题测试首次通过，未跑旧全量回归。主包和测试包26秒组装通过，签名/arm64/17份DEX/组件边界及设备SHA核对。新增1条设备流程首次12.059秒通过：application默认蓝色、Activity独立红色、继承application、手动style与Activity相同引用的来源区分、None与来源多次重建、无额外历史、一次编辑器撤销重做及显式保存；Manifest和styles原字节不变，无Gradle同步。截图已读取确认来源caption、蓝色文字与浅色画布。

设备实际保存main.xml、原styles.xml及原AndroidManifest.xml进入AGP8.6.1/SDK34最小完整工程，7秒完成资源/Java/DEX/APK构建，本次Manifest原样使用，没有为验收强行替换主题；未安装额外fixture应用。该样例的MainActivity明确声明ActivityTheme，而默认预览显示application主题，需通过Activity选项选择实际Activity，这正是尚未做布局归属推断的边界。

最终主APK48,884,648字节，SHA256 7fba18a23e47b273a57ed5be5995ab8ba44a34b1cdd7499726d6153a2c0e0d58；测试APK1,204,209字节，SHA256 d0b48b04c2f226f5ffdc2048f0c9cf44b30dd1050571edba2dd67f523209b087。原4工程、12模型、两份偏好摘要及7个脏X11子模块保持，测试工程/缓存精确清理，设备无活动Java，本地约61.90GiB可用。未下载旧APK、未公开发布、未提交或推送。

完整移植仍InProgress。待补合并/变体Manifest及资源关联、实际布局归属、框架/依赖样式、style内android:theme、其余控件/文字外观/字体/状态色/绘图资源、自定义控件及更广兼容；Java v14/LogSender六资产仍等待本组公开授权。完整证据：evidence/layout-manifest-theme-verification.json。

---

## 上一阶段：本地 textAppearance 与原生文字属性（2026-11-29）

新增默认res/values本地textAppearance：XML/style/widget默认style/主题提供引用，复用有界本地继承与逐子树主题解析。优先级为XML显式>显式style>widget默认style>主题直接文字属性>textAppearance，最后才以textColorPrimary兜底颜色。外观只填文字属性，布局尺寸/边距/padding/内容等不导入并给出提示；原XML引用和撤销历史不展开。属性面板加入textAppearance选择及布尔/typeface候选。

支持文字/提示颜色、字号/字形、系统fontFamily与typeface、textAllCaps和letterSpacing；明确false/0可覆盖外观默认。项目字体资源、状态色、完整文字外观属性和框架/依赖父样式仍未支持。字号按sp/dp/dip/px分别换算，遵循原生XML的像素取整与最小正像素；预览限制sp/dp最大128、px最大512，字距[-1,2]em，字体仅简单系统family名称。

6022 SSH/Linux/Corretto17.0.10+7与约54GiB可用空间已确认。本轮SDK宿主实现/测试/APK/设备验收均按授权在本地进行，无独立组件构建、新VM/容器/AVD或7022回退。初轮6项新测试与17项受影响的主题/样式测试全部通过，像素修复后增加1项分数密度用例，仅复跑7项文字外观测试并通过；未重复旧全量回归。

同一XML既作为测试资源编译给原生LayoutInflater，又作为项目原文交给设计器，比较三个原生TextView的颜色、提示色、字号、Typeface、字距和转换后文本。设备流程共3次执行：首轮4.783秒在提示色失败，原因是测试额外继承未纳入本地快照的Material框架主题，改为fresh Resources.Theme仅加载同组本地主题项；第二轮4.472秒发现真实预览差异，20sp在当前密度下原生XML为53px，运行时setter为52.5px，随后修复像素取整。最终9.841秒完整通过，含外观选择、继承与XML/style/widget/主题优先级、移除显式覆盖、设计器撤销重做、跨重建、一次编辑器撤销重做和保存，样式原文不变、无Gradle同步。1条不同流程，不把复跑计作新增功能。失败日志保留，最终截图已读取确认serif混合大小写、monospace大写与不同来源颜色。

最终主包与测试包23秒组装通过，签名/arm64/17份DEX/组件边界及设备SHA核对；首次APK组装24秒，中途仅修正原生测试环境的测试包重建16秒。设备实际保存main.xml和appearance.xml进入AGP8.6.1/SDK34最小完整工程，7秒通过资源/Java/DEX/APK构建；仅该验收fixture的Manifest显式指定同一预览主题，未安装额外fixture应用。

最终主APK52,616,532字节，SHA256 bc377066d77fbad0d68a6ee7e587814ae9f7413a9a9aa3ee4973fc8e1d36190f；测试APK1,199,033字节，SHA256 25f4be7027b560f56fbacd4c0af26fdfa399382fb83c7c8913ee8d2ec955536f。原4工程、12模型、两份偏好摘要及7个脏X11子模块保持；测试工程/缓存精确清理，设备无活动Java，本地约60.50GiB可用。没有下载旧APK、公开发布资产、提交或推送。

完整移植仍InProgress。待补Manifest主题推断、框架/依赖样式、style内android:theme、其余文字外观/控件/资源引擎、自定义控件和更广兼容；Java v14/LogSender六资产仍等待本组公开授权。完整证据：evidence/layout-appearance-verification.json。

---

## 上一阶段：本地预览主题与主题属性（2026-11-29）

设计器新增“预览主题”选择器，可选择默认res/values本地style或明确清空。选择仅保存在Pending预览状态，跨Activity重建保留，不改XML、Manifest或编辑器/设计器撤销历史。支持?attr/name、?name、?android:attr/name和?android:name，区分本地与框架属性名，混合标量资源链最多16步，缺失/循环/超限显示原因。不缓存已解析主题值，避免同一style在兄弟overlay之间串色。

渲染副本按XML显式属性>显式style>支持的widget默认style>基础文字默认值填充。XML显式android:theme对子树生效；include显式主题优先于被引用根主题，merge子节点继承include主题。include根只准备一次，整组layout参数被覆盖后不会重新引入默认style边距。全局画布只使用手选预览主题的颜色型android:windowBackground，子树overlay不覆盖全局画布。属性面板加入theme建议与本地style选择。

6022已确认SSH/Linux/Corretto17.0.10+7与约54GiB空间；非交互PATH无java，使用现有远程脚本配置的绝对JDK路径核对成功。本轮只做已授权的本地SDK宿主工作，无独立组件构建、VM/容器或新AVD。7项新增主题测试最终全过；首轮其中1项测试错误使用未声明android前缀，改为已声明a前缀后通过，未因此修改产品逻辑。19项直接受影响的样式/include测试通过，不跑旧全量回归。

主包与测试包30秒组装通过，签名、arm64、17份DEX/组件边界及设备SHA核对。现有Pixel Fold API35保留数据安装；1条新增设备流程首次10.745秒通过：蓝/红主题选择、绿色子树与include覆盖、include整组参数、画布颜色、选择与明确None跨重建、选择不改XML/历史、一次编辑器撤销/重做及显式保存。截图已读取确认（evidence/layout-theme-preview.png）。设备实际保存的main.xml/panel.xml/styles.xml进入AGP8.6.1/SDK34最小完整工程，7秒通过资源/Java/DEX/APK构建；仅该验收fixture的Manifest显式指定同一主题，设计器不改项目Manifest，未安装额外fixture应用。

最终主APK48,882,696字节，SHA256 f5a70435c37b1acca0a90f8b064a08885e9f2d3335f47f372666cc3ceb4141e6；测试APK1,194,670字节，SHA256 4b9cc601efc60ac72f8af06eb15661a1531774b50aefcc0f1d6d2f1a2daa8006。原4工程、12模型、两份偏好摘要和7个脏X11子模块均保留；本轮工程/缓存精确清理，设备无活动Java，本地约59.72GiB可用。未下载旧APK、未公开发布资产、未提交或推送。

完整移植仍InProgress。此为本地预览主题子集，Manifest应用/Activity主题推断、框架/依赖父样式、style内android:theme、textAppearance、完整控件与资源引擎、自定义控件和更多兼容仍待完成；Java v14/LogSender六资产继续等待本组公开授权。完整证据：evidence/layout-theme-verification.json。

---

## 上一阶段：本地样式继承与覆盖预览（2026-11-29）

6022首次SSH/Linux/Corretto17检查正常，约54GiB可用；需要SDK的实现、编译、测试和装机均在本地完成，未构建独立组件、未运行本地容器或新建AVD。沿用arm64单ABI、关闭额外拆包、workers2及有界JVM/原生并发。

新增默认res/values样式快照和style属性选择，支持显式父样式、点号隐式继承及显式空父样式，按XML显式属性>子样式>父样式合并。只修改渲染副本，原XML继续保留style引用；属性编辑、移除显式覆盖和撤销会重新计算预览，不生成或保存展开后的属性。加入textStyle粗体/斜体原生绘制和bool/integer标量资源。values/styles合并读取，最多32文件、每文件64KiB、合计512KiB、256标量、128样式、每样式64项/总计1024项、继承16层/解析后256项；重复定义不任意绑定，循环/超限不部分应用，缺失/外部父样式保留本地项并给出原因。

样式先应用于被引用布局根的渲染副本，再按include的双尺寸规则替换整组layout参数，避免把根样式边距错误带回include；include自身的本地style也可提供尺寸/id/visibility。merge忽略包装样式但解析子节点样式。未接入应用/Activity主题、?attr主题变量、框架/依赖父样式和限定目录，不把本地style子集称为完整主题引擎。

初轮9项新增本地SDK样式测试与9项直接受影响的include/merge测试首次全过；最终复核又补1项继承顺序回归并修复，样式测试最终10项全过，未重复旧全量回归；覆盖优先级/隐式与空父/外部及缺失父/循环与深度、样式化include尺寸回退与整组覆盖、merge样式、快照/撤销、重复定义/DTD/链接和容量。主包与测试包27.509秒组装通过，签名、17份DEX/组件隔离、arm64和安装摘要核对。新增设备流程初次9.861秒通过，继承缓存修复后同一流程9.723秒再次通过（1条不同流程、2次执行）：真实style选择、继承颜色/字号/字形/内边距、显式覆盖、移除覆盖后的样式恢复、样式化include尺寸、跨重建、一次编辑器撤销/重做及显式保存；样式文件和引用布局未变，无Gradle同步。截图已读取并目视确认暖色斜体、间距和选中边框（evidence/layout-style-preview.png）。

最终复核发现继承缓存边界：超深链失败会错误缓存其浅层祖先失败，预热父样式缓存又可能绕过深度限制，造成控件顺序影响结果。新增顺序反转用例在修复前真实失败（合法浅层样式宽度应为40却为0），随后缓存相对父链深度、在命中时复核剩余预算，并取消上下文相关失败缓存；10项样式测试和最终APK组装25.651秒通过，失败/修复日志保留。相关include/merge无style用例此前已通过，未为该缓存修复重复执行。

取回设备实际保存的main.xml/panel.xml/styles.xml文本（有SHA256），在既有AGP8.6.1/SDK34最小Android工程中首次8.774秒完成资源编译链接、MainActivity Java、DEX与APK打包；验收APK9372字节，未安装或发布。输入仍是style/include引用形式，没有手写替代或属性展开写回；最终包再次导出的三个XML与已构建输入SHA256完全相同，因此未重复工程构建。仅证明该默认资源样例可完整构建。

最终主APK49,105,060字节，SHA256 9c05317e6766f2d6c3d9948a09da50e1c03db86ea6f019fc8c2c97b15abd1b62；测试APK1,191,579字节，SHA256 ef3f2fb38c1f97d35eba4b318cc8fba3f44b199b19434bb6d6fce11898702252。现有Pixel Fold API35保留数据安装，原4工程、12模型、两份偏好摘要及7个脏X11子模块diff均不变；测试工程/缓存已精确清理，设备无活动Java，本地约60.24GiB可用。无公开资产变更，Java v14/LogSender六资产仍待授权；完整移植继续InProgress，主题/主题属性、外部父样式、完整控件/属性和资源引擎、自定义控件与更多工程/平台兼容待完成。未提交或推送。完整证据：evidence/layout-style-verification.json。

---

## 上一阶段：include/merge 预览与输出工程验收（2026-11-29）

6022首次检查SSH、Linux、Corretto17正常，约54GiB可用；本轮所有需要SDK的实现、构建及验证按最新授权在本地执行，未启动容器/VM或新AVD，未编译/复现/发布独立组件。

新增默认res/layout的有界不可变布局快照：扫描最多32个布局、单文件64KiB、合计512KiB，跳过链接/超限/无效UTF8文件；引用XML经既有DTD/实体/层级限制解析，展开最多256次访问、24层视图与8层引用，缺失、无效及循环引用显示占位和原因，不执行项目控件。values资源与layout XML分开存储，避免把XML当字符串资源。

include在只读渲染树展开，遵循width/height同时存在时覆盖整组layout参数、否则退回被引用根参数的规则，并处理id/visibility；merge子节点直接进入真实父容器，含RelativeLayout直接兄弟ID规则。根merge使用明确提示的FrameLayout预览父容器，允许编辑原merge根。原文和引用文件不展开写回；点击引用后代只选择原include，引用内部不是拖放目标，移动时把展开后的多个控件边界映射回原XML兄弟索引。增加include面板项：先选择引用布局再原子插入，取消不改草稿；属性中的layout可从引用列表选择。

9项新增本地SDK单元测试与12项直接受影响的RelativeLayout测试全部通过，未重跑旧全量回归。覆盖参数覆盖/回退、透明merge/相对定位、重复引用与选择隔离、循环/无效XML、展开深度/数量、快照文件/字节上限、链接/非法编码、根merge及原子撤销。

产品主APK和测试APK本地arm64组装通过，关闭多ABI调试拆包，Gradle workers2、原生编译池2/链接池1、Make -j2。现有Pixel Fold API35保留数据安装，签名、17份DEX、组件隔离、arm64与设备安装摘要核对；7个脏X11子模块diff摘要保持。新增1条设备流程最终12.094秒通过：实际merge展开/资源文本、点击引用后代选择原include、引用切换、添加选择/取消、物理拖放展开组到原XML末尾、跨重建、一次编辑器撤销/重做及显式保存；全部引用文件保持原样，无Gradle同步。共2次执行，首轮3.874秒在Espresso对缩放画布的可见比例检查失败；仅改测试为真实屏幕坐标点击，产品主APK未变，失败日志保留。

取回实际保存的main.xml及3个引用布局、values XML文本（有摘要），在最小Android工程中完成AGP8.6.1/SDK34资源编译/链接、MainActivity Java编译、DEX和APK打包，最终10.677秒通过。验收APK9539字节，未安装或发布；其MainActivity及4份布局确在产物中。首次6.945秒因测试工程遗漏项目依赖仓库而无法解析AAPT2，补齐fixture仓库后重建，输入摘要完全不变，未改产品代码或用手写main.xml替换。该结果仅证明此默认资源样例可完整构建，不代表主题/限定符/依赖资源全面兼容。

最终主APK46,752,674字节，SHA256 d8777cda6f02eb10d6bdb42fd09ff13e36b7d68f6ee94d450d305f1e1cc79d07；最终测试APK摘要见evidence/layout-include-install.json。原4个工程、12份模型及两份偏好摘要未变，测试工程/缓存已精确清理，设备无活动Java；本地约57GiB可用，保留必要单ABI缓存。无公开资产变更，Java v14/LogSender六资产待授权状态不变。完整移植继续InProgress；主题/样式、完整控件与inflater、自定义控件、限定符/变体/依赖/绘图资源及更广实际工程兼容仍待完成。未提交或推送。完整证据：evidence/layout-include-verification.json。

---

## 上一阶段：本地 SDK 集成与相对布局锚点选择（2026-11-29）

按用户最新“要用到sdk的地方在本地进行”调整执行边界：需要SDK的宿主实现、APK/测试组装与现有设备验证在本地进行，独立组件仍只在6022编译；编译机连接失败即停，不本地回退组件。已移除wrapper/settings的全图禁令，仅保护独立组件任务；本地组件compileJava的dry-run在任务执行前被准确拒绝。6022连接、JDK17正常，约53.78GiB可用；本轮未重编译组件、未使用7022或本地容器。

RelativeLayout完成完整宿主APK集成，并新增上下文属性值选择器：相对定位只列同一直接父容器下有唯一ID的兄弟控件，排除自身、重复ID、后代和其他作用域；支持@id/@+id规范化、ID编辑/移动/撤销后重新计算，命名空间和父容器校验。布尔属性提供true/false，布局方向提供四个有效选项；常规属性继续用资源选择。无可选锚点时不误退到字符串/颜色资源，不自动写盘。

本地Corretto17/SDK34，arm64、Gradle workers2、Ninja编译池2/链接池1、Make -j2，首次完整主包/测试包组装112.370秒通过；增加选择器后3项新增SDK单元测试1.747秒通过，增量主包/测试包组装36.950秒。没有重跑旧全量回归或在本机编译Java/XML/tooling组件。7个脏X11子模块diff摘要全部保持。

现有Pixel Fold API35（emulator-5556）保留数据安装，签名、17份DEX/固定组件隔离、arm64 ABI及设备安装摘要核对。新增一条合并设备流程首次执行9.863秒通过：在宿主supportsRtl=false时的实际RTL/边距/兄弟锚点坐标、真实属性与锚点值对话框、RelativeLayout面板添加/撤销、暂存及redo跨重建、一次编辑器撤销/重做、显式保存。无Gradle同步、无新模型。原4个工程、12份模型及两份偏好文件摘要完全不变，测试工程和缓存精确清理。

实际保存的XML通过本地AAPT2 compile/link并检查编译后属性，属于资源级验收，不称为完整Gradle项目构建。辅助审计首轮误要求根元素外的CRLF必须保留；Android序列化会移除该空白，已纠正为无裸LF及注释/属性数据保持，没有为该审计改动产品代码。审计说明保存在resource-build报告。

最终主APK49,101,188字节，SHA256 cd1eed5b661f94720c356c48ccba7150b8b10a458a426e62ecb62e526a2b254d；测试APK1,185,206字节，SHA256 e80a48dda3a658e01f679df146fe937ebd858541cd9808f5c2d81ff58f0173d3。清理4份非目标生成APK共101,574,893字节，保留必要arm64产物和缓存，磁盘约60GiB可用。可复用gradle/ide-local-arm64.init.gradle限并发/ABI；后续设置TERMUX_SPLIT_APKS_FOR_DEBUG_BUILDS=0避免非目标空壳包。

自动审批拒绝“下载现有APK作回滚备份”，原因是本地SDK授权未明确覆盖旧APK下载；该动作未执行，采用读取摘要及本地新包核验后保留数据安装。未公开发布资产，Java v14/LogSender六资产仍等待本组公开授权。完整移植InProgress，主题/样式、include/merge、自定义控件、配置/依赖/绘图资源及完整输出项目构建等仍待完成。未提交或推送。完整证据见evidence/relative-layout-picker-verification.json。

---

## 上一阶段：RelativeLayout 设计器扩展（2026-11-29）

用户已纠正完整 SDK 前置条件：组件与独立验证只检查当前任务所需依赖，不要求先配齐 APK 工具链。本轮所有实现与验证在 6022 执行；使用既有 android.jar、JDK 17、Gradle 8.7 与固定 JVM 测试依赖，未安装 SDK 工具包/NDK/CMake，未组装 APK、操作本地设备或回传二进制。下文完整 APK SDK 下载阻塞保留为历史，不再作为无关任务停止条件。

设计器新增 RelativeLayout 面板与嵌套容器支持、按父容器建议相对布局属性；原生预览支持兄弟锚点、父级对齐、居中、start/end、相对边距与显式布局方向。每个容器独立解析直接子节点 ID；重复或不支持的 ID、自引用与同轴循环规则给出提示并跳过，缺失锚点保留 Android alignWithParentIfMissing 行为。预览不改 XML，原命名空间、未知属性、CRLF 与内部撤销保持。

6022 独立 JVM 编译了文档、预览及规则三个生产类，最终 9 项新增测试全部通过，3.208 秒，覆盖实际 Android 测量坐标、前向引用与重排、父级对齐/居中、RTL 边距、嵌套 ID 隔离、缺失/重复/非法/自引用/循环，以及跨轴依赖与 XML 历史。首轮 8/9 通过，发现宿主 supportsRtl=false 使显式 RTL 无效；改为预览专用 Context，测试同时断言宿主标志不变。中间一次重跑因 AAR 的只读 classes.jar 无法覆盖而在执行用例前失败，已修复提取与旧报告残留问题；共两次实际功能测试执行，不计为18个不同用例。未重复旧全量回归。

新增 tools/ide/verify-layout-designer.py 脱离 APK/AGP 工程，固定 Robolectric/API，复用远端缓存；超时先终止监督进程并由其收取后代。一次受控超时验证通过：退出124、未执行功能用例、活动 Java 为0、未新增僵尸。此前首轮依赖预检外层300秒超时误杀了监督进程，结束其原Gradle后新增1个僵尸（47→48，PID15016），如实记录；未操作PID1或重启容器。已清掉本作业两份无用的不完整下载。

新增行为尚未经过完整 APK 编译、装机或实体设备验收，不能称为已交付设备功能；完整设计器仍缺主题/样式、include/merge、自定义控件、配置/依赖/绘图资源与输出项目构建验收。Java v14/LogSender六个待授权资产仍仅在远端私有备份，无公开发布。完整移植继续 InProgress，未提交或推送。详见 evidence/relative-layout-verification.json 和 relative-layout-timeout-cleanup.json。

---

## 历史环境整理：完整 APK SDK 下载阻塞（2026-11-29）

用户最新指令覆盖本文件历史上的本机执行许可：移植实现、组件编译、APK 组装、测试、回归和源码复现仅允许在 6022 Linux 编译机执行；连接、认证或工具链检查失败立即停止，不重试或回退本机，不使用 7022 替代。历史“宿主验证”记录不代表当前仍获许可。完整规则见根目录 AGENTS.md 和 docs/development/remote-only-build.md。

本地项目构建产物及临时资料已清理，累计约 2.05 GiB；保留源码、既有脏改动、7 个脏 X11 子模块、历史证据及设备数据。6 个尚未发布的交付资产和 4 个 bootstrap ZIP 已传到远端核验后移除本地副本；本机不保留项目构建目录或待发布组件二进制。未清理共享全局 SDK/Gradle 缓存。见 evidence/local-host-cleanup-2026-11-29.json、remote-pending-deliveries-backup.json。

完整源码已流式传入远端隔离工作目录，13,657 个文件和 3,414 个固定上游摘要已核对。gradlew、settings.gradle 和 gradle/ide-components.gradle 已在远端加入 Linux 与 TERMUX_IDE_REMOTE_BUILD=1 双重守卫，并验证 wrapper 和全局 Gradle 绕过路径均受限；本机仅接收源文件及文本结果。见 evidence/remote-only-app-workspace.json、remote-only-gate-verification.json。

6022 SSH 连通，JDK 17 与 Gradle 8.7 可用；完整 APK 工具链尚未就绪：缺 build-tools 34.0.0、NDK 25.1.8937393、CMake 3.22.1 和命令行工具。官方 SDK 元数据已取得，但命令行工具归档下载超时/断连，等待编译机可访问的 SDK 镜像或代理。已停止移植实现和构建，没有启动 APK 构建或新增功能验收，也未本地下载工具链回传。最后检查无活动 Java，原有 47 个 Java 僵尸未处理；用户此前要求暂不处理容器 PID1 问题。以 evidence/remote-only-sdk-status.json 为准，较早 progress 报告是中间状态。

Java v14 与 LogSender v1 六个资产仅作远端私有备份，仍未公开发布。整体移植保持 InProgress；本轮完成执行边界与清理收口，不计为新增功能完成。

---

# AndroidIDE 移植进度

## 当前状态（2026-11-29；以本节及后续证据为准）

整体仍为 InProgress。本轮补齐运行日志筛选导出：点击时固定会话/筛选/正文和元信息，后台生成只读有界快照，通过SAF文档提供器写出。选择器期间实际系统旋转后仍交付原快照；忙状态排队、取消/失败清理、file URI拒绝、筛选保留及草稿/选区/撤销不变均通过。4项新宿主、1条最终8.203秒设备流程通过，不跑旧全量回归。

6022旧会话过期，恢复连接两次超时；额外一次配置重试被自动审批拒绝，未执行。独立组件构建保持停止，未使用本机容器/VM或7022。本轮仅完成已授权的宿主代码、预编译组件宿主测试及APK组装/安装，没有组件或pin变更，也没有公开上传。此前Java v14与LogSender两组共6个资产仍待明确公开授权；候选继续使用原已核验私有组件。

最终主包46,750,525字节、SHA256 580a83a4…b5a22a2，测试包1,128,228字节，已保留数据安装及核对SHA。原4项目、12模型及摘要、偏好、旧任务、语言目录和七个X11脏子模块保留；临时快照/测试工程/指标及约277MB非目标ABI包已清理，实际旋转的自动模式和隐藏锁定方向均恢复。见 evidence/run-log-export-verification.json。设计器完整主题/控件/资源、其余Java动作/重构、XML/schema、运行日志多进程及更广兼容、完整编辑器设置等仍待完成。未提交或推送，以下保留历史记录。

基于 master-x11-submodule-tmp 的 997ed195 继续开发，用户此前已批准完整移植。已恢复上游58模块清单和批准记录。

## 运行日志筛选导出（2026-11-29）

固定ShareableOutputFragment、EditorBottomSheet原始GPL参考，作为宿主输出分享适配来源，不编译上游模块。IdeRunLogs.Snapshot新增会话ID、原筛选、最小级别与捕获时钟，连同正文/连接/丢弃数在同一锁内固定；不改客户端Binder协议或独立AAR。窗口新增“导出筛选后的日志”，筛选状态放入无View/Activity引用的会话State，重建与重开保留。

IdeRunLogExport后台生成独立ide-run-log-exports只读快照，最大794624字节、8份/24小时；严格路径/链接校验及UTF8最终容量校验，不使用项目或构建日志目录。准备销毁竞态由Pending清理；完成后仅将小路径/URI写入Bundle，选择器旋转后恢复同一快照。用户返回时若编辑器忙则排队；取消、失败、复制结束清理自有快照，只接受content URI，拒绝file URI写入宿主路径。不中断实时接收或改草稿、选区、撤销。复制中销毁/进程死亡不保证恢复，目标提供器可能留部分内容；实时缓冲仍受2000行/256Ki字符限制，导出不是完整历史归档。

4项新宿主检查最终通过，首轮因macOS测试临时根含/var别名被路径守卫拒绝，改为canonical测试根；未放松产品路径守卫。首轮APK组装在两个新测试辅助类的URI导入/外部Activity.setResult限定处编译失败，修正后成功。只有1条不同设备流程、共3次执行：首次ActivityScenario.recreate因选择器覆盖宿主而要求RESUMED失败；改为真实系统旋转后7.962秒通过。收尾发现UiAutomation解冻保留了隐藏USER_ROTATION值，依据系统RotationLockHistory恢复原值，并修正测试同时保存/恢复自动模式和锁定值，最终8.203秒通过。测试使用跨UID选择器替身和真实ContentResolver文件描述符，不把它记为所有DocumentsUI/provider的物理交互验收；包含会话切换后原快照不混入、筛选/emoji、忙队列、取消/写失败、file URI拒绝、实际旋转后同一快照及草稿/选区/单次撤销/磁盘保留。无新Gradle模型同步或旧全量回归。

主包46,750,525字节、SHA256 580a83a4c77ac6ccb69277dea282416232badfb5d2528fc184b898ed4b5a22a2；测试包1,128,228字节，最终设备独立摘要见run-log-export-install.json。元数据/源摘要、宿主报告、两轮设备及清理证据均已归档；原4项目/12模型/偏好/任务及X11脏改动保留。没有构建/变更组件、公开发布或覆盖旧资产；此前6资产待授权状态保留。未提交或推送。

## 应用运行日志首版（2026-11-29）

恢复6022后核对Linux/Corretto17.0.10及约55GiB空间。用户要求暂不处理容器重建；未改PID1或重启容器，47个既有Java僵尸记录保留。新增linux-subreaper.py对支持的远程组件构建和源码复现启用PR_SET_CHILD_SUBREAPER，等待单次Gradle daemon和孤儿子进程，超时仅终止本监督器后代；未来Java/XML源码包也携带入口。真实双重fork/setsid探针确认孤儿被等待回收，未借用7022或启动本机容器。

固定AndroidIDE原LogSender/provider/reader、Binder/socket/接收服务、LogSenderPlugin和LogLine原字节及GPL许可。宿主适配改为debuggable应用build type的RuntimeOnly本地AAR注入：仅勾选后为构建任务生成init脚本，不改源工程，不注入非调试release，不改既有tooling/JVM组件pin。独立客户端AAR只在6022通过javac target8构建，并从对应源码ZIP干净复现SHA 85560079…9a026f3a；没有本机组件编译。

客户端以provider安装，用签名权限保护的receiver触发重连，绑定com.termux明确服务；只运行自身PID的logcat/threadtime，无客户端FGS、socket或INTERNET权限。服务在握手阶段校验用户选择的已安装debug包、唯一UID和实际Binder PID，交付私有pipe，最多4个读取器；不接受shared UID或宿主自身。pipe轮询检查取消/会话，计实际输入8MiB、10分钟结束；8192字节长行截断，内存最多2000行/256Ki字符。停止/死亡关闭管道和客户端logcat；界面支持筛选、清空、停止、同进程重连和重建保留，不保存日志或正文。更多应用进程/AGP/flavor/API、导出和完整上游交互仍待完成。

4项新增宿主检查一次通过。两条不同设备流程共5次执行：首次UI用例把W选成E而在筛选处失败，改索引后真实跨UID日志、emoji、UID伪造拒绝、过滤、停止/重连、旋转和草稿/选区/磁盘保留全部通过；原生注入用例两次使用PackageManager存档debug标记断言失败，实际成品AAPT2确认debuggable=true且provider已注入，改为直接核对二进制Manifest后17.318秒通过。真实Gradle8.7/AGP8.5.2构建debug和release共17131ms，调试包有客户端而非调试发布包没有，源Gradle和Manifest未改；未为本轮新增模型同步。设备已确认没有客户端logcat遗留进程；截图完成视觉检查。未将测试修正/复跑计为新增能力，没有旧全量回归。

AAR18,304字节、源码ZIP54,310字节、固定配置301字节，清单见evidence/run-logs-delivery.json。三新名称在59个旧资产中未占用，尚未公开上传；候选APK私有种入已核验AAR完成验证，正常公开下载尚未验收。Java v14仍待独立授权。签名、DEX/pin/组件边界及安装SHA核验通过，数据保留与清理见run-logs-device-cleanup.json。未提交或推送。

## 布局设计器首版（2026-11-29）

固定上游PreviewLayoutAction、UndoManager及增删/属性动作、WidgetDragListener、ViewToXml和LinearLayoutAdapter原字节为未编译GPL参考，纳入preBuild清单/SHA校验。上游uidesigner依赖XML inflater、AAPT资源模型、KSP和项目/编辑器框架，本轮使用独立宿主适配，没有编译或声称完整迁入这两个模块。Android 8.0+ 的项目layout/layout-* XML可通过更多菜单进入，无需先同步。

IdeLayoutDocument以有界DOM副本执行原子修改，最大128Ki UTF16、256元素、深度24、每元素64属性；拒绝DTD/实体。保留未知数据及注释，选定CRLF/CR/LF，内部最多30次撤销；未修改或历史仍可撤销回初始时使用原文。IdeLayoutPreview显式创建13种原生控件，使用平台浅色主题和360×640dp画布，不反射/执行项目类。默认values目录仅解析简单string/color/dimen；未知控件占位，资源/属性近似提示。项目主题、复杂布局、自定义类、include/merge、项目drawable、变体/locale/依赖资源及layoutlib精确渲染不在本轮范围。

IdeLayoutDesigner提供层级、属性/资源、Palette、增删/上下、原生drag-and-drop、XML查看及内部历史。Pending不持有Activity/View，旋转后恢复已提交暂存/选择/历史；未确认属性输入及进程死亡不恢复。宿主捕获全部草稿收据，应用前复核，通过IdeImportAction和原Sora实现一次撤销并映射选区，不自动写盘；取消/丢弃不改变编辑器。打开失败不暂停自动诊断，关闭恢复诊断。全屏背景改为实色，避免底层编辑器透字；去除String.repeat以支持API26–32，并修正LinearLayout默认横向。

7项新宿主测试覆盖文档/历史/限制/原生资源与未知控件、真实Sora一次回写撤销和跨草稿失效；初轮及最后两处兼容修正后均通过，未跑旧全量回归。设备只有1条不同用例、共4次执行：前两次物理拖动测试误用窗口坐标，漏算状态栏偏移；改用getLocationOnScreen后18.259秒通过。最终兼容修正后的主包再次18.229秒通过，未把复跑计作新增能力。实际验证层级长按经系统拖放分派重排；跨容器移动由宿主模型测试覆盖，未另做物理跨容器设备验收。截图已视觉检查。显式保存重开仅验证XML可解析，本轮没有新建/同步/构建Gradle工程，不宣称完成项目构建验收。

主包46,712,333字节，SHA256 df0ff9f7bc59cb4681f0d06eee79ff81491aa17a196052922ca2f29d73b748cd；测试包1,110,865字节，SHA256 24fc82021ef7293e37c352c3da141abd80d5e0150c135630d878329bbd33d834。签名、DEX、pin和设备SHA一致，原组件未改，v14发布待授权状态保留。设备/本地清理及基线核对见evidence/layout-designer-device-cleanup.json；来源见layout-designer-upstream-provenance.json。未提交或推送。

## 未使用 throws 提示与移除（2026-11-29）

先按用户“批准并继续下个任务”完成v13三资产发布与匿名大小/SHA核验，56个旧资产ID/大小/更新时间不变，未复跑旧下载UI。6022服务在线但控制连接过期，恢复授权登录后固定Corretto17及约55GiB空间预检通过。仅在6022构建独立组件，新增源码与测试不在本机容器/VM执行。

固定DiagnosticVisitor/DiagnosticsProvider、RemoveUnusedThrowsAction/RemoveException原字节为未编译GPL参考。新增metadata unusedThrows=checked-v1及language/remove-unused-throws；diagnostics显式includeUnusedThrows=true才附加ide.java.unused.throws INFO，旧直接API默认保留原javac结果。宿主按metadata启用，并以Sora低优先级标记显示INFO。有ERROR时不生成提示；只考虑有源码方法体/显式构造器的已解析受检异常，最多100条。观察throw、方法/构造器声明异常并用子类型关系匹配，lambda/内部类方法独立；类型变量、未知类型、资源关闭和局部/匿名构造器等保守跳过，abstract/native、RuntimeException/Error不提示。已捕获异常仍视为观察到，不宣称完整异常效果/控制流分析。

按新一轮分析的file/start/end/code/message匹配真实候选，javac lexer删除异常类型token和对应逗号；最后一项同时去掉throws关键字，类型名内部注释及转义关键字也能保留/正确处理，不格式化或改方法体。重新编译所有已知来源/草稿，目标提示必须减少且无新增错误；删除声明导致调用方catch非法会拒绝，不重写调用方或外部分析范围。沿用128Ki UTF16、预览/取消/重建隔离、全草稿收据及单步撤销。

8项新组件一次通过：提示显式启用/单项删除/CRLF/emoji/类型内外注释，多项首中尾及逗号注释，子类型throw/调用/构造器，lambda/嵌套方法隔离，资源/类型变量/错误/abstract/native/非受检排除，伪造身份和catch冲突拒绝，其他草稿/100条上限/取消，显式构造器及Unicode转义throws关键字。源码ZIP在6022离线干净重建同一JAR，build-only未重复测试。2项新宿主覆盖真实RPC/默认旧API/显式INFO/其他草稿/删除回显/旧身份拒绝/磁盘不变，及入口边界与INFO低优先级映射；APK及测试包组装成功，无旧全量回归。

设备复用保留真实Java模型且零同步：15.225秒一次通过，辅助草稿真实抛FileNotFoundException，保留主草稿所需IOException，唯独空方法的SQLException产生INFO并可移除；按诊断定位而非当前光标，预览取消/重建不应用、确认后注释/CRLF/选区保留、单步撤销重做和跨标签/重建通过，native重查零诊断。原主文件/辅助文件磁盘内容不改，临时辅助文件删除，模型syncedAt与摘要不变。

主APK46,671,141字节（da90f049…b097d108），测试APK1,103,003字节（323adaad…9756e299），已保留数据安装；签名、17 DEX/JVM隔离、组件pin与设备摘要匹配。v14 JAR7,980,810字节（856b8c56…313111c1）、源码ZIP2,712,247字节（e45fa695…4961f56d）及配置308字节已备妥，59个既有release资产无名称冲突，公开交付待本组授权。设备流程使用私有种入且SHA匹配的候选JAR，不算作正常公开下载验证。

原4项目、12份真实模型和验证缓存、旧语言任务/当前任务收据及三类偏好保留，七个X11脏子模块diff摘要不变，临时辅助文件/指标及非目标ABI产物已清理。见 evidence/unused-throws-verification.json、unused-throws-component-tests.xml、unused-throws-host-tests.xml、unused-throws-device.log、unused-throws-java-reproduction.json。完整移植仍InProgress，其他诊断/代码动作、设计器、运行日志及其余范围继续待完成。

## 抑制 unchecked 警告（2026-11-29）

6022固定Corretto17及约55GiB可用空间预检通过；独立组件只在该Linux编译机构建。固定SuppressUncheckedWarningAction.kt/AddSuppressWarningAnnotation.java原字节与GPL许可为未编译参考。新增metadata warningFix=suppress-unchecked-v1及language/suppress-unchecked，按当前WARNING/MANDATORY_WARNING的file/start/end/code/message重新核对，只接compiler.warn.unchecked.*。按AST定位方法或显式构造器，lambda内警告使用所在方法；字段/类初始化块不跨类边界错误定位外层方法。原上游只对raw成员调用代码开放入口，宿主扩展到该unchecked代码前缀。

通过符号而非注解短名识别java.lang.SuppressWarnings；没有时使用全限定注解，有单值/常量则包装数组，已有数组追加，保留value=、其他配置、注释和尾逗号。同名自定义注解保留；数组分隔符Unicode转义等无法安全定位时拒绝。保持原CRLF/CR/LF及Tab缩进，单文档128Ki UTF16。共享验证器继续拒绝新增错误，目标诊断计数扩展到警告，必须确认选中警告减少；不修改方法体、imports或其他方法。

8项新组件测试覆盖注解新增/Javadoc/Java8/Tab/CRLF/emoji，单值/命名/常量/其他注解合并，数组注释/尾逗号/空数组/行注释，自定义同名注解，构造器/lambda与初始化块拒绝，伪造/过期诊断，其他草稿及其他方法警告保留，容量/取消；最后一项对共享throws目标计数做窄验证，不跑旧全量套件。首轮两个断言额外计入无源文件的source-8 bootclasspath选项警告，修正测试仅单独允许这一已知选项警告后最终8项零失败/跳过；产品未放宽新增错误/目标消失检查。对应最终源码包在6022离线干净重建同一JAR，build-only不重复组件测试。

2项新宿主覆盖真实RPC/metadata/跨草稿/单值合并/回显/旧诊断拒绝/磁盘不变及诊断入口范围过滤。设备复用保留真实Java模型且零同步，15.395秒一次通过：辅助文件从泛型List改成未保存raw List，引发主草稿unchecked调用；按诊断定位嵌套方法而非光标，向已有注解数组追加unchecked，保留deprecation/尾逗号/emoji注释/CRLF及选区；预览取消、重建不应用、单步撤销重做、跨标签及重建保留通过，真实native重查为零诊断。原主文件及辅助文件磁盘字节不变，临时辅助文件随后删除。

主APK46,669,870字节（10eced9c…65aea710），测试APK1,098,694字节（1f083d5c…e8cb4f40），已保留数据安装；签名、17 DEX/JVM隔离、组件pin和设备摘要核对通过。Java v13 JAR7,970,130字节（8357b49a…cf103ff8）、源码ZIP2,695,653字节（3c37fb10…c62ace28）及配置308字节已备妥，56个既有release资产无名称冲突；本组授权后三资产公开发布，旧资产ID/大小/更新时间不变，三个公开URL匿名大小/SHA均匹配。设备功能流程消费私有种入且与公开产物摘要一致的JAR，本次未复跑清缓存后的旧下载UI。

原4个项目、12份真实模型和验证缓存、旧语言任务/当前任务收据、编辑器/最近项目/应用外观偏好保留；临时辅助文件/指标及本轮非目标ABI产物已清理，七个X11脏子模块diff摘要不变。见 evidence/suppress-unchecked-verification.json、suppress-unchecked-component-tests.xml、suppress-unchecked-host-tests.xml、suppress-unchecked-device.log、suppress-unchecked-java-reproduction.json。完整移植仍InProgress；其他警告类别/诊断包装、unused throws及其余代码动作、设计器和运行日志仍待完成。

## 未捕获异常声明 throws（2026-11-29）

6022初次SSH超时，后续服务响应认证失败；恢复过期控制连接后固定Corretto17、约55GiB可用空间预检通过，不把认证失效误报为关机。固定AddThrowsAction.kt/AddException.java原字节与GPL许可为未编译参考。新增metadata exceptionFix=add-throws-v1及language/add-throws，核对当前诊断file/start/end/code/message，从JCDiagnostic参数提取真实已解析声明异常类型，不从UI消息解析类型名。按诊断AST位置查最近方法或显式构造器，拒绝穿越lambda/初始化类边界，使用全限定名；已有throws时在最后类型后插入以保留尾注释/换行。用全部来源再次分析，要求选中诊断计数减少且无新增/新暴露错误，包括override和调用者错误，不自动传播或生成catch。

本轮仅运行8项新组件测试；跨草稿初版样本的未解析方法使javac未进入异常flow阶段，后改成definite-assignment样本又在修复后暴露原先未报告的错误，被未放宽的验证器正确拒绝。最终改为同一flow阶段可同时报告的两条异常，8项零失败/跳过；生产验证逻辑未因测试放宽。覆盖全限定插入、已有throws/尾注释/CRLF/emoji、嵌套重载/显式构造器、伪造/过期身份、其他草稿及无关已报告错误、override/调用者拒绝、lambda/初始化块边界、匿名方法和取消。最终源码ZIP在6022离线干净重建同一JAR，build-only不重复测试。

2项新宿主覆盖真实RPC/metadata/跨草稿/诊断身份/回显及磁盘不变、诊断入口范围拒绝；APK和测试包正常组装。设备复用保留真实Java模型且sync_ms=0：15.91秒一次通过，临时辅助文件的未保存throws使主草稿嵌套方法产生异常，光标位于其他位置仍按诊断精确定位；预览取消、重建不应用、确认后全限定异常追加及尾注释/CRLF/选区保持，单步撤销重做和跨标签/重建保留，通过真实native分析验证零诊断。原源码及辅助文件磁盘字节不改，临时辅助文件随后删除，没有新同步或旧回归。

主APK46,668,613字节，SHA256 7059be0b…b528160d；测试APK1,097,030字节，SHA256 c0fc06d4…aaae27f58。保留数据安装，签名、17 DEX/JVM隔离、组件pin、宿主新类/新测试类及设备摘要通过。Java v12 JAR7,963,814字节（3fc28ea1…642bed3a）、源码ZIP2,687,088字节（e67823ff…10ec370）和配置308字节已备妥；53个既有release资产无名称冲突。自动审批初次拒绝公开上传，理由是旧版授权不覆盖v12；用户随后明确回复“允许公开发布这三个 v12 资产”，发布成功，53个旧资产ID/大小/更新时间不变，三个资产匿名HTTPS大小和SHA均匹配。设备功能用例消费的是私有种入且摘要一致的JAR；本轮没有复跑清缓存后的旧下载UI。

四个原项目、十二份真实模型、旧语言任务/当前任务收据及偏好保留，临时辅助文件/指标与本轮非目标ABI产物清理，七个X11脏子模块diff摘要不变。证据见 evidence/add-throws-verification.json、add-throws-component-tests.xml、add-throws-host-tests.xml、add-throws-device.log、add-throws-java-reproduction.json。完整移植仍InProgress；类型变量/capture、lambda/初始化块、隐式构造器/implicit-close专门诊断、unused throws移除及其余代码动作继续待完成。

## Java 代码块粘滞滚动（2026-11-29）

6022控制连接过期，恢复SSH认证后固定Corretto17及约55GiB可用空间预检通过；没有启动组件构建。固定同一AndroidIDE提交的EditorPreferences、editorPrefExts、CodeEditorView、BaseIncrementalAnalyzeManager和Java blocks.scm原字节，扩充锁清单/NOTICE并由APK构建校验。编辑器设置新增默认关闭的开关，复用Sora原始stickyScroll渲染（最多3行、优先外层、选区重叠收起、自动换行隐藏）。`IdeJavaBlocks` 用词法花括号栈输出已闭合跨行范围，忽略注释/字符串/字符/文本块；按结尾排序并调用Styles.finishBuilding生成起点索引。当前只接Java，数据也供Sora块引导线使用；编辑同步清除旧块，现有180ms去抖、快照版本及detach检查防止旧结果覆盖。

6项新宿主通过：CRLF/UTF16坐标及双排序、注释/转义/文本块、未闭合/单行范围、Unicode/容量/中断、偏好与正文/选区/原子撤销、编辑立即清理及卸载拒绝旧结果。初次编译修正java局部变量遮蔽java.util限定名；初次异步测试未推进Robolectric虚拟时钟，修正测试后6项零失败/跳过。随后设备测试静态导入冲突只修正测试，不重跑已通过宿主。新增设备流程16.369秒一次通过：真实三层固定行、取消/弹窗重建不提交、换行隐藏/选区收起与恢复、跨标签及Activity重建后的草稿/选区、单步撤销重做、改成无块文本立即清理和磁盘不变。零同步/零组件请求，未复跑旧套件。截图目视确认类/方法/if三行固定在滚动后的第24行上方，文字/行号/分隔线无重叠。

安装脚本初次误取前轮intermediates产物，尚未执行设备用例即改为outputs路径，重新生成被旧文件覆盖的arm64产物，并在安装前额外校验新宿主/新测试DEX定义。最终主APK46,667,385字节，SHA256 37a4b148…f451663b；测试APK863,525字节，SHA256 ff47042a…1e73b32，保留数据安装且设备摘要匹配。ZIP条目清单未变，解压内容仅增加4,630字节，整体APK变小来自封装/填充开销；签名、17 DEX/JVM隔离、组件pin及NOTICE核对通过，仍用公开Java v11，无新资产发布。

四个原项目、十二份真实模型、旧语言任务/当前任务收据与原偏好保留；临时工程及设备指标/截图清理完成，非目标ABI产物与旧intermediates APK/元数据共清理329,060,014字节，保留当前arm64及测试包。见 evidence/sticky-scroll-verification.json、sticky-scroll-host-tests.xml、sticky-scroll-device.log 和 sticky-scroll.png。产品入口与边界见 docs/product/android-development.md。

此项完成Java词法块的宿主适配，不宣称Tree-sitter范围对齐。只固定左花括号所在行；含Unicode转义或超过256层/1000块时整批不提供范围，未闭合外层不补到EOF，其他语言及精确语法范围仍待移植。完整迁移仍InProgress。

## 自定义编辑器界面配色（2026-11-29）

固定同一上游提交的配色provider/parser、common、ColorUtil、重载动作及默认方案原字节，扩充现有editor-actions锁清单/NOTICE，构建校验通过。`IdeEditorColors` 后台读取 `~/.termux/ide-schemes/<key>/scheme.prop`，支持definitions、内联/引用editor、HEX颜色与直接颜色引用，按宿主应用外观选同名-dark变体。编辑器设置确认才提交，取消/重建不提交；缺失键显示不可用。更多菜单可重载，只读标签也支持；generation、Future.cancel及release阻止旧加载覆盖后续选择。无效数据整套回退应用默认而保留方案键，同路径修复可直接重载，不修改草稿、选区、撤销或磁盘文本，不写配色缓存。

7项新宿主零失败/跳过，覆盖格式/alpha/引用、深浅配对、非法键/值/路径/链接/大小/深度、偏好规范化、同路径重载/回退与排队取消。设备流程执行两次：首次61.493秒因测试setLocalNightMode被AppUiActivity实际偏好恢复而失败；仅将测试改用UiThemePreference并恢复原ui_theme键，主APK未变，第二次93.502秒通过。验证真实设置取消/重建、颜色应用、同路径重载、坏JSON回退及修复、宿主深浅变体、跨标签草稿/选区/单步撤销重做和磁盘不变。零同步/零组件请求，未重复旧套件。浅深两张截图目视确认背景、正文、行号及选区可辨，无新增裁切或重叠。

主APK51,060,774字节，SHA256 58129589…192e3209，已保留数据安装；测试APK940,190字节，SHA256 6d2bb60d…5a771bf。签名、17 DEX/JVM隔离、组件pin/NOTICE及设备摘要通过，继续消费公开Java v11，无新增资产发布。原项目、12份真实模型、旧任务收据和三类偏好保留，原配色目录状态恢复，临时资源及旧APK备份已清理。用法与Slate示例见 docs/product/android-development.md、docs/examples/ide-schemes/；完整证据见 evidence/editor-colors-verification.json、editor-colors-host-tests.xml、editor-colors-device.log。

范围仅为编辑器界面配色。35个editor键中两个补全API/type独立文字角色无对应控件，仅验证不应用；Tree-sitter语言捕获前景/背景/字体属性和局部作用域未接入，词法颜色保留基础方案。前64个目录条目、4KiB元数据、64KiB单JSON、256个definitions、32层JSON及目录内引用限制见参考README。完整移植仍InProgress。

## 项目根目录重命名（2026-11-29）

固定RenameAction.kt原始字节为未编译参考，开放API26+项目根条目的重命名入口。复用保留IO收据和会话路径迁移，保留项目内草稿、Content撤销、选区、导航及展开路径；最近项目键随成功结果迁移。根目录必须是工作区直接拥有的普通项目，使用宿主项目名校验，不覆盖既有目录/链接或孤立目标草稿；根目录不能走条目删除接口，原项目删除菜单保留。同名操作不改变模型。

在模型锁内先校验目标，再清除源/目标两路径缓存并执行文件移动，显式要求重新同步；不迁移或重写旧模型、Gradle rootProject.name、包名/源码字符串/外部引用或历史任务收据。若缓存清理后文件移动失败，原目录保留但模型也可能需重同步。移动前检查活动任务，取得模型锁后再次检查，避免等待期间新启动任务的竞态。重命名工作线程不保留Activity/View，旋转由新Activity消费同一收据。

初次测试代码使用Android编译类路径没有的Files.readString，改成readAllBytes后6项新宿主通过；随后补上等待模型锁期间新任务的复检和第7项并发用例，仅重跑该新类，最终7项零失败/跳过。覆盖真实AtomicFile持久化键的源/目标失效（宿主合成持久化样本，不冒充真实同步）、无关模型保留、草稿/撤销/选区/历史、冲突/名称/根替换/链接/孤立草稿、活动任务、同名不操作及根删除拒绝。

设备只创建临时未同步项目，未写入伪造模型：19.189秒一次通过，以真实模型锁暂停工作线程，确认旋转后仍是进行中的同一操作，再释放锁完成移动；验证取消、草稿/选区/撤销重做、最近键迁移、根相对路径和显式保存至新路径，原路径未被重建，settings.gradle原字节不改。未做额外Gradle同步或旧回归。四个原项目和十二份真实模型摘要全部不变，验证缓存保留。

主APK51,053,806字节，SHA256 5c1265d2…11d54e06，保留数据安装；签名、17 DEX/JVM隔离、组件pin/NOTICE及安装摘要通过。原任务及两类偏好恢复，临时项目/指标和已验证旧任务APK备份清理完成。见 evidence/project-rename-verification.json、project-rename-device-metrics.json、project-rename-host-tests.xml。完整移植仍InProgress，其余代码动作/重构、设计器和运行日志等继续待完成。

## 文件树打开方式（2026-11-29）

固定OpenWithAction.kt原始字节为未编译参考，沿用ACTION_VIEW及*/*系统选择器。独立AndroidX FileProvider只映射files/home/projects/，生成编码的content URI和ClipData，仅授予所选URI读取，不授予写入、前缀或持久权限；检查项目/可读普通文件边界，目录禁用。无载荷复制或磁盘缓存，无组件变更。选中文件有打开的脏草稿时先确认打开磁盘版本，取消/Activity重建不启动；不保存草稿，不新增撤销条目。

4项新宿主覆盖特殊文件名的URI/metadata/磁盘内容、精确只读flags、项目/目录/链接边界、provider路径穿越及不保存/复制。开发时先修复setClipData返回void导致的编译错误；Robolectric用例初始受到跨沙盒静态路径缓存影响，显式重建真实FileProvider并使用清单ProviderInfo初始化后最终4项通过（保留初始日志），没有重跑旧测试。真实APK保持标准AndroidX提供器，不为测试修改权限行为。

新增设备用例9.14秒一次通过：真实系统选择器中点击测试APK接收器，其UID10200与宿主UID10217不同，读取所选文件的原始磁盘字节及包含#/?/emoji的文件名；写入该URI和读取相邻存在文件均被系统拒绝。验证脏文件确认取消/重建、返回后的草稿/单步撤销重做及目录禁用。源码磁盘不变，无Gradle同步或组件请求。接收器仅在测试APK，未进入主APK。

主APK51,052,614字节，SHA256 836b4a42…e3254da4，已保留数据安装。签名、17 DEX/JVM隔离、provider authority/路径映射、组件pin/NOTICE及设备摘要核对通过。4个既有项目、12份模型摘要、旧语言任务/当前任务收据和编辑器偏好保留；临时工程、指标及本轮旧APK备份已清理。详见 evidence/open-with-verification.json、open-with-static-check.json、open-with-device-metrics.json。整体仍InProgress，项目根重命名及其他大项继续待完成。

## Java 语法扩大选区、全选与长选（2026-11-29）

固定FindBiggerRange、JavaSelectionProvider、Locations、IDEEditor和ExpandSelectionAction原始字节为未编译参考。Native AST扫描器保留后序首个命中、方法体/try/finally/顶层类/package特判及Range.isBiggerThan行列包含规则；空节点和无效/合成位置忽略，反向/越界/拆分UTF16代理对拒绝。未找到更大范围返回原范围；某些跨行边界按上游跳级，编译单元末尾注释/空白不保证纳入，没有缩小选择或历史。新增metadata selectionExpansion=ast-v1及language/expand-selection，offset/selectionEnd为UTF16半开区间。

宿主更多菜单接入“扩大Java选区”，要求可编辑Java标签和有效同步模型。以全部打开草稿与原选区作为收据，返回后拒绝光标移动/文档变化的旧结果，切换或重建取消，不改正文/撤销记录。另固定SelectAllAction/LongSelectAction参考，直接接入Sora全选/开始长选：不需组件或同步，全选允许只读，长选限可编辑；真实触摸确定终点，临时模式不跨视图重建保留。GPL原字节、锁清单和许可入口保留。

6022/Corretto17及约55GiB空间预检通过，7项新组件测试（表达式链、方法/try/finally、类/package、无更大范围、CRLF/emoji、缺失节点/错误语法、非法边界及中断）全部通过；源码离线干净重建同一JAR，不重复测试。3项新宿主覆盖真实RPC/身份、收据失效和无效范围拒绝。设备14.078秒一次通过，复用保留真实模型且零同步，验证未保存草稿的字面量→表达式、方法体→方法、移动光标拒绝旧结果、重建取消、全选、真实点击长选，以及所有选区动作不新增撤销记录/磁盘不变。无旧全量回归或本机组件编译。

Java v11 JAR 7,958,337字节（1fd08a23…1d89a522）、对应源码ZIP 2,679,185字节（3168f048…1a57a408）及配置308字节已按本组明确授权公开；50个旧资产ID/大小/更新时间不变，三个资产匿名HTTPS大小/SHA全部匹配，未复跑旧下载UI。690份锁定上游文件、源码包内731份现有third-party文件、固定pin、17 DEX/JVM隔离及安装摘要均核对；新APK保留数据安装。4个既有项目、12份模型摘要、原语言任务/收据和编辑器偏好保留，测试指标及交付后旧任务APK备份已清理；验证项目继续保留。详见 evidence/selection-expansion-verification.json、selection-expansion-delivery.json、selection-expansion-static-check.json。

## Java 注释行与取消行注释（2026-11-29）

固定同一AndroidIDE提交的CommentAction.kt、UncommentAction.kt原始字节为未编译参考，保存GPLv3/作者信息及SHA锁清单；APK构建校验源码库存/摘要和许可，工具页可查看新增NOTICE及许可。宿主用现有Sora Content批量编辑适配：包含选区左右端点的整行，即使右端点列为0；注释逐行在列0加一层//，取消只删首个非空白位置的一层//，保留缩进及其余空格。空行/已有注释参与，不做块注释或语法上下文分析。仅Java可编辑标签提供入口，XML/只读禁用；无需同步或下载组件。

插入前检查整个操作的128Ki UTF16容量，超限不做部分修改；保留CRLF、Unicode及Sora选区跟随和单步撤销/重做。动作期间抑制自动补全/签名触发，不保存磁盘；自动诊断仍用原去抖。4项新宿主测试覆盖包含右端第0列的选区、CRLF/emoji、Unicode缩进/单层取消、非行首斜杠不变、空文档叠加、只读和容量失败不产生撤销记录。仅运行新测试类，未重复旧套件。

新增设备流程10.994秒一次通过：临时未同步工程直接从菜单注释/取消，验证空白/已有注释、选区、CRLF/emoji、单步撤销重做、旋转、跨标签草稿和XML入口禁用；源码磁盘不变。组件/模型无请求或重建，无Gradle同步。已保留数据安装APK，签名、17 DEX/JVM隔离、组件pin、新许可asset及安装摘要均核对；原项目、12份模型、任务收据和偏好保留。临时工程、指标及本轮旧APK备份清理完成，验证缓存留用。见 evidence/line-comments-verification.json、line-comments-static-check.json。

## 空白 final 字段缺失构造器诊断入口

接通compiler.err.var.not.initialized.in.default.constructor：当前文件诊断通过草稿/文件身份校验后，定位到诊断所在类，进入既有constructor-fields选择器及generate-constructor预览。空白final必选，其余实例字段可选；只改草稿，不保存。复用已有v10 SHA固定JAR，无新组件版本、构建或源码复现，也不重复旧组件/宿主/设备回归。

新增1条设备用例复用保留真实模型且sync_ms=0：光标先置于另一个类，从真实编译诊断定位嵌套泛型类，检查必选final和排除static/已初始化final/未选字段，验证预览取消/应用、CRLF、单步撤销重做和生成后零诊断。首次11.491秒在生成完成后，被测试将既有LF前缀误计入新代码的断言阻断；修正为仅检查追加块并只重组测试APK，第二次14.405秒通过，主APK和组件未改。未扩大回归范围。

新主APK 51,047,373字节，SHA256 8d6fa46b…848865d0，已保留数据安装。4项目/12模型摘要（含隔离缓存）、原语言任务、旧任务收据、源码磁盘及偏好均保留；仅清理本轮指标和已过交付核验的两个任务APK备份。v10覆盖方法三资产已明确授权公开，47个旧资产未变，匿名下载大小及SHA全部匹配。见 evidence/missing-constructor-verification.json、override-methods-published.json、override-methods-public-download.json。整体仍InProgress，其他代码动作/重构、设计器及运行日志等待完成；未提交或推送。

## 选择覆盖继承方法

固定同一上游提交的OverrideSuperclassMethodsAction.kt和JavaParserUtils.kt原字节为未编译参考。原javac解析有名普通类/嵌套类继承方法，以替换接收类型后的擦除参数签名标识重载，排除final/static/private、本类已有及直接Object方法；支持泛型、递归/交叉边界、协变返回、varargs及跨包public/protected。具体方法保留checked throws并合法委托super或直接默认接口；抽象方法生成void空体、boolean false、数值/char 0、引用null，含TODO，业务逻辑由用户填写。生成public全限定签名/Override，不复制其他注解。最多1000候选、100选中方法、128Ki UTF16；复杂冲突、捕获/未解析类型、匿名类/interface/enum/record暂不支持。

菜单与language/overridable-methods、language/generate-overrides线路已接通，metadata overrideGeneration=methods-v1；复用预览/取消、全部打开草稿收据及原子插入，不保存、不改imports或旧正文，保留CRLF/缩进/选区及单步撤销重做/重建。6022初版9项新组件测试通过后，增加300方法列表和final接口别名过滤，最终10项通过，含实际编译执行生成结果；对应源码干净离线重建JAR一致，--build-only未重复测试。另1项新宿主RPC及21.209秒的1条新设备流程通过，未同步Gradle，未重试设备流程，无旧全量回归。

主APK 51,047,373字节，SHA256 df38d9e5…c7c758710，保留数据安装；签名、17 DEX/JVM隔离及安装摘要一致。v10 JAR 7,954,263字节（806343fc…9801e6d0）、对应源码ZIP 2,662,165字节（e5d3020e…e84da69）及配置308字节已备妥；47个现有release资产中无名称冲突，公开发布及三资产匿名HTTPS大小/SHA核验已完成，47个旧资产ID/大小/更新时间不变；未复跑旧下载UI。静态交付核对三个大小/SHA、固定配置、源码ZIP内724份现有third-party文件均匹配；685份锁定上游源文件保留。见 evidence/override-methods-delivery.json、override-methods-verification.json。

范围更正：固定上游GenerateRecordConstructor处理普通类未初始化的非static final字段，并非Java record语法。此前历史段落“record缺失构造器”以此更正为准，其诊断入口已在后续轮次完成；见 evidence/missing-constructor-scope-audit.json。

## 按字段生成 toString()（2026-11-28）

交付补记：v9三个新资产已按授权公开到原ide-components release，44个旧资产ID/大小/更新时间不变；三资产匿名HTTPS大小/SHA256核验通过。未重复旧下载UI及生成器用例；见 evidence/to-string-published.json、to-string-public-download.json。以下保留开发阶段记录。

固定同提交GenerateToStringMethodAction.kt原始字节为未编译参考，原javac枚举当前有名普通类/嵌套类实例字段，JavaPoet生成全限定Override/String的public零参方法，按声明顺序输出ClassName[field=value, other=value]。final可选，排除static/继承字段，必须至少选择一个字段；沿用原Java拼接语义，null显示null、数组显示对象标识，不扩展数组元素。不替换本类已有零参方法（含abstract），继承final方法时拒绝，带参重载不阻止生成。复用构造器的新增诊断比较，候选仍在同一源码/草稿/类路径中分析；只插入缓冲区，不保存、不改imports/旧正文。字段选择/预览复用收据及取消，确认修改保留CRLF、宿主缩进、正文选区及单步撤销/重做/重建；最多100字段/128Ki UTF16，匿名类/interface/enum/record未覆盖。

6022 Linux/Corretto17与约55GiB可用磁盘预检通过，6项新组件测试全部通过；其中远程系统javac实际编译并执行生成结果，验证字符串/整数/布尔/null/char数组对象标识及字段顺序。对应源码在6022干净离线重建同一JAR，--build-only不重复测试。本机只消费固定JAR，新增1项真实RPC宿主验证未保存泛型类型、字段选择、身份和生成后零诊断，APK组装/签名及17 DEX边界检查通过；无本机组件构建、容器或7022替代。

新增设备用例最终211.272秒通过，其中真实Gradle同步189074ms；覆盖草稿中追加的隔离类、字段选择、final/static/未选字段、两级取消、全限定方法、CRLF/正文选区、单步撤销重做/重建、选择器重建取消和生成后零诊断，原磁盘文本不变。先尝试复用现有模型，但没有找到可直接使用的有效Java上下文，才创建隔离工程真实同步，没有手写/伪造模型。第一次instrumentation在正文前发生系统启动ANR，虽然主/测试包DEX优化均Success；记录退出原因并确认原项目/模型/任务/偏好未变后，同一APK/同一用例第二次通过，未重建或放宽断言。期间主入口启动-W等待绘制超时，未算作启动测试通过。本阶段只有1条新设备用例、2次执行，不把重试计为新能力；v8发布仅匿名核验三资产，未复跑旧下载界面或全量套件。

保留ui-to-string-3dffee38-7028-4340-be02-31eb707dd759隔离项目（328KiB）与8a7fa451…c832dc真实模型（20KiB）供余下Java功能复用；Demo.java仍为磁盘原文class Demo {}，测试类只在草稿中。已清理指标及本轮完成任务，恢复先前任务收据；原3个项目、11份模型SHA和旧语言目录均保留，编辑器偏好已恢复。后续先readForLanguage核对指纹/工具链，模型有效就不重新同步，不删除该验证项目后再创建；缓存清单见 evidence/java-validation-fixture.json。

最终主APK 51,043,397字节，SHA256 3cde38538ba714fafa04acec556e856e174ca3991b3e0b8ae17d9cd70c2ba822，保留数据安装，安装摘要与候选一致。Java v9 JAR 7,941,578字节（19807de9…75d12a1）、源码ZIP 2,644,160字节（bd58e504…68372e3）及配置307字节已备妥；只读核对release现有44个资产，新名称未占用，尚未上传。见 evidence/to-string-delivery.json、to-string-verification.json 和 to-string-release-preflight.json。整体仍InProgress，覆盖父类方法、record缺失构造器、其余重构、设计器和运行日志等继续待迁移；未提交或推送，保留既有脏改动及七个X11子模块。

## 按字段生成构造器（2026-11-28）

交付补记：用户明确批准后，v8 JAR/对应源码ZIP/固定配置已发布到原ide-components release，41个旧资产ID/大小/更新时间保持一致，三资产匿名HTTPS重新下载大小及SHA256全部匹配。按减少回归要求，不重复旧下载UI/构造器设备用例；保留此前私有组件上的设备功能验证，未声称v8设备正常公开下载验证。已删除不再需要的v7旧APK备份，设备私有v8组件保留。见 evidence/constructor-published.json、constructor-public-download.json。以下为开发记录。

固定同提交GenerateConstructorAction.kt原始字节为参考，原javac枚举当前有名类/嵌套类实例字段，JavaPoet生成public构造器，按声明顺序放入选中参数并执行super()/this字段赋值。排除static/继承字段及声明时已初始化的final；空白final预选且不可取消，服务再次检查全部选中。拒绝重复擦除参数签名（含泛型/varargs），要求可访问的非泛型父类无参构造器，替换父类泛型throws。候选在相同源码/草稿/类路径中再分析，拒绝新增编译错误，覆盖移除隐式无参构造器造成的调用方错误。字段选择和预览复用既有收据/取消/原子编辑，保留CRLF、缩进、正文选区及一次撤销/重做，不写磁盘。最多100字段/128Ki UTF16。JavaPoet通过生成编译视图增加emitConstructor名称参数，原上游源码不改。

6022 Linux/JDK17、约55GiB可用磁盘及内存预检通过；仅9项新组件测试全部通过，源码远程干净离线重建JAR字节一致，--build-only未重复测试。1项新增宿主真实RPC验证未保存泛型类型、必选字段、身份、父类throws和生成后零诊断；本机仅消费预编译JAR和组装APK，未构建组件或启动容器。新设备流程405.540秒一次通过，其中真实Java Gradle同步363354ms；覆盖未保存新增字段、必选final不可取消、static/已初始化final/未选字段排除、父类throws、两级取消、CRLF/正文选区、单步撤销重做/页面重建、选择器重建取消、生成后零诊断及磁盘源码不变。针对上轮冷启动ANR，在本轮用例前对已安装主/测试包做系统DEX优化，两项Success，本轮未重试、未重启模拟器或清应用数据。v7公开交付仅做三资产匿名下载摘要核验，无旧UI/全量回归。

主APK 51,040,833字节，SHA256 e2353097b9553739ba022a2a73b8f778d34248d1a42c46f3f4505065cde5d25b；测试包1,113,176字节，SHA256 191a0eb3e0461fd1ea1137bf3ed3bb17afd7412ffca7ba7330d58d66f4099724。签名、17 DEX/JVM组件边界及设备摘要一致，保留数据安装。Java v8 JAR 7,933,862字节（7e17a85d…c6873c63）、对应源码ZIP 2,635,660字节（783110bd…9f26b63c）及配置307字节已备妥；只读核对release现有41个资产，三个新名称未占用，尚未上传。详见 evidence/constructor-delivery.json、constructor-verification.json 和 constructor-release-preflight.json。

有名类字段构造器之外的record缺失构造器、toString、覆盖父类方法及其余重构仍待迁移；本轮不生成空参数构造器，不处理匿名类/interface/enum/record、泛型父类构造器、非static成员父类或“空白final+实例初始化块”。整体仍InProgress，未提交或推送，保留原有脏改动和七个X11子模块。

## 按字段生成 Getter/Setter（2026-11-28）

交付补记：用户明确批准后，v7三个资产已发布到原ide-components release，38个旧资产ID/大小/更新时间保持一致，匿名HTTPS重新读取的大小及SHA256全部匹配。按减少回归要求，本次不复跑未改动的下载界面或已有Getter/Setter设备用例；设备功能证据沿用此前私有组件验证，未将其描述为v7设备正常公开下载验证。已移除不再需要的v6旧APK备份，原设备私有v7组件保留。见 evidence/accessors-published.json、accessors-public-download.json。以下为开发记录。

固定同提交 FieldBasedAction/GenerateSettersAndGettersAction 两个Kotlin参考文件，保留原字节及许可证，不编译Android绑定引用。新native accessor-fields/generate-accessors RPC使用原javac类型和已有JavaPoet，先枚举当前类声明的实例字段，勾选后重新分析并生成预览。遵循上游getX/setX命名（boolean也用getX），方法体直接读写this字段；final仅getter，排除static/继承字段，保留已有及继承的相同擦除签名。支持泛型、嵌套类型、全限定名称、CRLF和宿主缩进；最多100字段/128Ki UTF16。空/过期选择、名称冲突或未解析类型拒绝生成，不改imports或旧正文。菜单仅可编辑Java文档启用，沿用真实模型、全部打开草稿收据、取消和私有进程组；字段选择/预览重建取消，应用可单步撤销/重做，不自动保存。本轮不处理interface/enum/record或自定义命名；其余原有生成/重构仍待接入。

6022在线、JDK17及约55GiB可用空间核对正常；仅7项新组件测试全部通过，源码远程干净离线重建字节一致，--build-only没有重复测试；未在本机编译组件或启动容器。1项新宿主真实RPC测试通过（未保存泛型类型、字段选择、身份及生成后零诊断），新APK签名/17 DEX/组件隔离和设备摘要通过。首次本机组装被默认JDK11拒绝，显式使用现有Corretto17后成功，无全局环境修改。

新设备流程276.455秒通过，其中真实Gradle同步220855ms；覆盖未保存新增字段、勾选/未选字段、final/static、选择和预览取消、实际方法体、CRLF/正文选区、一次撤销/重做/页面重建、选择器重建取消及生成后零编译诊断，磁盘源码不变。首次instrumentation在功能步骤/工程创建前被系统启动ANR终止；记录退出原因并确认无测试工程后，对已安装主包/测试包执行系统DEX优化，两项均Success；同一用例第二次通过，没有重编译APK或放宽断言。本轮只有1条新设备用例、2次执行，不将重试算成新能力；另有v6公开下载的31.531秒既有导入冒烟，无额外Gradle同步或旧全量回归。

主APK 51,037,817字节，SHA256 31f6230c78230651da4c7296f58a64e067c6d5faf9c442675387bd00002e1d4b，已保留数据安装。Java v7 JAR 7,923,531字节（91b5e271…6cc18b4）、对应源码ZIP 2,626,150字节（8ba182c6…90881ea）及配置307字节已备妥。只读核对release现有38个资产，三个新名称未占用；尚未上传，待本组三资产公开发布授权。详见 evidence/accessors-verification.json、accessors-delivery.json 和 accessors-release-preflight.json。未提交或推送，保留既有脏改动和七个X11子模块。

## Java 实现继承抽象方法（2026-11-28）

交付补记：用户明确批准后，v6三个新资产已发布并通过匿名HTTPS大小/SHA256核验。移走私有JAR并确认v6 archive/part不存在后，原安装APK实际正常下载组件，状态VERIFIED且安装/下载SHA均为44d791f5…190b92d6；仅复用无需Gradle同步的导入动作冒烟，31.531秒通过，没有重新执行生成器全流程。测试工程和私有副本备份、51,031,029字节旧APK备份已清理，原3个项目、11份模型和旧语言任务保留。见 evidence/implement-methods-published.json、implement-methods-public-download.json、implement-methods-public-device.json。以下保留开发阶段记录。

新增菜单“实现抽象方法”和当前文件 compiler.err.does.not.override.abstract 诊断动作。固定同一 AndroidIDE 提交的 JavaPoet 及原 Rewrite/工具参考，共新增20份上游文件锁定；原字节不改，只在生成编译视图强制 java.lang 全限定输出，避免同名类型遮蔽。使用 asMemberOf 替换继承泛型，处理方法泛型/递归交叉边界、重载、协变返回、数组和 varargs；生成 public override，省略 checked throws，方法体抛 UnsupportedOperationException 占位。仅支持类/嵌套类/匿名类的继承方法，跳过已有及默认实现，不改写自身 abstract 声明，不支持 interface/enum/record 和冲突/未解析签名。

复用预览、全部打开草稿身份收据和原子编辑，确认后仅插入，保留 CRLF、宿主缩进、正文选区和单步撤销/重做，不改 imports、不格式化旧正文、不保存。最多100方法、128 Ki UTF16。新增 metadata codeGeneration=abstract-methods-v1 和 language/implement-methods RPC。annotations 仅 compileOnly；JavaPoet 不进入宿主 ART。

遵照减少回归要求，仅运行6022的11项新组件测试、本机消费固定JAR的2项相关宿主测试，以及104.772秒的1条新设备流程，无旧全量重跑。设备覆盖真实同步、未保存泛型接口增加方法、菜单预览取消/确认、选区、单步撤销/重做/重建、诊断入口及生成后零编译诊断，两个源文件磁盘不变。对应源码在6022干净离线重建，JAR字节一致，使用 --build-only 不重复测试；未在本机编译组件或启动容器。修复开发阶段的JavaPoet公开API、泛型边界替换和java.lang遮蔽问题；源码复现初次缺annotations仓库缓存，统一仓库配置后通过。构建后SCP中断仅恢复取回原作业，没有重新构建。

最终主APK 51,033,169字节，SHA256 4980cc2fd07362514908f3fb752ee15fc111e8223997ccff84bc84004de03185；测试APK 940,190字节，SHA256 0283d9eec573a3d38c4396885c6ee378acf737805c82deaf9a744c22261e33be。签名、17 DEX、组件边界及安装摘要均核对。测试工程/模型/任务已清理，3个原工程、11份原模型摘要和旧语言任务保留，恢复旧任务收据；私有组件及旧稳定APK备份留到公开交付验证后。

Java v6 JAR 7,914,854字节（44d791f5…190b92d6）、对应源码ZIP 2,614,692字节（79903da6…f076c55）和固定配置307字节已备妥。只读核对目标release现有35个资产，本组三个名称未占用；尚未上传，待本组三资产公开发布授权。详见 evidence/implement-methods-verification.json 和 evidence/implement-methods-delivery.json。整体仍InProgress，其他生成/重构、设计器、运行日志等继续待完成。未提交或推送，保留既有脏改动。

## 本轮已完成

- 固定 AndroidIDE 77ee1a3 与其 Sora ce8de8e 原始源码。
- 将原 EditText 编辑器替换为 Sora 内核，接入宿主主题、固定行号、选择、撤销及重做。
- 以文档缓冲区保留标签切换和旋转期间的撤销记录；释放旧编辑器的监听器。
- 保留输入长度限制并处理 emoji 边界、UTF16 光标、异步布局后的滚动恢复。
- 接入临时词法颜色，兼容 CRLF、CR、LF；未冒充项目语义能力。
- 保留上游许可、增加工具页许可入口和编译时 SHA256 校验。
- 正常 assembleDebug 已通过；39 项宿主测试及16项 Sora 上游测试通过。设备测试代码编译通过，未安装测试 APK、未执行设备测试。

验证命令与结果见 evidence/sora-verification.json。产物保持 termux-app_apt-android-7-debug_arm64-v8a.apk，47,962,926 字节，非 testOnly，最低 API21。标准 CMake 自动应用的七处嵌套子模块源码补丁已在构建后恢复，没有留下嵌套源码改动。

## 正在继续

固定上游 Java 语言服务与 Gradle tooling 的独立构建已通过（357项构建任务），包括定制编译器和资源/索引/模型模块。stdio 元数据及初始化状态请求成功返回；EOF 后进程未在10秒内退出，测试子进程已清理，宿主必须实现明确的关闭与超时回收策略。完整语义模块尚未接入 App，见 evidence/upstream-dependency-build.json。上游初始化适配须避免自动执行 ToolsManager，遵循本变更的 native 环境约定。

## 尚未完成

完整 AndroidIDE 编辑器动作与设置、真实 Gradle 项目模型、平台/资源索引、Java 补全/签名/定义/引用/诊断/重构、XML 语义服务、布局预览和已有设计器、项目管理的缺失能力及运行日志仍待移植。不得将当前 Sora 内核接入描述为完整移植完成。

仓库缺少严格 Harness 脚本，未宣称严格门禁通过。产品文档一致性仍 Pending，未归档。

## 后续实施：真实 Gradle 模型同步

- 从固定提交导入 tooling/api/model/events/impl/builder-model-impl、utilities/shared/build-info、logging/logger、xml/dom 和 JAXP 共2316个上游文件，构建时校验原始 SHA256。
- 原 JVM tooling 服务已进入宿主构建和 APK assets，附 SHA256，按需原子提取至私有目录；不进入 ART、不执行原 AndroidIDE 环境初始化、不修改现有 Termux 工具链。
- 工作区更多菜单新增“同步 Gradle 项目”，通过原有前台任务服务运行项目自己的 Wrapper，保存真实模型，包含模块、任务、源码、依赖和 Android 变体/SDK 引导类路径。
- 接通原服务客户端回调、日志轮转、取消与 shutdown；超时后只回收经 runner 身份检查的任务私有进程组。
- 修复实测发现的接口命名前缀和枚举线路格式差异；补齐 JAXP 包内解析资源，避免发生 MissingResourceException。
- 46项宿主相关测试及1项 JAXP 资源测试通过；其中宿主模型适配器直接启动真实上游服务，验证两模块项目，不以模拟结果代替项目模型。独立 Android 模型测试也通过，取到 debug 变体、引导类路径、源码集、依赖库和变体产物。
- 标准 assembleDebug 和设备测试代码编译通过，未安装任何 APK。模拟器确认 IDE 标签及欢迎页显示、native JDK17运行正常；后续 UI及组件传输连续超时，完整 native 同步链路尚未验证。未完成的临时组件传输目标已清理并确认不存在。

详细记录见 evidence/tooling-verification.json 与 evidence/tooling-review.yaml。用户安装的是前一版 Sora APK；本次新增的同步入口需要安装新产物才能在界面验证。完整移植仍为 InProgress，Java/XML语义服务、索引、完整编辑器动作/设置及设计器未完成，不标记整体完成。

## 项目模型持久化与组件分发规划

用户已安装 tooling 版本，继续原批准范围。同步成功时额外保存应用私有的项目模型；键使用规范化项目路径摘要，跨任务保留，避免任务历史清理影响后续索引。采用进程级锁和 AtomicFile，读取验证模型身份及缓存协议，限制16MiB。尚未接通语言服务消费或 Gradle 配置变更检测，不据此宣称语义功能可用。

4项定向测试通过：2项持久化测试和2项原有 tooling 模型测试（包含真实服务）。设备在线但 UI dump、shell 命令间歇超时，任务状态只读到旧 build 成功记录，不能作为新同步通过证据。未安装 APK。

新增按需组件请求的独立规划在 ide-on-demand-components，状态待确认；没有移除现有内置 JAR，没有上传或发布组件，也没有代码推送。

## tooling组件化交付

新增范围ide-on-demand-components已获批准并完成代码与主机测试，标准APK46,335,908字节，相较原tooling版减少15.65MiB；组件及源码已发布并重新下载校验。详细记录见相邻变更的progress.md和evidence。语言服务完整移植仍未完成，设备ANR和同步回归待继续，未归档。

## 人工安装后的设备回归与模块上下文

首次按需组件下载及真实 native Gradle 同步成功：VerifyWelcome，任务8b5c445c-d5f4-4778-982e-2d2631b832af，得到根Java模块和:app Android模块、debug/release变体、android-34平台类路径；Gradle配置约6分50秒。第二次同步直接显示组件100%，任务af8abbf7-fbd1-49ab-9b56-e315f38f0073，点击取消后状态cancelled，runner/tooling/私有Gradle进程均已退出，18,168,770字节组件保留。未进行设备断网测试，不将缓存命中等同于断网验证。此前ANR原因仍未定位。

新增IdeModuleContexts，从固定上游服务返回的原模型提取模块源码、编译类路径、Android平台及资源目录；处理依赖环、路径归属、生成目录和错误模块引用。同步时将languageContexts写入任务及持久化模型。真实宿主AGP模型、真实设备模型和真实两模块服务集成测试共7项通过。当前安装的APK尚不含此适配层，不能声称新层已完成设备运行验证。

语言服务消费者、索引及配置失效检测仍未接通；Java/XML补全、方法跳转、诊断和设计器仍未完成。未归档；严格Harness门禁仍Unavailable。

本次标准assembleDebug通过，54项IDE宿主回归测试零失败。交付APK 46335904字节，SHA256 6d349ece7fdefe6db3e2d4387959d91c135e760d87054b39882d2a2a336879d9，未自动安装；新增模块上下文需下次人工安装后验证。构建引入的七个嵌套子模块补丁已恢复。

## native Java 语义子集、类索引与配置失效检测

- 固定导入原 javac/消息生成器、Google Java formatter、三个 AST visitor 和 ClassTrie/JAR 读取器，保留原源码摘要及许可。服务使用已有 native JDK17，按 SHA 固定 URL 下载，不进入 ART 或主 APK。
- 宿主更多菜单接入手动补全、源码定义/引用、已绑定方法签名、诊断和可撤销 Java 格式化；未保存文档参与分析，结果核对文档版本与项目身份。索引可查询模块源码文件主名称、依赖及平台类。
- 增加本地 Gradle 输入内容指纹和工具路径身份；配置失效后拒绝语言请求。Android 模块的平台类路径不再混入依赖模块较高 compileSdk。外部脚本与组合构建的完整输入覆盖尚未完成。
- 修复 Sora 异步布局开始前撤销造成的竞态：提前标记未就绪，按布局就绪状态排队撤销/重做及语义修改，换文档或销毁时清除队列。
- 70 项 IDE/设置宿主回归零失败，其中 macOS 跳过 1 项 Linux 进程组测试。11 项 Java 组件测试在 macOS 和 Linux 通过；设备 native JDK 完成八项协议操作、正常关闭及私有进程组取消/无关进程保留验证。
- macOS APK preBuild 改为校验 API 组件固定目录，Linux 原生组件重建保留为显式 generateApiCli 发行任务。最终 APK 显式关闭 ABI 注入造成的 testOnly，未自动安装。初始七个脏子模块的状态和 diff 摘要均未变化。

组件和源码的最终摘要、发布下载验证及 APK 摘要以 evidence/java-language-verification.json 为准；设备探针与审查分别在 java-native-device.json、java-native-cancellation.json 和 java-language-review.yaml。增加 tools/ide/verify-java-component.py 从对应源码包独立重建并核对 JAR 摘要。

该阶段仅为原编译器与 visitor 的语义子集，不是完整原 JavaLanguageServer。新 APK 的宿主界面端到端回归等待人工安装；自动补全/诊断、导入与代码动作、依赖源码导航、完整重载/构造器处理、XML、资源索引、设计器、任务变体界面、搜索/Git 和运行日志仍未完成。完整移植保持 InProgress，产品文档 Pending，未归档。

最终 Java 组件 SHA256 为 7748b4d61d150b04d06fc37dc35c42cdec9b2b43c20f11e972e1364f002cfce1，7,768,165 字节。固定 Corretto17.0.10 镜像的 Linux 离线源码重建与 macOS 摘要一致，11 项测试零失败且零跳过；源码 ZIP 摘要为 5f35672885399506594013402539c82620b95ef5f827c2dd75a9e440419e0520。

最终 APK 46,561,651 字节，SHA256 为 89c1cae9a0831bd1d506f37cdd478973bff27bb3b554920b4d85660faadfb4ee，minSdk21/target28、ARM64、非 testOnly，签名校验通过。标准文件保存在 app/build/outputs/apk/debug/。未自动安装、未提交或推送本轮代码。

两台远程编译机在 SSH 认证前断开或超时，未使用用户密码；本阶段 JVM 组件已改用现有 Colima Linux 隔离构建。向 jiaxinchen-max/termux-app-packages 的 ide-components release 上传三个新 SHA 文件的动作被自动审批审查拒绝，要求用户明确授权该外部发布目标，上传未执行。组件待发布，因此新 APK 的 Java 操作下载入口尚不能完成，公开下载校验与完整 UI 回归仍待继续。未修改原 tooling 发布资产。

用户明确授权后，以上三个 Java 资产已发布，未覆盖旧资产。公开 URL 无认证重新下载的字节、大小和 SHA256 均与本地交付一致，见 evidence/java-public-download.json。Java 组件下载阻塞已解除；完整宿主界面回归仍需人工安装新 APK。

## native XML 手动格式化

从相同固定提交导入原 XMLFormatter/XMLFormatterDocument/XMLBuilder 与 Edits.kt 共4个原始文件，构建时逐字节核验，补齐 GPLv3/EPL2 许可。XML 薄组件复用已发布 tooling 中的 DOM/JAXP，共49,585字节；Manifest 和宿主 pin 同时固定 tooling 的 SHA256，不将解析器重新打入 APK。

新增“格式化 XML”菜单：操作当前未保存缓冲区，不写盘，可整体撤销，无需同步项目；沿用语言请求的文档快照、取消/旋转回收和私有进程组。适配层保留 string/item、混合文本、CDATA、xml:space 内部原始内容，并严格比较格式化前后的数据与结构。无效 XML、DOCTYPE/外部实体及超出长度/深度/节点限制的文档拒绝处理。固定属性换行策略解决原格式化器第一次与第二次缩进不一致；原源码未修改。

验证结果：73项IDE/设置宿主回归零失败，跳过1项Linux专用测试；最终XML pin/RPC定向2项通过。XML格式化/协议7项在主机与固定Corretto17.0.10 Linux环境通过。独立对应源码包的首次在线下载依赖、测试和重建通过，Linux离线重建摘要一致。设备native JDK对未保存资源文本格式化、幂等、错误恢复、EOF/shutdown和私有进程组取消/无关进程保留验证通过。工具链测试夹具已固定df探针并补测空间不足分支，避免依赖宿主波动的剩余空间。

最终XML JAR SHA256为375f90b62f5e308dbb6b129277f15c5d5dbdbec4a675fdc27e43ebcf27dfaed4；对应源码ZIP摘要1854ca1ec2ff619bbf83bf88b2760611d687db28f3b1bf80271141955aa7f805。APK48,786,849字节，SHA256为a08a25096344a46001d55c59094f4c00025f8168f94af9f8c5442c6501f56c09，minSdk21/target28、ARM64、非testOnly，签名验证通过。未安装、未提交或推送本轮代码，七个初始脏子模块状态与diff摘要保持一致。

XML新增三个SHA资产的发布被自动审批审查拒绝：此前用户明确批准的三个载荷为Java组件，审查要求对本轮XML JAR/源码ZIP/配置另行明确授权。XML上传未执行，已发布Java资产保持可用；新APK的XML入口需XML组件发布后才能下载执行。详情见evidence/xml-language-verification.json、xml-source-reproduction.json、xml-native-device.json、xml-native-cancellation.json及xml-language-review.yaml。

当前仅固定选项的手动整文件XML格式化，完整XML补全/资源索引、设计器、自动Java交互、代码动作、任务/变体界面、项目搜索/Git和运行日志仍未完成。新APK需要人工安装后执行完整界面回归。完整移植仍为InProgress，产品文档Pending，严格Harness仍Unavailable，未归档。

用户随后明确授权本轮XML三个资产。XML JAR、对应源码ZIP和固定配置已新增到ide-components release，未覆盖Java/tooling资产；公开URL无认证重新下载后逐字节、大小及SHA256核对通过，见evidence/xml-public-download.json。XML组件发布阻塞已解除，当前APK中的Java/XML固定下载入口均有匹配资产。下一步需要用户人工安装上述最新APK，再验证宿主首次下载、格式化、撤销及旋转/取消完整链路；尚未进行自动安装。

## 远程构建约束与跳转历史

用户要求今后组件不在本机编译，远程编译机未启动/不可达时停止，禁止用本机容器回退。6022重启后SSH恢复，已在独立用户目录准备Corretto17.0.10+7与Gradle8.7，未修改远程系统JDK或其他项目。7022继续保留termux-packages用途。

新增tools/ide/remote-component.py：先检查远程SSH/Linux/JDK17、磁盘和包含cgroup限额的可用内存，再上传固定上游校验后的最小源码包；Gradle单次进程、2个worker、1536MiB堆，组件测试成功后核对并回传JAR/日志/测试报告。SSH失败立即退出，无本机回退。首轮插件源下载超时后，改为优先Maven Central并复用固定插件文件，未启动本机容器。

6022实际完成XML基线构建，7项测试零失败、零跳过；回传49,585字节JAR，SHA256为375f90b62f5e308dbb6b129277f15c5d5dbdbec4a675fdc27e43ebcf27dfaed4，与已发布pin完全一致，无需新增发布资产。

本机宿主测试已移除tooling/Java/XML serverJar依赖，改用tools/ide/fetch-components.py获取/复用固定SHA的预编译JAR。根Gradle任务图阻止本机语言组件及API CLI组件编译/测试，源码复现工具也在本机拒绝运行。dry-run拦截、连接失败即停止分支均验证；宿主回归及APK日志没有任何下载组件构建任务。规则已写入根AGENTS.md，详细证据见evidence/remote-build-verification.json。

宿主增加定义/引用/诊断跳转后的返回、前进菜单，项目内最多保留50个位置，记录文件/UTF16光标/滚动位置；失败或过期的异步打开不消耗历史，新的跳转清除前进分支。历史随编辑会话保留旋转，离开项目清空。已有未保存缓冲区不重新读盘；修复同文件跳转时旧编辑器重复capture覆盖目标光标的问题，并保留待布局完成后的定位状态。

77项IDE/设置宿主测试零失败，跳过1项Linux专用测试，其中导航历史4项通过。宿主app模块清理后正常构建APK，46,472,279字节，SHA256为78632ec5ef7a770c2300671c50f93bff1c935bb64c0bf654b6afae616979f1e0；minSdk21/target28、ARM64、非testOnly、签名验证通过。未自动安装，未提交/推送；七个初始脏子模块的diff摘要保持一致。导航界面和旋转完整链路仍需人工安装后验证，见evidence/navigation-verification.json。完整移植仍为InProgress。

## 本地安装授权、启动修复与语言界面回归

用户已明确允许代理直接安装本地APK，根AGENTS.md已更新；历史阶段的人工安装说明仅记录当时状态。实际向Pixel_Fold_API_35（emulator-5556，API35）执行adb install -r，保留应用数据。

安装后发现上轮78632…APK启动崩溃：ide-index引入Guava Android变体，缺少Termux socket初始化使用的MoreFiles/RecursiveDeleteOption。索引模块改用宿主原有24.1-jre，app依赖解析拒绝Android变体；新增verify-host-apk.py解析真实DEX类定义并检查组件边界。旧APK作为负例失败，新APK通过，设备安装包SHA与本地产物一致。

当前APK为48,730,202字节，SHA256 ad95fa4f17eda939beb73bc5fabfb0e9517a7b48b750707aeb217d13b00c5254，标准路径app/build/outputs/apk/debug/termux-app_apt-android-7-debug_arm64-v8a.apk。此前78632…产物已被替代，不再作为交付。Guava修复后77项宿主回归零失败，跳过1项Linux专用测试。

新增真实TermuxApplication设备测试，避免测试Application掩盖启动失败。Java/XML均经真实菜单调用native组件，修改未保存缓冲区、Activity重建保留、撤销还原、磁盘文件不变；XML混合文本/emoji/实体保持。首次UI运行前只有tooling缓存，实际下载Java/XML并核对固定SHA。修正测试菜单文字点击及空contentDescription处理后，3项设备测试全部通过（9.247秒）。

一次复跑遇到进程启动ANR，同期系统Google服务/蓝牙连续ANR且ADB查询超时；ADB重连无效，同一AVD跳过快照冷启动后恢复，未清除数据。该次启动ANR根因未确定，不将系统蓝牙错误归因于App。当前6022非交互认证拒绝，后续SSH连接超时，已停止组件工作，未启本机容器或重编组件。

证据见evidence/host-device-verification.json及host-device-instrumentation.log。完整Java语义菜单、导航历史界面、真实旋转中取消、XML补全/资源索引和设计器等仍未完成；完整移植保持InProgress，未提交或推送。

## Gradle 任务与模块变体入口

6022重新认证后SSH、Corretto17.0.10+7、磁盘及内存检查通过。本轮只修改宿主，未编译或发布任何JVM/API组件，未启动本机容器。

新增IdeGradleTargets解析原tooling模型；更多菜单支持任务筛选和模块变体选择。构建APK按原元数据选择当前已同步应用变体的assemble任务，不再固定assembleDebug；使用原androidType区分应用和库，普通Java/库任务从任务菜单执行且不要求APK。所选路径作为单独argv传入项目Wrapper，日志显示实际任务。

执行前服务核对配置指纹、工具身份、同步时间及目标归属；确认后配置变化时拒绝启动。选择变体时携带其他模块既有选择重新初始化原tooling，明确选择未被采用则失败；成功后替换模型和语言上下文，失败保留旧模型，常规同步沿用已选变体。

79项IDE宿主回归零失败，跳过1项Linux专用测试；最终项目类型修正后6项定向回归全通过。包括真实预编译tooling的两模块Java模型及AGP8.6.1 Android应用release模型，验证真实变体、任务和语言上下文；14项脚本测试覆盖参数隔离、非法选项、非零退出和普通Java任务不依赖Android工具。

设备端初次同步约19秒通过，菜单已向原服务提交{:app=release}。第二次同步等待期间向JVM发送诊断SIGQUIT，输出混入stdio造成Missing Content-Length，此轮无效。随后模拟器反复ADB超时；无窗口重跑出现UI无焦点，WindowManager确认SystemUI ANR对话框抢占焦点。未获得完整任务/变体端到端通过，已停止受阻重跑；不得将编译通过的设备用例描述为运行通过。蓝牙临时关闭及无窗口启动仅用于环境排查，恢复结果另记证据。

本轮最终APK 48,730,202字节，SHA256 a2de3fe7be946ef694a97306401e287145d0e1f4108916b5edf4397858a9a97e，标准路径app/build/outputs/apk/debug/termux-app_apt-android-7-debug_arm64-v8a.apk。DEX必需类和组件隔离检查通过。详见evidence/gradle-targets-verification.json。完整移植仍为InProgress，XML语义/资源索引、设计器、自动Java交互等仍未完成，未提交或推送。

最终APK已adb install -r安装，设备base.apk的SHA256与a2de3f…本地产物一致，非testOnly且签名校验通过。已恢复同一AVD可见界面及蓝牙原状态（bluetooth_on=1），正常主入口启动成功；本轮ui-gradle测试项目已全部清理，三个原有项目保留。设备任务/变体完整链路仍为Pending。

## 任务/变体设备验证闭环

同一最终APK（a2de3f…）在可见、已解锁的Pixel_Fold_API_35上完成任务/变体端到端用例，235.227秒、零失败：原tooling得到debug模型，菜单切换release并成功重同步，Activity重建后保留release，实际执行:app:assembleRelease并生成含AndroidManifest.xml的APK；筛选执行:verifyTarget成功且无APK也不报错，:holdTarget启动后取消，确认期间改动Gradle配置被拒绝且未创建runner。

独立取回两份原模型，:app从debug变为release，每份包含2模块和316任务。实际release构建45秒，app-release-unsigned.apk为3,204字节，SHA256 cf90b5f7abb709337722d056c89cc60a230066f4feee0dc3ddf9c4187572170b。同步、构建、普通任务、取消涉及的5个私有进程组均无残留成员，测试临时项目已删除，原有3个项目保留。

同一APK额外3项真实启动与Java/XML格式化、重建、撤销、文件不写盘回归全部通过（8.381秒）。累计本轮4项设备测试零失败。未改代码、未重编/发布组件；6022远程环境检查通过。证据更新于evidence/gradle-targets-verification.json及两个success/regression日志。

期间仍出现瞬时全局卡顿、ADB及系统线程转储超时，恢复后测试通过；没有证据说明此前SystemUI ANR根因已经修复。完整移植、更多项目/AGP和物理旋转验证继续保持未完成。

## 文件内搜索替换与项目文本搜索

接入固定Sora的EditorSearcher，增加当前文件查找面板：字面/大小写/全字匹配、前后匹配、当前及全部替换；替换保持草稿不写盘，整体操作可单步撤销。匹配快照仅在原搜索线程完成发布且查询选项一致后使用；应用前核对缓冲区，并先检查128Ki UTF16上限，拒绝截断替换。查询与替换文本、选项和面板状态按文档保存，切换标签及Activity重建保留，释放编辑器时取消搜索和订阅。未修改Sora原始源码，未接入正则搜索。

新增项目只读文本查询，复用固定Sora字面匹配函数；后台扫描UTF8源码及打开的草稿，保留UTF16定位、行列及预览。跳过符号链接、构建/依赖目录、二进制及无效UTF8，限制2048文件、16MiB扫描量、500结果及24层目录，结果截断时明确提示。点击命中时核对完整内容摘要，过期结果拒绝且不写导航历史；有效结果可通过已有返回菜单恢复草稿位置。项目批量替换及Git尚未接入。

89项IDE宿主回归零失败，跳过1项Linux专用测试；不跟随链接、API26门禁及释放幂等补强后10项搜索定向回归全通过。安装生产APK后4项真实设备回归通过（20.734秒），覆盖文件查找/字面emoji替换、重建保留、撤销、标签隔离、草稿项目查询、结果跳转/返回，以及原Application启动、Java/XML格式化回归。过期结果异步完成的补强测试包正在单独复跑，最终证据另记。

最终生产APK为50,967,650字节，SHA256 e73c419255af570087dff3add82a987672fa28688516b39fee4bd2f91b5fcbce，minSdk21/target28、ARM64、非testOnly，DEX边界和签名校验通过，已adb install -r安装。组件未修改/发布、未在本机编译。6022复查Linux/JDK/磁盘/内存通过。模拟器仍有间歇ADB超时，已保留数据冷启动；恢复脚本误将其他Colima QEMU当成Android实例后已改按SDK路径识别，未启动或操作该Colima实例。

详见evidence/search-verification.json及search-device-verification.log。完整移植仍为InProgress，未提交或推送。

补强的搜索设备用例单独复跑通过（12.915秒），确认过期结果异步打开/校验完成后，仍保留原草稿且不进入错误目标。生产base.apk已独立核对SHA256为e73c419255af570087dff3add82a987672fa28688516b39fee4bd2f91b5fcbce；最终测试包SHA256为050948c3bd80186969437c65a40cb2719a48d620757472c9660651e01fdb42e0。该单项是前述4项中的搜索用例复跑，不重复计为5个独立用例。临时项目已清理，三个既有项目保留，蓝牙原状态为开启。见evidence/search-final-device-verification.log。


## 原资源表驱动的手动 XML 补全（待发布）

导入固定上游60个原始文件并逐字节校验，接入原AAPT TableExtractor/ResourceTable、资源协议与WidgetParser；在既有native JDK17运行，复用tooling中的原Lemminx DOM。xml/complete提供Manifest/layout标签、控件及继承/父布局参数属性、实际enum/flags/bool和项目/平台资源引用。草稿values/layout覆盖磁盘、提取实际@+id，namespace依xmlns绑定；拒绝猜测冲突属性定义，返回UTF16编辑范围和file/version/projectIdentity。宿主新增XML补全菜单，替换作用于草稿、可整体撤销，保留原文档/模型过期校验和取消机制。

原资源表索引按资源名合并配置变体，限制128资源目录、16384文件、4MiB/文件、48MiB读取、60000资源记录、500候选及8MiB协议消息。严格资源预校验/NOFOLLOW_LINKS/DTD实体禁用，输入中的不完整XML由原容错DOM处理。原SDK public-final.xml、symbols.xml、public-staging.xml提取失败会返回警告，不声称完整资源可见性。原tooling模型只提供main source-set及已导出的生成/依赖目录，variant专有source-set缺口已更正文档。

6022远程Linux执行20项组件测试全部通过；对应源码ZIP在同机干净目录离线重建/再测，JAR字节完全一致。实际Android34 SDK的12项检查通过，得到13367资源条目/74控件。89项IDE宿主测试零失败、1项Linux专用跳过；宿主APK编译、签名、DEX边界通过，本机组件任务图的generateResourceProto dry-run拒绝也已验证。全部组件编译/测试/源码复现均未在本机执行。

新组件JAR为10077473字节，SHA256 91c0a67b3c8413135ae5fdc8ebbf3a80a8f72456f81b96d166ae1ee2a62fcc79；对应源码ZIP为306777字节，SHA256 59cb03c308d6d97deab517bb82dc716687a772fba876cd36c386409123a0275c。保留GPL/EPL/Apache及protobuf BSD和逐依赖运行时许可证；不重打包tooling。独立源码包补齐Kotlin插件仓库和有界构建参数。

本地候选APK为50968738字节，SHA256 1d0530f30c1eb48888832745768b786a06e6216ef0c7da8aa1904790a111b7c5，已保留数据安装；新组件仅在设备私有安装缓存预置并校验SHA。真实模板同步和补全候选查询确已返回，但首轮候选点击在Espresso空闲等待失败，之后持续全局ADB超时。保留数据冷启动、临时降低运行资源/关闭动画、移除额外无障碍查询后仍未完成通过；不得将其描述为完整设备UI回归。测试与恢复结果见evidence/xml-completion-verification.json及失败日志。

向既定公开release新增本轮JAR/源码ZIP/配置的上传被自动审批拒绝，理由是旧XML资产的授权未覆盖本轮新版本源码公开发布；已请求本轮三个具体资产的授权，未绕过或覆盖旧资产。当前源码pin与本地候选APK指向待发布的新组件，其他环境的首次公开下载尚不可用。完整移植仍为InProgress，自动XML交互/诊断、其他schema、设计器及其他任务未完成；未提交或推送。

恢复补记：原AVD运行资源参数已恢复，三项动画设置独立读回为1.0/1.0/null，与测试前一致；两个残留用例工程已按具体路径删除，保留ImportedProject/MyApplicationV/VerifyWelcome。已安装base.apk独立SHA校验与1d0530…本地产物一致，通过公开启动入口恢复应用。真实SDK脚本补强为磁盘disk字符串与草稿unsaved字符串不同后，12项远程复跑仍通过且磁盘未写入。

最终候选APK既有功能设备回归3项通过（7.074秒）：真实TermuxApplication启动、Java和新版XML组件格式化、Activity重建、撤销及不写盘。该结果不替代受阻的XML补全完整UI用例。详见evidence/xml-completion-device-regression.log。


## XML 补全组件获批公开发布

用户明确批准本轮三个具体资产后，已向jiaxinchen-max/termux-app-packages的ide-components release新增JAR（10077473字节）、对应源码ZIP（306777字节）与固定配置（386字节）。未使用clobber；11个既有资产的ID、大小、摘要及创建/更新时间均保持不变。随后从无需认证的公开URL重新下载三个资产，精确字节数和SHA256全部一致；公开配置与宿主pin一致，JAR协议和固定tooling依赖也一致。见evidence/xml-completion-public-download.json。历史拒绝记录保留，当前发布阻塞已解除。

当前安装APK与公开pin已对应，无需重新编译APK。仍未将预置缓存的设备验证描述为设备首次公开下载验证；XML补全完整UI回归仍受先前模拟器全局卡顿阻塞。此次6022重新探测连接超时，遵照约束未启动新的组件构建，也未回退本机。整体移植继续保持InProgress，未提交或推送。


## 连接恢复与变体专有源码集（进行中）

用户提供新ED25519指纹后，任务扫描核对为SHA256:GorWGF3xeAiNRpcp6iGEVnZHP3qbSe4uZ9h9bcxDmxI，更新独立临时known_hosts；用户~/.ssh/known_hosts未修改。此次非PTY普通SSH命令可完成握手，PTY/空会话模式曾超时；改用IPQoS=none、显式远程命令与ControlMaster后，认证和Linux/JDK17/磁盘内存检查成功。此前一次连接超时不能据此认定构建机停机。凭据仅经非回显输入和私有FIFO交给SSH，临时认证通道已删除，未写入仓库/文件/日志。当前连接socket为/private/tmp/termux-ide-ssh-6022-current.sock。

开始补齐android/getSelectedSourceSets：从原AGP v2 BasicAndroidProject/BasicVariant读取main、单独/组合flavor、build type及variant的真实SourceProvider，排除测试artifact，不猜路径。upstream原始文件保持锁定，通过source-adaptations.json在远程生成编译视图，三处接口/实现扩展均记录为明确补丁。宿主新增selectedSourceSets消费，旧main-only模型要求重同步。XML新增独立tooling依赖pin以保留已发布DOM/JAXP版本，避免随Gradle服务升级重复发布XML。10项定向宿主检查通过；新增生成任务的本机dry-run被任务图拒绝。

首轮远程tooling构建job为/home/builder/ide-component-builder/jobs/062651e7860b4cda88831c0b20bef6aa，尚在执行；未取得通过结果，未修改宿主Gradle服务pin或发布新版tooling。实际双flavor、自定义目录和变体切换的AGP宿主集成用例已准备，等待SHA验证的远程产物。

首轮构建在kapt配置因Maven Central的guava-32.0.1-jre下载读超时失败（10m43s），不是服务源码编译失败；随后显式固定处理器Guava到工程已使用的32.1.3-jre，当前重试job=/home/builder/ide-component-builder/jobs/e4e31befeca445e78943c2323cc45f34。新增4项持久模型宿主测试通过，包含配置未变仍拒绝旧Android缓存的升级路径。已准备设备原生回归：真实debug/release同步后分别验证实际自定义目录、Java符号缺失/恢复和XML资源引用隔离，不依赖受阻的补全菜单触摸/无障碍路径。仍未切换或发布Gradle服务pin。

变体源码集后续验证：依赖下载切换至项目已有公共Maven镜像后远程构建通过。交付检查发现logback的两个JDK21多版本类，远程排除后最终job=/home/builder/ide-component-builder/jobs/854f3fa7a5f840cba2a3d01507aebe97，3项组件测试全通过（35秒）。最终JAR 18206372字节，SHA256 13fcba3c560adda681d20568e74e14ce5f58d13da21e6300b3eb3ef3bfec7a1d；源码ZIP 7583546字节，SHA256 438f17a41e7dbead2b5c8b5b3bb5620923470cc6529748c39d49193302279d95。对应ZIP在6022离线干净重建字节一致。

完整宿主93项零失败、1项Linux专用跳过，真实AGP8.6.1验证双flavor、组合flavor、variant自定义资源和debug/release切换。测试曾错误假设java.setSrcDirs后所有默认Java路径都应消失；真实AGP会在kotlinDirectories保留src/main/java，已以原模型为准修正断言，并保存原始Provider结果。一次完整宿主回归在交付检查中止后仍误用旧pin，新增接口两项失败，该轮无效；此处93项结果来自切换SHA校验新pin后的最终复跑。

候选APK ef27aa5081abf2458c3bb329c96462b96590747a379e1fb402460a276b083736（50968817字节）编译、签名、DEX及四个组件pin边界检查通过，尚未发布新Gradle服务三资产。设备预检再次全局shell超时，正在保留数据冷启动同一Pixel Fold AVD一次，未清数据或修改用户Colima。

补充依赖边检查：按原ProjectInfo的buildType/productFlavors核对被依赖Android模块所选SourceProvider；不匹配时拒绝混合源码，提示用户选择匹配的模块变体重同步。test fixtures不会静默降级为main源码。最终95项宿主测试零失败、1项Linux专用跳过；仍未实现依赖变体自动对齐。

同一AVD完成保留数据安装，最终APK SHA256为6bc777710b50e91f7504708da6e516050e50ba656234d88fc3e14ce12b29179f，大小50968817字节。真实native设备回归通过（33.943秒）：debug/release两次同步导出自定义目录；Java在debug报告缺失ReleaseOnly，release解析成功；XML仅返回release_only资源而不含debug_only。初轮最后一步对JSON序列化字符串比较而误判斜杠转义，已保留失败日志，改为读取name字段后最终用例通过。设备使用摘要验证的预置tooling缓存，不声称首次公开下载已验证。新版tooling JAR/源码ZIP/固定配置已准备，待具体公开发布授权；XML已发布载荷及其旧DOM/JAXP依赖均未改变。


## 变体源码集 tooling 公开交付

用户明确批准本轮tooling三个具体资产后，已向既定ide-components release新增JAR（18206372字节）、对应源码ZIP（7583546字节）、固定配置（302字节）。三个资产均从未认证公开链接重新下载，精确字节数和SHA256一致；配置与宿主pin相同，原始2316文件和三个服务扩展的适配JSON也随源码交付。14个既有资产的ID、大小、摘要及创建/更新时间保持不变，没有覆盖旧tooling或XML载荷。详见evidence/variant-source-sets-public-download.json。

最终候选APK另有3项真实Application/Java/XML格式化、重建与撤销回归通过（7.962秒），加上变体源码集原生链路1项，共4项独立设备用例通过。之后独立ADB目录/安装摘要探测再次超时；不将设备首次下载或独立安装包摘要回读表述为已验证。测试本身通过保留数据的adb install -r运行最终APK，组件预置前已在设备校验JAR摘要。未更改AVD持久配置或系统动画，未碰用户Colima。

本轮变体源码集阶段完成公开交付与原生数据链路验证；旧main-only缓存需重新同步。自动依赖变体对齐、test fixtures、完整XML补全菜单回归及其他整体移植任务仍未完成，整体继续InProgress；未提交或推送。

收尾：最终APK四个pin再次逐字节核对一致，95项宿主/3项远程组件/4项设备回归及源码字节复现、公开匿名下载均已记录。SSH工具已区分主机密钥拒绝、认证失败、连接尝试超时和远程命令失败，避免再次把单次失败表述为构建机停机。模拟器在成功回归后再次shell超时，本轮传输临时副本/data/local/tmp/termux-ide-tooling-13fcba3c.jar（18.2MB）清理未能完成，留待设备恢复后清理；已安装组件缓存保留。

## 文件树重命名、删除与路径复制

长按文件树条目可复制绝对/项目相对路径；Android 8 起支持项目内文件和目录的重命名、确认删除。项目根不允许使用条目重命名/删除。重命名不覆盖已有文件、断链目标或打开的孤立草稿；删除显示受影响的未保存文档数。文件操作检查项目边界和选择后的条目变化，不跟随叶子链接；删除先原子移出项目，再有界清理，清理失败仍正确更新标签并给出剩余路径及重试入口。

会话同时更新文档、展开目录、活动标签和双向导航路径，保留原Content对象、草稿、撤销、光标及滚动。异步工作仅持有操作收据和Application，不引用Activity；页面重建期间显示处理中，由恢复后的页面唯一消费结果，避免重新打开旧路径或丢失草稿。活动构建任务期间拒绝改动文件。

104项IDE宿主测试零失败、1项Linux专用跳过，其中9项文件操作与4项导航测试通过。新宿主APK构建、签名、DEX隔离及四个组件pin检查通过：50973629字节，SHA256 c6750f09dcb159dad3067c4288780785fab69460ab4aa650e5af115d3b30e607。6022 Linux/Corretto17检查正常，本轮未构建或发布任何独立组件。

首轮安装100秒超时，pm/dumpsys也超时；同一Pixel_Fold_API_35保留数据冷启动后，宿主及测试包安装成功。真实文件树UI用例10.959秒通过：带emoji的目录重命名后立即重建页面，草稿/撤销/标签路径保留，磁盘未写；双路径复制正确，删除先取消再确认，仅关闭受影响标签，另一文档及重建后状态保留。另3项Application启动和Java/XML格式化、重建与撤销回归8.552秒通过。安装base.apk独立SHA256与本地产物一致，三个既有项目保留，测试项目已清理；上一阶段18.2MB传输临时文件已删除。证据见evidence/file-actions-verification.json及对应设备日志。

本轮文件操作阶段已验证，项目根重命名、打开方式及其他完整移植功能仍待完成；整体保持InProgress，未提交或推送。模拟器曾全局卡顿，冷启动后的通过结果不代表环境根因已解决。

## XML 手动补全界面链路补验

同一已安装APK在模拟器恢复后完成此前受阻的XML补全UI用例，28.294秒、零失败：真实Gradle同步，打开Manifest，在emoji之后的草稿位置从手动菜单选择a:exported的true候选，Activity重建保留补全结果，撤销恢复原草稿，磁盘文件不变。沿用已发布组件缓存，未修改或构建组件，不代表设备首次下载验证。该用例覆盖一条Manifest布尔候选界面链路，其他候选仍依赖既有远程组件、真实SDK和native数据链路检查；自动XML补全/诊断及其他schema未完成。历史失败日志保留，当前结果见evidence/xml-completion-device-success.log和xml-completion-device-followup.json。本轮累计5项设备用例通过。

## 文件内正则搜索

接通原Sora TYPE_REGULAR_EXPRESSION，不修改上游源码。支持多行锚点及大小写选项；正则模式下禁用全字选项并保留其偏好。非法表达式捕获PatternSyntaxException，停止旧搜索、显示错误并禁用替换，修正后恢复。沿用原匹配器忽略零长度结果的行为，界面明确说明；替换仍按字面处理，不展开捕获组，不重新执行正则。查询、替换及正则/大小写/全字状态随文档保留，选项行可横向滚动。

107项IDE宿主测试零失败、1项Linux专用跳过；7项文件搜索和6项项目搜索定向测试通过，新增多行/大小写、非法表达式恢复、emoji后的UTF16定位、零长度、选项恢复及替换撤销检查。新APK构建、签名、DEX及四个组件pin检查通过：50975161字节，SHA256 9ecf10d9857a3707871523490c07902daccfc5b1b7fe754ca1f89897f0a92d65。6022 Linux/JDK17检查通过，本轮只构建宿主，未编译或发布独立组件，未启动本机容器。

设备预检再次ADB shell超时，同一Pixel Fold AVD保留数据冷启动后安装成功。原搜索及新增正则2项真实UI用例19.011秒通过，覆盖多行/大小写、非法表达式恢复、零长度、Activity重建保留选项、字面替换单步撤销及磁盘不变；另4项真实Application启动、Java/XML格式化与文件树回归18.558秒通过。安装base.apk独立摘要与本地产物一致，测试项目已清理，三个既有项目保留。证据见evidence/regex-verification.json及对应设备日志。

本轮仅完成文件内正则及字面替换，项目正则、跨文件批量替换、捕获组替换和其他整体移植任务仍未完成；整体保持InProgress，未提交或推送。未更改AVD持久配置或系统动画，不将冷启动后的通过视为模拟器卡顿根因已解决。

## 项目正则搜索

项目文本搜索新增正则开关与大小写选项，正则按原Sora的MULTILINE、CASE_INSENSITIVE及零长度跳过规则执行，每次请求仅编译一次Pattern。非法表达式清除旧结果并显示错误，修正后恢复；草稿覆盖、目录/编码/扫描限制、完整内容摘要校验和成功跳转后的双向历史均沿用现有路径。修正正则命中CRLF内部LF时的显示行列，使其与原Sora索引器一致。匹配递归溢出明确标记结果不完整；扫描和匹配前后检查取消，代次校验阻止旧请求发布，平台单次Matcher.find不保证被强制中断。

111项IDE宿主测试零失败、1项Linux专用跳过，其中10项项目搜索与7项文件搜索通过。新增项目正则草稿、多行/大小写/后向断言、UTF16/CRLF位置、无效表达式恢复、零长度、多行完整区间和已删除文件草稿检查；已有链接/目录排除、500结果截断及中断检查同时验证字面与正则模式。宿主及测试APK构建、签名、DEX和四个组件pin检查通过：50975801字节，SHA256 6c53c81cab3b7add391c9fa754643a90af3544411eb3aee5dd516e587a185838。

同一Pixel Fold AVD本轮预检正常，无需重启；保留数据安装后，3项真实搜索UI用例29.351秒全通过。新增项目正则用例验证未保存CRLF/emoji草稿命中、多行/大小写、错误恢复、零长度、UTF16定位、跨文件打开/返回及磁盘目标变化后拒绝旧结果；既有字面搜索及文件内正则用例也通过。独立安装base.apk摘要与本地产物一致，测试项目已删除，三个既有项目保留并恢复正常入口。详见evidence/project-regex-verification.json及对应设备日志。

6022 Linux/JDK17检查正常，本轮未构建或发布独立组件，未启动本机容器、未更改AVD持久设置。项目搜索继续只读，跨文件批量替换、捕获组替换及其他完整移植任务仍未完成；整体InProgress，未提交或推送。

## 文件内捕获组替换

Android 8起可在正则搜索中单独开启捕获组，默认仍为字面替换。支持$0、数字/命名组、反斜杠转义及空的可选组，数字组按最长存在的组号解析。独立线程按原Sora查找顺序重放匹配并核对已发布区间，保留完整文本的前后向断言上下文；输出每次追加前检查128Ki UTF16限制。后台只持有输入及结果收据，不持有Activity、编辑器或UI回调；提交前再次核对草稿、查询、选项、替换文本和选择位置，一次替换保留撤销。编辑、查询/选项/选择变化、关闭查找或页面销毁取消提交；错误、区间差异或超限不产生部分编辑。平台单次匹配不保证强制中断，取消后的后台结果不会应用。

120项IDE宿主测试零失败、1项Linux专用跳过；9项文件搜索、7项捕获展开及10项项目搜索共26项定向测试通过。覆盖平台替换语义对照、可选/命名/数字组、转义、最长数字组、前后向断言、UTF16光标、空替换、原Sora零长度跳过、输出临界上限、区间差异、错误模板、取消/关闭与单步撤销。宿主及测试APK构建、签名、DEX和四个组件pin检查通过：50979453字节，SHA256 c1737abea8a02a763ff9bd6705df3f5a3041533cd0a1d266f6b718d727edbbe2。

首次宿主安装等待90秒超时，但随后独立回读base.apk摘要与本地产物一致；测试包安装及摘要核对成功。首轮instrumentation在用例开始前退出，系统exit-info明确reason=6 ANR、failed to complete startup，同时观察到系统蓝牙原生崩溃栈，未认定两者根因。保留数据冷启动同一Pixel Fold AVD后，沿用已验证安装的APK，4项真实搜索UI用例38.886秒全部通过：数字/命名组单次及全部替换、实际展开后光标、错误引用不修改草稿及修正恢复、编辑时取消、重建保留选项/结果、单步撤销和磁盘不变；原字面/文件正则/项目正则也通过。初次ANR日志保留，见evidence/capture-replacement-verification.json及对应设备日志。

测试项目已清理，三个既有项目保留，正常入口启动命令成功；回归后的重复安装摘要查询超时，独立安装摘要验证来自冷启动前，未描述为回归后读回成功。未改AVD持久设置、动画或用户Colima，模拟器间歇卡顿根因仍未解决。6022 Linux/JDK17检查通过，本轮未构建或发布独立组件。跨文件批量替换及其他完整移植任务仍待完成，整体InProgress，未提交或推送。

## 跨文件替换预览与草稿提交

项目搜索新增替换内容、捕获组及预览入口，支持字面、正则和命名/数字组。预览列出文件、匹配数量及改动片段；确认后把结果更新或打开为未保存草稿，显式“保存”才沿用现有流程写入全部未保存文档。复用12标签容量，每个文件保留原Document/Content及原撤销历史，并新增一次替换撤销；未打开文件的第一次撤销恢复磁盘原文。保存基线、导航和不受影响文档保留，光标裁剪至有效位置。不提供全项目一次撤销或跨文件磁盘事务。

预览拒绝被扫描上限截断的结果、超出标签容量、无效替换或任一文件生成失败，未变化文件不占用新增标签。读取仅接受项目内严格UTF8普通文件，不跟随路径重定向；预览记录内容及fileKey/size/mtime，已有草稿的saved必须等于磁盘内容。确认后后台校验全部目标，提交前再次检查相关草稿的内容、版本、保存基线、缓冲区、打开状态及容量，所有条件通过才开始改缓冲区。取消预览、确认前重建或校验失败均不应用修改；预览和草稿提交阶段不写磁盘。

6022控制连接过期后使用原授权凭据恢复认证，临时FIFO/ASKPASS通道已删除，密码未写入文件/仓库/日志；Linux/Corretto17检查通过。128项IDE宿主测试零失败、1项Linux专用跳过，其中新增8项跨文件替换和既有26项搜索/捕获组定向测试通过。覆盖预览只读、保留原草稿/撤销、磁盘变化/删除/链接、草稿/版本/保存基线/缓冲区变化、打开状态/容量变化、搜索截断、捕获组错误/超限及取消。宿主和测试APK构建、签名、DEX与四个组件pin检查通过：50984221字节，SHA256 377f712d6f81661038ba679c2b4048600ed4776e05edadbfc04ba469aaeedf38。

两个APK均保留数据安装，安装后独立SHA256回读一致。首轮instrumentation未开始用例即退出，系统记录pid16642 reason=6 ANR、failed to complete startup，Java crash buffer为空；不能据此声称功能失败或环境根因已解决。保留数据冷启动同一Pixel Fold AVD后，2项跨文件UI用例16.01秒通过：预览取消、字面批量应用、重建后逐文件撤销、正则命名组批量应用、显式保存，以及磁盘冲突整批拒绝和确认前重建取消。另4项既有搜索/捕获组UI回归40.575秒通过，本轮共6项设备测试零失败。

测试项目已清理，ImportedProject/MyApplicationV/VerifyWelcome三个既有项目保留，正常入口启动命令成功。未更改AVD持久配置/动画，未操作用户Colima，未构建或发布独立组件。详见evidence/project-replace-verification.json及对应设备日志。超过标签容量的大规模替换、Git克隆、自动语义交互/诊断、布局预览/设计器及其他完整移植任务仍待完成；整体InProgress，未提交或推送。

## Git 克隆与 Android DNS 适配

欢迎页接入Git克隆，支持HTTP(S)、SSH URI及SCP相对路径地址，目标项目名必须未占用。使用Termux已有Git/SSH/setsid，沿用前台任务日志、状态恢复与取消；完成后可直接打开克隆项目。用户参数通过argv及原样$@传递，不拼入shell源码；入口与服务均校验地址，不接受本地/helper协议、内嵌HTTP凭据、查询参数、片段或控制字符。克隆进程隔离Git全局/系统配置、禁用hooks及交互提示，不自动安装工具、构建项目、递归子模块或下载LFS。

克隆先写工作区隐藏.clone-UUID/repository，Git成功并验证.git/HEAD后才无覆盖发布到目标。Git进程受私有setsid组监督，日志复用两个2MiB文件，15分钟超时；取消验证/proc身份后终止整组。发布与取消确定提交顺序，清理进程和暂存后再写终态。失败/取消只清理自有暂存、不跟随链接，清理失败保留位置和任务收据，可在任务页或下次进入IDE重试。中断恢复不删除已发布项目；若发布后未写终态，项目保留且任务标记interrupted，可从打开项目进入。取消提示已改为正常状态文案。

真实公开HTTPS探针发现设备Termux resolv.conf使用8.8.8.8/8.8.4.4时Git无法解析github.com，但Android系统可以解析并连通。新增每次HTTP(S)克隆的系统DNS适配，用http.curloptResolve向native libcurl传递真实端口和至多8个IP，保留URL/Host/SNI与TLS校验，不改全局DNS文件。SSH别名和IPv6字面地址不改写，系统解析不可用时保留native Git错误路径。适配后的前台服务成功克隆公开octocat/Hello-World并校验README；初始失败探针保留在evidence/git-clone-dns-initial.json。

139项IDE宿主测试零失败、1项Linux专用跳过，其中9项Git策略/参数/暂存/DNS测试和2项中断清理测试通过。真实shell参数传递测试使用带引号/命令文本的地址，未执行输入内容；文件系统测试覆盖不覆盖既有项目、链接清理边界、发布后中断不删目标及清理收据。最终APK50990737字节，SHA256 c94e22d5a5a48a6861c2b7a2a3fbec09fd35f9c5cec6f2e2e0140ec1fddd40b7，构建、签名、DEX与四个组件pin检查通过。主包及测试包保留数据安装后独立摘要一致。

最终3项设备测试55.736秒全通过：真实Termux Git从本地HTTP服务克隆实际commit/UTF8文件，暂停传输时Activity重建后同一任务继续，完成后通过界面打开文件；失败与取消不发布项目且清理暂存，四个终结任务的私有进程组无残留；第三项通过前台服务克隆公开GitHub HTTPS仓库并校验内容。初版2项设备19.524秒通过日志也保留，最终结果以DNS适配后APK为准。测试仓库、缓存及克隆暂存均已清理，三个既有项目保留，正常入口启动命令成功。本轮未重启AVD、未改动画/持久配置、未操作Colima。

6022过期控制连接已通过原授权凭据恢复，Linux/JDK17检查通过；临时认证通道删除，凭据未写入文件/仓库/日志。本轮未构建或发布独立组件。证据见evidence/git-clone-verification.json及对应设备日志。配置SSH认证的设备端到端链路、交互认证/子模块/LFS、更多私有仓库和进程死亡回归仍待验证或接入；自动语义交互/诊断、设计器等整体移植任务继续InProgress，未提交或推送。

## 固定上游 Git 范围纠正

重新核对77ee1a315f34b9ed74a9da94f94a0dc276f72ff6的MainFragment克隆流程，并对固定源码树执行Git认证/子模块/LFS接入搜索。上游有仓库URL、JGit基础克隆、进度、取消及成功/错误提示，未发现交互凭据界面/提供器注册、递归子模块或LFS专门集成。此前将后三项列入“移植未完成”不准确，现从任务、能力对照和产品文档缺口清单移除；作为目标克隆运行限制/可选扩展记录。SSH配置认证与更多私有仓库仍属目标运行兼容回归，不能由底层JGit能力推定为上游UI功能。固定源码证据追加于evidence/git-clone-verification.json，保留原设备记录。

## 关闭其他/全部文件

按固定上游CloseOtherFilesAction/CloseAllFilesAction及EditorHandlerActivity接入工作区菜单和长按标签菜单，单标签关闭也复用保存/丢弃/取消。确认只列出将关闭的脏文档，保存只写关闭目标；这是宿主适配，与上游closeOthers对全部脏文档提示并调用saveAllAsync的范围不同，当前保留标签的草稿/光标/搜索/撤销不变。保存后重新核对草稿，期间新编辑仍需确认；保存失败不关闭任何标签。逐文件保存不是跨文件事务，失败前可能已有文件写入。确认框随Activity销毁清理，未确认的关闭不跨重建执行，关闭全部后清空导航历史。

141项IDE宿主测试零失败、1项Linux专用跳过，其中会话4项通过。真实设备新增2项关闭测试22.395秒通过，覆盖定向保存、取消、丢弃、重建、撤销、无修改直接关闭，以及第二目标保存失败后所有草稿/标签保留并修复重试；文件操作/真实Application/Java与XML格式化重建撤销4项回归23.53秒通过。最终APK 50993553字节，SHA256 a542380aeb3f9095bf1e1d19b01147fd5666ebd3b808d221a2efc3525c1e4457，签名/DEX/组件pin通过，主包和测试包保留数据安装且独立摘要一致。三个既有项目保留，测试项目清理，正常入口恢复。6022 Linux/JDK17已检查；未构建/发布组件、未启动本地容器、未重启或修改AVD。详见evidence/close-files-verification.json。其余编辑器动作/设置、自动语义交互、布局预览/设计器等仍InProgress，未提交或推送。

## 编辑器通用设置与完整选区恢复

按固定上游EditorPreferences/editorPrefExts/CodeEditorView/IDELanguage接入通用设置子集：整数字号6–32sp、缩进宽度2/4/6/8、软/硬Tab、换行、固定行号、字体连字、选择放大镜、ICU分词、退格行为及五类空白显示。工作区更多和工具页均可进入，独立偏好存储，确认后持久化/原位应用，取消或确认前重建不提交，恢复默认值明确提交。设置不更换Content、不写项目文件、不新增撤销步骤；文档记录左右UTF16选区，跨标签/重命名保留对象/Activity重建恢复，显式跳转仍折叠至目标光标。

实际编辑测试发现固定Sora的indentLines整齐缩进路径仍插空格，宿主对硬Tab前导缩进作薄适配，使用原Content批量编辑保持单步撤销，固定Sora源码及锁未修改。格式化仍沿用既有固定策略，不假定编辑缩进偏好已接入格式化组件。XML诊断依据既有design为上游缺口，纠正tasks和产品未交付列表中的相反表述。

145项IDE宿主测试零失败、1项Linux专用跳过，其中新增设置4项覆盖非法偏好、原位设置保留草稿/选区/撤销、实际软/硬Tab与多行混合缩进单步撤销。单字符退格依赖Android原生字形布局，另由设备验证。首轮设备用例选错Spinner根窗口，明确下拉模式及平台弹窗匹配后，新设置用例15.869秒通过；10项批量关闭/搜索替换/文件操作/真实启动/原生Java与XML格式化回归84.846秒通过。最终APK 51002001字节，SHA256 a69442c3ff4b924ca9a9eae263674c3a1c2da8aeee283351b112f71ec52e4629，签名/DEX/组件pin检查通过，主包与测试包保留数据安装且独立摘要一致。测试恢复原编辑器偏好，清理测试项目，ImportedProject/MyApplicationV/VerifyWelcome保留，正常入口恢复。

6022可达，使用既有绝对路径确认Corretto17（非登录PATH本身无java）；本轮未构建/发布独立组件、未操作本地容器、未重启或更改AVD。详见evidence/editor-settings-verification.json。通用设置仍为子集，自定义字体/配色、自动保存/作用域粘滞、语言自动交互/动作、布局预览/设计器及运行日志等继续InProgress；未提交或推送。

## 已安装应用启动与构建任务日志导出

按固定上游LaunchAppAction/IntentUtils接入应用模块当前变体启动入口，直接使用原mainArtifact.applicationId，显示模块/变体/应用ID并在确认时重检配置、工具身份、同步时间及完整目标身份；无ID不猜namespace，库模块不列入。API33起沿用系统IntentSender，旧平台使用launcher Intent并核对包名，增加用途限定的MAIN+INFO/LAUNCHER包查询。不保存草稿，不自动构建或安装，无法判断已安装版本/签名是否匹配当前产物。

按上游EditorBottomSheet的输出分享能力适配已结束任务日志导出：两段各2MiB日志拼接后统一UTF8解码，附有界任务元信息，快照4MiB+8192字节上限、只读、自有命名、最多8份及24小时遗留清理。固定快照后才打开SAF，任务切换不串线；准备阶段收据处理销毁/完成竞态，选择器状态入Bundle，忙状态返回结果排队。取消和成功只清理自有快照；复制本身不保证跨销毁恢复，失败可留下部分目标文件。

159项IDE宿主测试零失败、1项Linux专用跳过，新增4项应用目标、2项旧平台启动及8项日志/生命周期测试。真实native debug/release同步及跨UID启动、取消/重建/配置失效/草稿不写盘，加原始日志Provider导出2项设备测试532.836秒通过；实际模型应用ID为debug=com.termux.test.debug、release=com.termux.test，宿主/测试应用UID分别10217/10200。真实模型摘要见evidence/launch-log-native-model.json。

随后仅补充日志结果排队/缺失快照反馈，启动实现未改；最终主APK 51007549字节，SHA256 5e966ad2dc4d6989d155c22d5dab07ebcb9b46c9b05cbf58cb9c00f2457a2a6a，签名/DEX/组件pin通过，9项最终宿主设备回归89.327秒通过（日志忙状态、设置、关闭、文件操作、启动、原生Java/XML格式化及搜索）。测试专用Provider另收紧为宿主/自身UID，重新验证导出17.224秒通过，非宿主shell调用收到SecurityException；测试夹具不进入主APK。设备执行共12次、10个不同用例，各次主包/测试包摘要及差异对应于evidence/launch-log-verification.json，未将原始native运行误写为最终SHA上的重复运行。系统文件选择器由ActivityMonitor替代，实际跨UIDProvider/ContentResolver/文件描述符读写已测；系统选择器实体旋转和API30–32设备兼容仍待回归。

原任务状态由测试恢复，测试项目/日志快照/Provider输出及本轮孤立模型缓存清理，三个既有项目保留，正常入口恢复。6022/Linux/JDK17已检查；未构建或发布独立组件，未启动本地容器，未重启或修改AVD。运行日志仍待LogSender调试APK注入、目标包名/调用者/会话及有界接收显示适配；构建日志导出不等于应用运行日志已移植。整体InProgress，未提交或推送。

## 可选自动 Java 诊断

按固定上游JavaLanguageServer/AnalyzeTimer/JavaPreferences/IDEEditor接入当前Java文件自动诊断宿主子集，复用已发布原生编译器组件。上游默认400ms且启用诊断，宿主采用至少2秒空闲+既有1秒轮询、默认关闭并由编辑器设置显式开启；每次仍创建独立编译进程，未接入原服务增量缓存，不能称为完整JavaLanguageServer。

协调器只在主线程捕获与消费独立路径/文本/版本收据；工作Job为静态对象，只保留Application和快照，无Activity/View/Document/Content回调。编辑、打开集合/草稿版本变化、切换、暂停、重建和关闭使旧结果失效；旧任务退出后才运行最新输入，失败显示状态而不自行循环重试。手动与自动Java/XML请求在同一宿主进程内共用可取消等待的公平Semaphore，进程组/RPC/目录清理后释放；后台任务活跃时自动暂停，未声明与Gradle启动原子互斥。当前文件有效UTF16区间映射复用于手动/自动诊断，点击状态仍重新手动检查详情，不写盘、不重置撤销。

173项IDE宿主测试零失败、1项Linux专用跳过，新增14项覆盖防抖/慢任务退出/失效/暂停关闭/失败不重试、不可变草稿收据、范围溢出及取消等待不误释放其他请求名额。实际Android工程同步及自动检查设备用例411.084秒通过，覆盖自定义app/code真实SourceProvider、默认关闭、错误/修正草稿、emoji后诊断范围、活跃进程组切换/重建取消、撤销重做、手动原生格式化互操作、关闭与过期模型提示。观测7个新语言请求目录（含取消和1次手动格式化），同时最多1个，新增目录最终均清理；磁盘源文件不变。单例测得首次native启动距末次编辑3012ms、错误结果4028ms、修正结果19469ms，故保留显式开启策略，不提供时延保证。

同一最终APK上9项回归首轮8通过，关闭文件用例在Redo弹窗标题90%可见性约束处未执行点击，原样保留失败日志；不修改APK单独重跑该用例19.905秒通过，其余成功项未重复运行。该自动诊断主链路及9个不同回归用例均已覆盖，设备共11次执行（含1次初始UI失败）；详见evidence/auto-diagnostics-verification.json、对应日志与性能指标。最终APK 51011321字节，SHA256 90722e100ee7185b50800b304be2bfd2b65b5c6b2b07ee163fc7db475b2dffc2，签名/DEX/四个pin检查及安装独立摘要一致，保留用户数据安装。

测试恢复原偏好与任务状态，清理测试工程/模型/任务目录/指标缓存，三个既有项目和1个原有语言任务目录基线保留，正常入口恢复。SSH过期认证用原授权凭据非回显恢复，Linux/JDK17验证通过；未构建/发布独立组件，未启动本地容器，未重启或修改AVD。强杀/进程死亡恢复、物理旋转/设备及更大项目性能、未打开源文件的外部监视仍待专项回归；自动补全/代码动作、LogSender运行日志、布局预览/设计器和其他完整移植任务继续InProgress，未提交或推送。

## 可选 Java 自动语义补全

参照固定上游IDELanguage/CommonCompletionProvider，将已发布Java组件的真实作用域/接收者候选接入原Sora EditorAutoCompletion/CompletionPublisher；默认关闭，编辑器设置显式开启，单行插入标识符/点号后至少2秒空闲加1秒轮询。长任务仅持有Application及独立全草稿/版本/光标收据，native完成后才启动短Sora发布线程；显示/选择均校验活动文件、全打开集合、草稿/保留Content及折叠UTF16光标。整标识符替换保留Content与单步撤销，范围不拆Unicode代理对；编辑/光标/选区/切换/失焦/菜单/暂停/重建取消，重建后需再次输入，不写盘。自动补全等待/执行时暂停自动诊断，继续复用全局可取消native请求名额；后台任务暂停仍是轮询粒度。仍为独立编译进程，无增量缓存、导入/片段/删除更新或完整重载签名；XML自动交互待完成。

182项IDE宿主测试零失败、1项Linux专用跳过，新增9项覆盖全草稿/版本/光标失效、完整标识符及Unicode范围、非法候选、真实Sora发布/插入/撤销和默认独立偏好。真实Android同步、自定义app/code、其他未保存文件新增draftOnly成员进入候选及真实弹窗选择、撤销/重做、移动光标/切换/重建取消、关闭与过期配置拒绝已验证。最终宿主APK上候选Adapter整行选择连续3次通过（56.007/55.669/41.445秒），复用的是该宿主实际同步并通过readForLanguage重检的隔离模型，无伪造模型。最后样本停止输入至native组启动2561ms、弹窗3625ms；4个新请求目录同时最多1个，均清理，源文件不变，不提供时延保证。

最初文字点击首轮通过，其后两次实际落入编辑器，日志为CAUSE_TAP、文本未变、光标移至行末，未触发候选插入；保留失败与事件日志，测试改为匹配真实CompletionItem并点击Adapter整行，未放宽功能断言。7项既有回归首轮6通过，CloseFiles的Redo标题90%可见性失败；仅改整行仍被菜单边缘裁剪，因此在测试中将目标行滚至中央后继续使用原始点击可见性约束，两个关闭用例35.248秒通过，其他6项成功回归未重复。最终宿主8个不同设备用例均通过，含历史/诊断/复跑共17次执行、4次已记录UI点击失败；不将初始失败记为成功。自动诊断回归仍验证真实同步和native任务，修正诊断样本27353ms，单进程组串行且任务目录清理。

最终主APK 51015229字节，SHA256 fb3090fe37a90ce029112adae02fd434304bcc303f5b9de85f033f7116a17e15，签名/DEX/四个组件pin通过；主包保留数据安装，最终主包与测试包均独立核对设备摘要。失败/诊断/最终测试包对应关系及一个未记录摘要的中间测试包明确列于evidence/auto-completion-verification.json。临时项目、模型及备份/任务目录/指标均确认清理，ImportedProject/MyApplicationV/VerifyWelcome及既有5f5d9559语言目录保留，正常TermuxActivity入口恢复。

6022 SSH认证恢复，Linux/Corretto17正常，但本轮开始检查磁盘可用为0（100%），未进行任何新组件构建或发布；只在macOS运行消费固定组件的宿主测试/APK组装，未启动本地容器、未修改AVD设置。本机最终约61GiB可用。物理旋转/进程死亡/外部配置候选显示后变化、更多设备/输入法、导入/代码动作、LogSender运行日志、布局预览/设计器及其余移植范围继续InProgress；未提交或推送，原有脏改动和7个X11子模块保留。

## 可选 XML 自动补全与弹窗边界适配

用户清理宿主磁盘后恢复6022/7022连接；两台共用磁盘首次约55GiB可用，一分钟内只变化20KiB，后续约56GiB，未再观察到原有高速填盘。6022 Corretto17正常，7022仅检查资源；未启动组件构建、发布、本地容器或新AVD。本轮复用已发布固定Java/XML/tooling组件，只修改宿主。

按固定XMLLanguage/XmlCompletionProvider接入独立、默认关闭的Manifest/layout/layout-*自动补全开关，至少2秒空闲加1秒轮询。Java/XML共用原自动状态机、静态后台通道和可取消native请求名额；全打开草稿/版本/Content/集合与折叠UTF16光标参与发布及选中校验。XML使用组件逐候选区间，保留引号、标识符后缀及相邻flags，容量/边界/代理对/控制字符校验后交Sora执行单步可撤销替换，不写盘。资源库存警告/截断在状态行提示，点按才显示有界详情，对话框重建清理；其他schema/命名空间导入/删除更新仍待接入。

实际测试暴露两个宿主问题，保留原始断言修复：初始native返回1项候选，但宽编辑区的长行光标在右缘，固定Sora跟随模式被裁成零宽；仅在右侧不足以容纳推荐窗口时使用其已有居中模式。随后长资源源路径说明自动换行，候选实际181px高而窗口仍假定45dp，90%可见性点击被拒；委托原Sora布局/主题/图标，将标签和说明单行省略且保留完整辅助描述，按实际主题模板测量统一行高。新增行高测试也拒绝了单纯45dp/字体倍率估算，改为实测后常规及2倍字体均通过，未改固定Sora源码。

最终193项IDE宿主测试零失败、1项Linux专用跳过，新增11项。最终XML设备用例258.513秒通过，覆盖真实SDK34/自定义app/code模型、Manifest布尔值、布局标签/命名空间属性/flags、其他未保存values草稿资源、引号/后缀/撤销重做、警告详情重建、光标/文件切换/重建取消、默认关闭/关闭后不请求和配置失效。使用初轮实际native同步（382.387秒）生成并经readForLanguage持续重检的隔离模型；前端修复后的复跑及Java回归复用该真实模型，不声称重复同步。XML观测9个新任务目录，同时最多1个，所有新增目录清理，磁盘源文件不变。实测末次输入到native组启动3083ms、首次XML候选38982ms；每次仍新建进程及读取SDK，未接入进程/索引缓存，不保证响应时间，默认关闭及性能缺口明确记录。

同一最终APK的Java自动补全75.824秒通过，支持其他未保存源码成员、撤销与取消；其前一次instrumentation在RunnerArgs/PlatformTestStorageRegistry的ServiceLoader/ZIP目录读取阶段启动ANR（PID23701），未进入测试体，系统trace和失败结果保留，不改APK重试通过。另5项设置、两个关闭、原生Java/XML格式化回归77.345秒全部通过。共7个不同设备用例最终通过，9次实际用例执行含前两次已修复几何错误，另1次独立测试启动失败；详见evidence/xml-auto-completion-verification.json。测试包SHA在三轮XML及后续回归间相同，未以修改测试缩短长行/路径或放宽点击约束掩盖问题。

最终主APK 51019677字节，SHA256 b8c54e66478ba19dff0fdfdd6a5cdd85d4b81ee864518a77ae4c8c6f16c1b56d；签名/DEX/四个pin及安装独立摘要一致，保留用户数据。测试项目/模型及备份/任务/指标缓存确认清理，三个既有项目及旧5f5d9559语言任务目录保留，正常入口恢复。原脏改动和7个X11子模块保留，未提交或推送。XML缓存性能、完整资源/schema、Java导入/代码动作、布局预览/设计器、LogSender运行日志及更广泛初始化/设备兼容等继续InProgress，未宣称整体移植完成。

## SDK XML 磁盘索引与短进程冷启动

新增仅含SDK补全投影的版本化二进制索引：按SDK规范路径隔离，资源目录清单/XML内容SHA256强失效；项目资源和全部草稿每次重读，SDK草稿绕过共享缓存，widgets.txt每次读取。复用原AAPT属性/枚举/flags/styleable语义，保存文件/字节预算与警告，摘要/长度/计数校验、符号链接拒绝、原子发布、变更期间不落盘和取消/遗留临时文件清理；最多4个16MiB索引。未引入持久语言进程或项目增量索引。

6022/Linux/Corretto17构建30项组件测试通过，含10项新增缓存回归；12组真实SDK在24个独立JVM中逐项比较缓存/无缓存候选及区间，全部一致；首建5.024秒、热中位0.769秒、无缓存中位4.303秒。对应源码ZIP已远程离线复现为相同JAR。远程剩余空间约56GiB；组件编译/测试/复现均在6022，未启动本地容器或使用7022替代。

首轮设备真实同步375.137秒成功，但默认分层编译的首次SDK扫描超过原90秒RPC上限，XML弹窗用例失败。原生独立重放143.791秒最终返回正确结果并生成索引，线程栈位于原TableExtractor.parseString；C1冷/热独立重放44.201/15.925秒，候选一致。宿主仅为XML短进程增加TieredStopAtLevel=1，保留Java参数、90秒RPC、180秒弹窗等待及原功能断言。保留首轮失败、线程栈和三次原生重放证据，不将其计为最终UI成功。

最终193项宿主测试无失败、1项Linux专用跳过。最终APK上7个不同设备用例均通过：XML自动补全89.152秒、Java自动补全96.785秒，设置/两个关闭/Java与XML格式化5项77.781秒。最终XML回归前清除本轮诊断索引，首次索引确实不存在；实际输入至候选首26.859秒、热4.033秒，8次native请求最多并发1个，SDK索引在项目草稿变化及后续请求中摘要/mtime保持不变。复用首轮真实同步模型，不声称重复同步；草稿、SDK候选/flags、撤销重做、警告详情、切换/重建取消均通过。

最终APK 51019677字节，SHA256 2f2e8ca030a9d7305b7b0840fb8dca775c78f3b8228f71c6ab08448546b23549；签名、DEX/四pin及设备安装摘要一致。测试包940108字节，SHA256 d8e06b535b4411e7692c3ebff5f45072ff961b26c4db4f551abd9565d80b16de。保留数据安装，三个原项目及旧5f5d9559语言目录独立核对保留，测试工程/模型/指标已清理，正常入口恢复，保留有用SDK索引2219416字节。

本轮JAR 10103234字节（0bf91a7f…180dc468）、源码ZIP313671字节和固定配置386字节已备好；一次gh release upload在执行前被自动审批拒绝，理由是此前XML授权不覆盖本组三个新载荷，源码公开需要显式授权。未公开发布、未覆盖旧资产；候选APK暂依赖已校验的私有组件缓存，新的公开URL仍不可用。详见evidence/xml-sdk-cache-verification.json及xml-sdk-cache-delivery.json。整体继续InProgress；Java导入/代码动作、其他XML覆盖、布局预览/设计器、LogSender运行日志及兼容回归等未完成。未提交或推送，原有脏改动和7个X11子模块保留。

## XML 缓存公开交付与自定义编辑器字体

用户明确授权后，XML缓存JAR（0bf91a7f…180dc468）、对应源码ZIP及固定配置已上传原ide-components release，保留旧资产。三项匿名HTTPS下载大小/SHA全部匹配；设备临时移走安装副本和v3下载缓存后，由实际宿主从公开固定URL重新下载，通过SHA校验及原生XML格式化/重建/撤销用例（16.683秒）。安装/下载备份均已清理，公开交付缺口闭合。

按固定77ee1a3的UseCustomFont/CodeEditorView/TypefaceUtils接入默认关闭的自定义编辑器字体，复用Termux的~/.termux/font.ttf，代码与行号使用同一字体。8MiB有界读取，缺失/损坏/超限回退等宽字体；使用内容寻址不可变私有快照，防止同路径替换影响当前Typeface，仅保留两份字体缓存。应用设置或新建编辑器时读取，未实现外部字体文件监视；自定义配色和作用域块/粘滞等仍待完成。

196项宿主测试无失败、1项Linux专用跳过，新增3项。最终主APK上6个不同设备用例均最终通过：字体与原设置2项42.778秒；关闭2项及Java格式化首轮通过，XML实际公开下载/格式化完成后在Undo标题90%可见性约束处点击失败；将真实菜单行滚至中央后保持正常click约束，单独XML用例16.683秒通过。只调整测试菜单定位，主APK未变，未重复其他成功用例；前后测试APK摘要与各执行对应关系见evidence/custom-font-verification.json。

此前第一次字体执行为系统启动ANR（PID28230，failed to complete startup），tombstoned采栈超时，未把该执行算作成功，也不虚构Java主线程栈。保持旧APK重跑后，真实字形测量捕获坏字体回退不是等宽字体（预期宽114、实际48）；修复为不可变快照及显式处理Typeface.Builder空值/系统DEFAULT返回，保留原断言，并增加同路径第二种正常字体替换。最终实测字体作用于代码/行号、取消和未确认重建不提交、跨标签/重建保持Content/选区/撤销、坏字体/超限/缺失回退、恢复默认及源文件不写盘。测试字体及原始字体备份原样恢复，当前设备原font.ttf缺失基线独立核对保持，缓存仅两份共2618452字节。

最终主APK51020925字节，SHA256 e3f9335f541968ef6f382d33e722424b50a63726148ee44c948f0465a17a0172，签名/DEX/组件pin及设备独立摘要一致，保留数据安装。最终测试包SHA256 bf78d6a67951c5e15909a5e343ddf74c923070be29005d338e5324dd9131af4b；字体用例及首轮回归使用6fe44c45…99f90f测试包，前者仅修改IdeLanguageUiTest.menu滚动定位。三个原项目及旧5f5d9559语言目录保留，测试工程和下载/字体备份清理，正常入口恢复。本机约62GiB可用，6022约56GiB，未进行新独立组件编译或启动本地容器，未改7022用途。

固定上游全树核对仅发现autoSave偏好定义/设置项，没有关闭或生命周期执行调用，已将自动保存执行能力从移植缺口更正为上游缺口，不加入无效开关。整体仍InProgress；Java导入/完整重载/代码动作、其他XML覆盖、语言分析与作用域块、布局预览/设计器、LogSender运行日志及其余兼容任务未完成。未提交或推送，原有脏改动和7个X11子模块保留。


## Java 手动重载签名与公开交付

参照固定77ee1a3的SignatureProvider/FindInvocationAt/ScopeHelper，以原javac的lexer和attributed AST接入手动方法/构造器重载：可访问性、泛型接收者及方法界限、继承/外层作用域、静态上下文/导入和词法同名遮蔽；支持new/this/super、varargs及数组clone合成签名回退。已解析签名优先并标记，错误或歧义调用不声称已解析。参数定位排除字符串/文本块/注释/泛型/数组/lambda和嵌套调用内逗号；无参数显示不再产生“第0参数”。至多256重载、标签8192字符，超限明确失败。仍为手动适配，无签名文档/依赖源码参数名补充、自动触发或原完整签名窗口。

组件全部在6022/Linux/Corretto17构建：28项组件测试零失败，最终源码ZIP远程干净离线复现字节一致。首次旧候选离线复现缺Maven Central依赖缓存，联网补齐后再复现，不将其描述成首次离线即成功；两个旧候选6c5160…/fd6cf1…仅内部验证，未发布。宿主消费最终SHA42a3预编译JAR，199项检查零失败、1项Linux专用跳过；未在macOS构建独立组件。

最终APK上签名设备用例29.485秒通过，覆盖真实同步的自定义app/code及另一未保存草稿提供的重载、构造器可访问性、varargs/嵌套参数、零参数、重建取消native进程组、撤销重做及源文件不写盘。首次签名2487ms，6个native请求同时最多1个新任务目录。另7项Java自动补全、设置/字体、关闭及Java/XML格式化回归116.410秒通过；8个不同设备用例最终全部通过。

保留两次准备阶段失败：旧候选首次Gradle同步超过600秒，未进入签名断言；之后仅为隔离测试工程增加C1，生产Gradle参数与同步/签名超时未变，真实模型179518ms接收。该轮在首次签名操作前被Pixel Launcher系统ANR弹窗抢焦点，截图和焦点证据保留，点可见Close app后，同一最终APK复用已校验真实模型通过；未伪造模型或更改AVD。Redo只检验Sora恢复的编辑文本，测试主动移动的游标不是一次编辑；签名请求/重建期间仍严格检查光标保持。

最终主APK51021393字节，SHA256 43fb99086d5b6f11003b72e1a28ac6ecf12423749c4a324df4d2383d1de7c5e1；测试APK940108字节，SHA256 b5cab6c90f6dbc62794537c61409b88c203b630919080318128241a3d003e6a7。签名、DEX/固定组件及设备独立摘要均一致，保留数据安装。测试项目/模型、指标和未发布fd6安装副本已清理，ImportedProject/MyApplicationV/VerifyWelcome、旧5f5d9559语言目录及原font.ttf缺失基线保留，正常入口恢复。

用户明确授权后，Java v2 JAR（7776497字节，SHA256 42a3efcc0982a5d636c8bfc90a9d698dcb3f305c9b91ae1dd482c1d58ef56c00）、对应源码ZIP（2525865字节）与固定配置（307字节）已发布至原ide-components release，不覆盖旧资产。三个资产匿名HTTPS大小/SHA全匹配；设备临时移走已校验安装副本并确认v2下载缓存不存在，实际宿主公开下载/原生格式化/重建/撤销42.718秒通过，下载和安装摘要均为42a3，备份移除。此为8个不同用例中的Java格式化复跑，不重复增加独立用例数。详见evidence/signature-verification.json、signature-delivery.json和signature-public-device.json。

6022及Corretto17再次检查正常，远程约56GiB、本机约62GiB可用；未启动本地容器或改变7022用途。整体继续InProgress；Java导入/代码动作/依赖源码导航、签名文档/自动窗口、其他XML/schema、作用域块/其余设置、布局预览/设计器、LogSender运行日志及更广泛兼容验证仍待完成。未提交或推送，原脏改动及7个X11子模块保留。

公开下载回归后追加只读核对：三个原项目及旧语言任务目录不变，本轮安装备份已删除。正常入口am start -W曾在ExternalStoragePermissionActivity阶段等待超时，之后窗口焦点确认为LocalGamesActivity，与TermuxActivity中Games模式路由一致；未更改权限或用户模式，不将该启动等待超时计为成功启动测例。


## Java/XML 候选退格刷新与 Java 短进程 C1

按固定Sora ce8de8e的EditorAutoCompletion.onContentChange接入可见候选的同一行单列退格刷新；等待/运行中的删除刷新可继续退格，取消旧native请求并重新去抖，只发布最新草稿/版本/打开集合及光标对应的语义候选。无可见或待刷新候选的删除、批量/跨行删除、撤销重做及组合输入中的删除不启动删除查询，保持原2秒空闲/1秒轮询和切换/失焦/重建取消。Sora自己的监听器可能先隐藏弹窗，因此在IdeCodeEditor.afterDelete调用super前保存该次删除前的可见状态，finally恢复；未修改固定Sora源码。

默认Java策略的一轮普通complete请求确认超过90秒RPC上限，调用栈保留；另一轮在新增退格/选择/撤销断言通过后，后续普通补全出现通用错误，未保留其具体异常，不将两次原因直接等同。Java短进程改用XML已采用的TieredStopAtLevel=1，同一已发布JAR和Xmx512MiB不变，metadata20秒、语言90秒及界面等待均未放宽；生产Gradle参数未改。无message的TimeoutException现在显示本地化“操作响应超时”，不再显示文件读写失败。未新增持久进程或增量分析缓存，也不将该策略当作已证实的唯一超时根因。

最终201项宿主检查零失败、1项Linux专用跳过；新增两项验证删除后拒绝旧候选/新前缀替换与撤销，以及ContentChangeEvent期间弹窗被隐藏仍保留删除前可见状态。最终APK上的9个不同设备用例通过：Java自动补全57.920秒，XML自动补全532.340秒，重载签名27.501秒，字体/设置、两个关闭和Java/XML格式化6项71.114秒。Java/XML新用例直接断言存活native组脚本使用C1；从draft退格至dra后出现drawOnly、从tr退回空前缀后选择false、连续退格取消旧组、无弹窗/批量删除不请求、草稿/单步撤销及切换/重建取消均验证。Java/XML/签名分别观察7/11/6个新native任务目录，同时最多1个，源文件未因语言操作写盘。

Java首次native启动距输入3069ms、弹窗4117ms；XML首个候选27467ms、后续4964ms，开始时已有1份SDK索引，后续资源草稿和请求未重写SDK索引，不把本轮说成清空索引的冷启动回归。Java/签名复用a7b76122项目的真实模型（原同步390095ms）。临时执行脚本给XML传错复用参数名：XML实际新建并同步00f8f7ad项目，指标real_model_reused=false；532.340秒包含该真实同步，不是纯界面或单次请求耗时。两个模型已直接从设备读回保存；已纠正报告与临时脚本，未伪造模型，未为强行符合复用叙述重跑成功用例。

过程保留4次运行器启动ANR、1次附着失败、1次System UI ANR抢走项目对话框焦点，以及上述默认Java策略的两轮失败。关闭已截图确认的System UI“Close app”后确认焦点恢复；原模拟器Android系统曾重启一次，既有QEMU PID与AVD配置/用户数据保留。两个已安装APK执行Android ART speed优化，APK内容未变；验证环境包含该优化，不承诺默认安装冷启动耗时。宿主窗口检查工具另有1795.925秒挂起后超时，无可用窗口操作成功证据，后续仅通过ADB推进；没有把这些失败或检查尝试计入最终通过用例。完整日志、各轮APK映射和验证限制见evidence/completion-delete-verification.json。

最终主APK51021865字节，SHA256 39828f3480755a33b61040a0e293a171c48549da1a6bfb9a89f95ddb57143920；测试APK940108字节，SHA256 73fa91aa3834db8b3f668b119c99069e445038873b80db9614f5f145dfce95c3。签名、17份DEX边界及四个组件pin检查通过，保留数据安装，设备独立摘要一致。Java/XML/tooling仍消费原固定预编译组件，本轮未构建或公开发布独立组件，未启动本地容器或新增AVD；6022/Linux/Corretto17检查正常，远程约56GiB可用。

两个本轮测试项目及模型、指标已精确清理，ImportedProject/MyApplicationV/VerifyWelcome及原5f5d9559语言目录保留。9项设备用例包含设置/字体恢复，原脏改动和7个X11子模块保留，未提交或推送。整体继续InProgress：Java导入/代码动作/依赖源码、签名文档及自动窗口、其他XML/schema/命名空间、其余动作/设置/作用域块、布局预览/设计器、LogSender运行日志及更多AGP/ABI/物理旋转/进程死亡验证仍未完成。

## Java 导入补全与类型自动 import

本轮新增核心能力：import语句可补全包、平台/依赖/源码类型、成员类型及可访问静态成员；普通标识符前缀至少2个code point时，未导入顶层类型进入手动/自动候选，选中后替换完整标识符并添加import。其他未保存源码的真实声明参与库存；显式导入、同包/局部/成员类型及类型形参冲突不重绑，通配歧义以显式导入消解。保留普通许可证头、类JavaDoc、package注解和CRLF。两处修改以一次Content batch撤销/重做，不写盘；库存100000类型/候选1000项有界，超限明确失败。自动静态方法导入、诊断修复/整理导入及完整代码动作未接入。

6022/Linux/Corretto17完成40项组件测试，无失败/跳过；对应源码ZIP远程干净离线构建字节一致。首轮38项候选未发布，新增通配歧义测试发现旧scope候选覆盖importEdit，修复后最终40项全部通过。宿主消费最终c0c09预编译JAR，204项检查无失败、1项Linux专用跳过；包含真实Sora的双编辑单步撤销/光标、非法importEdit拒绝和真实组件RPC。两次宿主测试编译错误已修正后通过，未声称首编即成功；未在macOS构建独立组件或启动本地容器。

最终APK的聚焦设备用例163.743秒通过，真实创建ui-import-eaaa8b24-7be0-458c-8197-045fd7c811d6并完成137583ms原生Gradle同步，使用实际自定义app/code模型，不是模型复用。另一未保存草稿从disk包改为models，Imported进入自动候选；选中后同时加import并替换ImpTail，光标正确、注释/JavaDoc保留、单步撤销/重做及重建后撤销通过。包java.util、static CONSTANT、嵌套Nested及已有导入不重复的手动链路全部通过，两文件磁盘内容不变。未重复全部外围回归，metadata20秒/语言90秒上限未改，仅隔离测试工程Gradle使用C1。

主APK51021865字节，SHA256 efe102d1d6ddf4fd000fa772abfdb37cbf9f8e9c34b4ec2923c3ac5d3a538868；测试APK940108字节，SHA256 77175425c21fbea64ab01259f21c6963e6c3bdcba7841ef8bb876824aaf41158。签名、17 DEX边界、组件pin与设备安装摘要均核对，保留用户数据。测试项目、对应模型及指标已精确清理，三个既有项目和旧5f5d9559语言任务目录保留；正常入口启动命令已提交，不将该命令等同于完整启动测例。

Java v3 JAR7786881字节（c0c09b2a…6204be8）、对应源码ZIP2533655字节和固定配置307字节已备好，见evidence/imports-delivery.json。尚未公开发布，未尝试上传，不能沿用上一组Java v2的授权；候选APK的v3公开URL尚不可用，当前设备使用已校验的私有安装副本。整体仍InProgress，未提交或推送，保留原有脏改动和7个X11子模块。

## Java v3公开交付与诊断添加缺失导入（2026-11-28）

用户明确批准后，c0c09 Java v3的JAR、对应源码ZIP和固定配置已发布至原ide-components release，未覆盖旧资产。三个资产匿名HTTPS大小/SHA均匹配。设备移走该SHA私有安装副本，并确认v3 archive/part均不存在，由实际宿主正常下载7786881字节，下载与安装SHA均为c0c09，组件任务VERIFIED。公开交付缺口闭合，见evidence/imports-public-download.json和imports-public-device.json。

参照固定AddImportAction/DiagnosticCode接入当前文件诊断“跳转到问题/添加缺失导入”：只接受ERROR及compiler.err.cant.resolve.location、完整且至少2个code point的Java标识符。使用现有已发布imports-v1协议查询平台/依赖/未保存源码类型，只保留完全同名且需新增import的候选；用户选择后只插入header import，不改原标识符，保留逻辑选区、Content及单步撤销/重做，不写盘。全部打开草稿/版本/缓冲区/集合和原选区参与过期校验；销毁关闭动作/候选弹窗并取消共享native请求。其他文件诊断先跳转，单字符类型、静态方法、批量修复/整理导入及其余代码动作仍未覆盖。

208项IDE宿主检查无失败、1项Linux专用跳过；新增3项诊断范围/精确候选/Unicode检查及1项真实Sora的只加import/选区/单步撤销检查，真实预编译组件RPC也验证原生诊断到其他未保存源码类型的完整传输。APK/设备测试包组装通过；本轮无需新增组件构建或公开发布资产，6022预检Linux/Corretto17正常，远程可用约55GiB，未启动本地容器或使用7022替代。

最终APK上的聚焦设备用例298.989秒通过，实际新建ui-import-99ca0533-55a8-4763-a1ae-025128623a5c并完成239592ms真实同步，非模型复用；原自动/手动import、另一未保存草稿、包/static/嵌套类型、已有导入不重复以及新增诊断跳转/取消/候选选择、只加import/选区保持、单步撤销/重做/重建后撤销及重建关闭未选候选均通过，两文件磁盘不变。本轮未重复全量外围设备回归，原20/90秒RPC上限不变。

最终主APK51023261字节，SHA256 e786e0f3017af122ff55d81f6ab985ab6c88d90c81650561887cba56f4dac25d；测试APK940108字节，SHA256 e785a4ed571d48d4daf2ee75b9b1d939009906b3d5a7123b9d16fa899acb152e。签名/DEX/组件pin及设备独立摘要一致，保留数据安装。测试项目、对应模型/备份/指标及本轮私有组件备份清理，三个原项目及旧5f5d9559语言任务目录保留；删除不再需要的旧APK备份51021865字节，保留正常公开下载缓存。正常入口启动命令已提交，未将其当作完整启动测例。

整体仍InProgress：完整代码动作/生成/重构、依赖源码导航、自动签名窗口、剩余XML/schema、布局预览/设计器、LogSender运行日志及其余编辑器动作/设置继续待完成。未提交或推送，保留原有脏改动及7个X11子模块。完整证据见evidence/import-fix-verification.json。

## Java 自动参数提示与符号配对（2026-11-28）

新增独立且默认关闭的“自动显示Java参数提示”。按固定IDEEditor的(和逗号触发，以已发布Java v3的overloads-v1查询真实方法/构造器重载及当前参数；会话内单行1–2字符参数编辑刷新。Sora非焦点、可滚动窗口显示全部有界重载/已解析标记，并按原生参数文本边界加粗着色，泛型内逗号不参与宿主拆分。全打开草稿/版本/缓冲区/集合和折叠UTF16光标参与校验；输入法组合期间不发请求，切换/选区/失焦/实际滚动/菜单/暂停/重建取消，不写盘。保持2秒去抖/1秒轮询及20/90秒RPC；补全优先，候选可见时暂不叠加签名，诊断随后。签名文档、依赖源码参数名和增量语言缓存仍未接入。

按固定JavaLanguage/CommonSymbolPairs为Java编辑器注册独立的括号/尖括号及引号配对，支持引号包围选区和一次撤销；其他文件类型保持原输入行为。固定Sora的裸括号对因null替换钩子不执行，宿主提供显式钩子；commitText事务覆盖配对后的光标回移，避免误取消签名。当前是字符配对，不宣称完整语法上下文、Tree-sitter语言接口或原缩进规则已完成。

最终216项宿主检查无失败、1项Linux专用跳过，较上轮新增8项，覆盖快照/触发、泛型参数高亮/零参数/容量、独立偏好、真实Sora窗口/配对/选区/原子撤销及尺寸事务。初次编译的io名称遮蔽错误已修复；最初两轮配对检查分别暴露未注册和空钩子问题，失败XML/观察值保留，不计作最终成功。组件未修改或重建，6022原控制socket失效后安全恢复认证，Linux/Corretto17和约55GiB可用空间核对正常；没有本机组件构建、本地容器或7022用途改变。

首轮设备实际新建并完成ui-signature-123d61b2-6e4f-4616-86f2-263bd5b19556的真实同步，但自动窗口被状态行引发的编辑区尺寸/零位移USER_DRAG事件误取消，用例537.293秒失败。修复仅排除尺寸事务和零位移，保留实际用户滚动取消；不改超时或断言。最终APK复用该真实模型（syncedAt=1795826934796），签名用例127.764秒通过：另一未保存草稿的重载、括号配对、参数高亮/退格、varargs、字符串逗号、嵌套参数、保留撤销重建、原生进程组取消、空结果结束以及设置关闭不请求均通过。首个自动窗口实测3816ms；14个原生请求最多1个新任务目录，不承诺延迟。首轮失败与最终成功使用同一测试APK，证明未放宽设备断言。

同一最终APK上Java自动补全兼容用例90.660秒通过，复用同一实际同步模型，验证未保存草稿候选、退格扩展/连续取消、选择/整token替换/单步撤销和切换/重建/失效配置；7个原生请求最多1个新目录。共2个不同设备用例最终通过、3次执行含首轮失败，未重复全量外围回归。最终主APK51027269字节，SHA256 3d289d72c611c588cee94dc0afcad4ee8e6a9c6ac77d10f64067cd4fd297de79；测试APK940108字节，SHA256 1a088a81a5887dfc1ce11f54bae8c5a4af20c1c31b6f13081bbe4dc41097d68c。签名/17 DEX/组件pin和设备独立摘要一致，保留数据安装。

本轮工程、对应模型/备份、指标和51023261字节旧APK备份已清理，ImportedProject/MyApplicationV/VerifyWelcome及旧5f5d9559语言任务目录保留，正常入口启动命令提交但不等同完整启动测例。无需新公开发布授权；沿用已公开c0c09组件。整体仍InProgress，代码动作/生成/重构、依赖源码导航、其他XML/schema、布局预览/设计器、LogSender运行日志及其余编辑器动作/设置继续待完成。未提交或推送，保留原有脏改动。详见evidence/auto-signature-verification.json。

## 整理与移除未使用的 Java 导入（2026-11-28）

接入固定OrganizeImportsAction/RemoveUnusedImportsAction对应的两个独立动作，直接复用原ImportOrderer（Google排序/静态分组，可合并重复）及RemoveUnusedImports（javac AST名称及JavaDoc扫描）。不是完整符号绑定：同名变量引用可能保留导入，原算法保留星号/JavaDoc引用并移除当前包/java.lang导入。无需Gradle模型或平台/依赖类路径。新metadata importActions=google-v1，输入128Ki UTF16，原20/90秒RPC不变；不宣称绑定消歧、批量修复或完整样式设置已移植。

宿主先展示原文/修改后预览，确认前和排队应用前复核全部打开草稿、版本、缓冲区及集合。仅替换公共前后缀之间的最小区间，不拆代理对/CRLF，保留Content和一次撤销/重做；正文选区按长度差映射，修改区内相对钳制。取消、重建不应用，不自动保存。设备真实验证CRLF、许可证/JavaDoc及正文不变、正文选区、预览取消/确认、撤销重做/重建和原生组回收。

6022认证恢复后确认Linux/Corretto17及约55GiB可用空间，最终48项远程组件检查零失败/零跳过；对应源码包远程干净离线重建为同一36fbb811…9824238 JAR。初轮1项测试误把字段声明名当作引用，改用实际IdentifierTree变量引用并增加仅声明不引用时删除的断言后全部通过，未改上游算法。组件编译/测试/源码复现仅在6022，未启动本机容器或使用7022替代。221项宿主检查零失败、1项Linux专用跳过，新增5项预览区间/容量/UTF16/真实Sora原子修改回归，真实组件RPC也覆盖无模型导入操作。初次宿主运行被缺少新预编译缓存的守卫停止，经fetch-components校验复制远程JAR后通过，没有本机组件构建。

最终主APK的导入设备用例50.981秒通过：ui-import-actions-38600770-4e09-4d3f-9ac2-bcdb47b70012为无Wrapper/无Gradle模型的隔离工程，独立核对未创建模型；5个原生请求最多1个新目录。首轮34.593秒在打开文件前失败，原因是测试定位器漏用文件树已有contentDescription；只修测试定位/工程复用，功能断言和主APK不变。原有Java格式化/重建/撤销另36.737秒通过。2个不同设备用例最终通过，3次执行含首轮导航失败，未重跑全量外围回归。测试包重装后可选ART优化客户端40秒超时；安装/摘要已成功，之后进程核对无dex2oat，两项用例正常完成，不据此认定产品失败。

最终主APK51030561字节，SHA256 c7a367f14eff8932cd1031aaa99d74a6be39182da0537462beb78d9a4c6bc946；最终测试APK940108字节，SHA256 16115560f07cc74b7a573850e7daeed211db636e746e50924a0ed902a38381b9。签名/17 DEX/组件pin及设备独立摘要一致，保留用户数据安装。隔离工程/指标已清理，三个原项目及旧5f5d9559语言目录保留，稳定APK备份51027269字节留到公开下载验证后再删。

Java v4 JAR7787165字节（36fbb811…9824238）、对应源码ZIP2535895字节（b5630f34…e41049c）和固定配置307字节已备好，见evidence/import-actions-delivery.json。只读核对目标ide-components release无本组三个文件，尚未上传、没有新的自动审批拒绝。新公开发布授权待获取，不能沿用上一组资产的逐组授权；候选APK当前使用已核验私有组件副本，新URL尚不可下载。整体保持InProgress，其他代码动作/重构、依赖源码导航、布局预览/设计器、LogSender运行日志等仍待完成。未提交或推送，保留原有脏改动。详细证据见evidence/import-actions-verification.json。


## Java v4 公开交付闭合

用户明确允许后，36fbb811…9824238 JAR（7787165字节）、对应源码ZIP（2535895字节）与固定配置（307字节）已发布到原ide-components release，不覆盖旧资产。三个资产匿名HTTPS重新读取的大小/SHA256全部匹配，见evidence/import-actions-public-download.json。

确认原Pixel Fold/已安装主包与测试包摘要及无活动任务后，移走v4私有安装副本，并确认archive/part均不存在。实际宿主从公开固定URL下载，组件任务VERIFIED，下载与安装副本SHA均为36fbb811…9824238。导入动作聚焦设备用例36.395秒通过，含排序/未使用项移除、预览取消/应用、正文选区/CRLF、单步撤销/重建与原生请求取消；无Gradle同步，未创建或修改模型。此为既有用例的公开下载复跑，不增加不同用例数；本阶段累计2个不同用例最终通过、4次执行含首轮导航失败。

本轮工程/指标、私有组件备份及待公开交付的51027269字节旧APK备份已清理，正常公开下载缓存保留。三个原项目、全部11份既有模型及旧5f5d9559语言目录均独立核对保留。主APK仍为c7a367f1…c6bc946，未重编译或重装。正常入口启动命令不等同完整启动测例。详见evidence/import-actions-public-device.json；完整移植仍InProgress，未提交或推送代码。


## 依赖源码导航与真实 AGP 库枚举修复

宿主从 Java 原 IdeaSingleEntryLibraryDependency.sources 和 Android 可选 Library.srcJar 导出 binary→source 附件关联；tooling 显式适配补回上游复制器遗漏的 srcJar，原锁定源码字节不改。Java v5 通过 sourceNavigation=attachments-v1 宣告能力。项目内定义优先；依赖按 javac 实际选中的二进制 URI 关联源码包，定位最外层 Java 源文件后在独立内存编译上下文按声明类型、成员及擦除参数匹配，支持重载、构造器、字段、嵌套类、继承、泛型和 varargs。缺少包/条目/精确声明时无结果，不猜测同名库，不解包或把依赖源码注入项目诊断。

只读标签复用 Sora 与有界历史，支持搜索/复制、返回/前进及关闭后历史重开，保留原文件草稿、光标、撤销；保存及替换隔离。恢复状态只放一份未转义源码，避免 text/saved/JSON 三份重复接近 Binder 容量。单文件受原 128 Ki UTF16 上限限制；不提供依赖只读页内部语言查询、Kotlin、反编译或 SDK/JDK 源码自动发现。

6022 Linux/Corretto 17.0.10+7 及约 55 GiB 空间核对正常。59 项 Java、4 项 tooling 远程检查全部通过；最终对应源码在 6022 干净离线重建，两份 JAR 均字节一致。Java 第一次下载超时、tooling 下载连接中断，构建本身成功；恢复 SSH 并用传统 SCP 取回原作业、核对远端 ZIP/产物 SHA 和测试报告，没有本机组件构建、容器回退或使用 7022。

首次 Java 设备用例 306.855 秒通过，其中真实 Maven/IDEA 同步 244507 ms；恢复状态修正后复验 26.221 秒通过。补充真实 AGP 外部库验证时，193.032 秒用例在库类型断言失败：原始模型 type=2，宿主原先只识别 JAVA_LIBRARY 字符串，确会漏掉 Android 库依赖。按固定 builder-model 的 PROJECT/ANDROID_LIBRARY/JAVA_LIBRARY/RELOCATED/NO_ARTIFACT_FILE 五种枚举兼容数字与名称；未知类型拒绝。新增真实模型录制和项目/AAR/JAR/重定位图回归。初次宿主录制测试误取根 Java 模块，已改按文件归属选择 app 模块，保留原类路径断言。最终 230 项宿主检查零失败、1 跳过。

最终主包上，复用同一真实 Android 模型的原生平台/外部 JAR 诊断及无附件定义检查 12.944 秒通过；该 AGP 模型确未提供 srcJar，不把 Android 自动源码取得列为已完成。最终只读导航复跑 34.758 秒通过；普通可编辑导入预览/取消/应用/撤销/重建回归 29.868 秒通过（数字枚举修复前的同一功能主包，后续只改 Android 库适配）。本阶段 3 类设备用例最终通过，共 6 次执行含 1 次初始 Android 枚举失败，未把同用例复跑计为新增能力。

最终主 APK 51031029 字节，SHA256 af82cebcad933c9c63ade989a8e2e489a0bba5f66e5f478615e2c1bff35a1749；测试 APK 940190 字节，SHA256 aed96f42f61d8c15daac30381fed123b8b58950653ebdde05ab95934828288c3。签名、17 DEX 启动边界、固定组件 pin 及设备摘要均核对。两个隔离工程/对应模型和任务、测试指标已清理，原 3 个工程、全部 11 份原模型摘要及旧 5f5d9559 语言任务目录保留，恢复先前已完成任务记录。旧稳定 APK 备份保留到公开交付验证后；正常缓存和本轮私有组件副本保留。

Java v5 JAR 7796441 字节（20958354…c62bd9）、源码 ZIP 2542158 字节和配置 307 字节；tooling v3 JAR 18206447 字节（b489cef5…1962b8）、源码 ZIP 7584355 字节和配置 302 字节，均已备妥并验证。六个新名称在既有 ide-components release 中不存在，尚未上传，没有新的自动审批拒绝。清单见 evidence/dependency-source-delivery.json；需取得本组六资产公开发布授权，之后再做公开正常下载验证。未提交或推送，原有脏改动和 X11 子模块保留。


## Java v5 / tooling v3 公开交付闭合

用户明确批准六个新资产后，已发布到 jiaxinchen-max/termux-app-packages 的原 ide-components release，未覆盖或修改 29 个既有资产（ID、大小、更新时间一致）。六项 JAR/对应源码 ZIP/固定配置均通过匿名 HTTPS 重新读取，字节数与 SHA256 全部一致。详见 evidence/dependency-source-published.json 和 evidence/dependency-source-public-download.json。

核对原 Pixel Fold API 35、主包/测试包摘要及空闲状态后，移走 Java v5 与 tooling v3 两个私有安装副本，确认各自版本的 archive/part 均不存在。原宿主实际从公开固定 URL 下载两组件，任务均 VERIFIED：Java 7796441 字节、tooling 18206447 字节，安装和下载缓存 SHA 与发布资产一致。随后完成新隔离 Java/Maven 工程真实同步及完整只读依赖导航用例，119.937 秒通过，含精确重载、只读搜索/保存隔离、单份恢复状态、关闭后历史重开、草稿光标和撤销。此次仅为既有用例的公开下载复跑，不增加不同用例数；本阶段累计 3 类设备用例最终通过、7 次执行含 1 次初始 Android 枚举失败。

本轮隔离工程/对应模型和任务、指标及两个私有组件备份已清理，原 3 个工程、全部 11 份模型摘要及旧 5f5d9559 语言任务目录保留，恢复原先已完成任务记录。移除已不需要的旧本地主 APK 备份 51030561 字节；正常公开下载缓存保留。主包仍为 af82cebc…f35a1749，测试包仍为 aed96f42…8288c3，未重建或重装 APK，未重新构建组件。设备验证证据见 evidence/dependency-source-public-device.json。完整移植仍 InProgress，AGP 未提供的源码附件取得等剩余范围保持原记录；未提交或推送代码。


## Tree-sitter 语法插件 v1

已实际接通Java/XML/JSON/Kotlin/日志原语法、局部作用域及跨度，使用原查询生成代码块；可选设置默认关闭，保留原补全Language、草稿与撤销。编译26份原源/提取方法，官方4.3.1四ABI JNI在外部载荷，只有当前进程六库进入只读私有缓存。2项定向宿主、4.711秒引擎/30.447秒真实界面/12.152秒无候选公开下载通过；JAR2694196字节、源码ZIP4633461字节及pin已新增公开，110旧资产未变，release共113。SDK源码新目录离线复现JAR/ZIP均字节一致；原AAR native字节是固定官方输入，未声称从C/C++重建。主APK48893757字节，仅增1988字节，17DEX/15676类，隔离核验通过。完整语言/自定义捕获配色、缩进/newline/增量树及其他迁移范围仍待。见evidence/treesitter-verification.json。


## Tree-sitter 语言配色 v2

原LanguageParser、LanguageScheme/StyleDef、颜色函数及TreeSitterSpanFactory共32份原源码/提取面实际编入外部SDK插件；独立ThemedSyntaxPlugin扩展ABI保留v1基础接口。自定义fg/bg、粗体/斜体/删除线、补全标记、HEX resolver和local规则已接通，解析仍在插件，宿主仅有界快照/颜色ID。修复原Sora静态接口工厂与D8差异、重复边界、元数据遮盖、同起点优先级和Kotlin nullable问号范围，SCM原字节不变。2项宿主、3.556s新引擎/14.454s真实热重载界面及3.831s受影响五语言检查通过；JAR2704637字节、源码ZIP4648088字节和pin三资产已公开，113旧资产保持、release116资产。源码新目录离线JAR/ZIP均字节复现；native仍为固定官方AAR输入。主APK48893757字节、17DEX/15680类，独立安装摘要一致、实现隔离通过，体积较v1不变；未重复旧下载流程。仍待补全API/type元数据及文字、语言缩进/newline/增量树和其他移植范围。见evidence/treesitter-palette-verification.json。


## 2026-11-30 补全类型/API文字与Java v15已交付

原AndroidIDE七份API parser/registry/model在6022编入独立JVM模块；从实际javac符号与选定android.jar相邻API表取得版本，用原Types.SignatureGenerator生成擦除成员描述符。项目源码/其他JAR不能借用平台信息，坏/缺数据保留补全，取消仍生效。宿主复用锁定原ConstraintLayout候选层级，分开label/detail/type/API颜色，显示新增/弃用/移除API，复用清空旧元数据。

11项定向远程、4项宿主及41.222秒真实工程设备流程通过；API23 setForeground、API26 setFocusable(int)、boolean重载无额外API、四种独立色、实际候选选择和单步撤销均通过，零同步、唯一新探针删除、既有工程保留。首次设备执行因测试开始前ART启动ANR退出，预编译后只重跑本专项。远程新目录离线JAR复现一致，Kotlin/annotations运行依赖及对应源码/许可固定；源码ZIP始终留远程或内存转发。JAR9766679字节、源码ZIP3329659字节与pin新增公开，116旧资产未变、release119资产。主APK48895573字节、17DEX/15683类，仅增1816字节，API引擎隔离及设备独立摘要通过。每请求仍解析API表，持久缓存未加入；完整语言缩进/newline/增量树及其他范围继续待移植。见evidence/completion-api-verification.json。


## 2026-11-30 原Java括号换行v3已交付

原BaseNewlineHandler、TSBracketsHandler和TSCStyleBracketsHandler进入按需DEX，总35份原源/提取面。生成副本仅将完整TreeSitterLanguage依赖换成不可变Tab策略，并保留当前/EOF前一行的LF/CRLF/CR与实际光标回移长度；默认string遵循原completion=false。独立NewlineSyntaxPlugin不改旧ABI，宿主继续使用IdeCompletionLanguage，设置/销毁清理规则，Java以外不注册这组处理器。

12.126s新引擎和28.084s真实UI首次通过：IME/硬件Enter、空格/Tab、CRLF、重建后单步撤销、切换JSON、设置关闭回退及不写盘，零同步。JAR2706488字节、源码ZIP4653240字节/pin已公开并匿名核验，119旧资产不变、release122资产；新目录离线JAR/ZIP字节一致。主APK仍48895573字节，17DEX/15684类，设备独立摘要及实现隔离通过；未跑旧全量回归。完整TreeSitterIndentProvider、查询缩进、增量树和整体迁移范围仍未完成。见evidence/newline-verification.json。


## 2026-11-30 系统预览本地字体JVM v4 / ART v13已交付

同一原AGP ResourceSet/ResourceMerger新增FONT文件项，透明保留TTF/OTF与字体族XML、覆盖/等优先级冲突/限定符。宿主只扩展有界快照/库存与fontFamily选择器；SDK Typeface.Builder、原生AAPT2及Resources/FontResourcesParser/LayoutInflater负责加载和渲染。每二进制1MiB/XML64KiB和总资源限制沿用，字体族最多32项，只接直接本地二进制，不接provider/集合/WOFF/字体族链。旧可编辑画布仍不解析资源字体，系统只读预览实际生效。

6项远程/2项宿主、3.047s引擎四组严格像素/9项拒绝、27.456s真实设计器流程通过；复用贪吃蛇模型，真实JVM RPC保留字体字节，选择、原生字体、重建、草稿应用一次撤销/重做/保存均通过，零同步、唯一探针清理、五个既有工程保持。首轮像素暴露受限Context使TextView跳过getFont（Android15固定源码已核对）；仅验证过的本地字体档案启用字体查找，既有provider/反射属性拒绝、BootClassLoader和控件白名单保留。首轮界面测试异步保存断言未等待，修正测试后仅重跑该项。

JVM JAR7518322字节/源码ZIP3938340字节与ART JAR812439字节/源码ZIP2842914字节及两pin六资产已公开并匿名核验，122旧资产不变、release128资产。JVM新目录离线JAR一致，SDK新目录离线JAR/ZIP均一致；独立JVM源码ZIP只在6022或内存中。主APK仍48895573字节、17DEX/15684类，设备独立摘要和实现隔离通过。生成/依赖资源、合并Manifest/theme、原可编辑字体与其他移植仍待。见evidence/fonts-verification.json。


### Tree-sitter v4：原Java查询缩进已交付

编译原TreeSitterIndentProvider/contentExt/nodeExt，共38份原源码/提取面。Sora换行前构造虚拟目标行，由原provider计算缩进；原树/查询/UTF16缓冲调用内关闭。保留补全Language和旧插件ABI，Java括号双换行优先。生成副本修正Tab实际UTF16位置、二次左移和false行标记遮住同起点祖先，原SCM字节不改；XML/JSON旧捕获与原provider不兼容，未冒充已支持。

3.997s引擎8类规则及有界/取消回退、23.975s真实IME/硬件Enter、Tab/重建单步撤销/关闭回退通过，零同步，五个原工程保留。32Ki UTF16/2048行、20ms原生解析和协作50ms请求预算；实测暖请求最大56ms、首个UI Enter25ms，不能将预算声称为硬实时上限。首次ART强制预编译时Android框架重启，恢复期startup ANR发生在测试开始前；复用编译后两专项通过，未清数据或重建AVD。

JAR2714830字节/源码ZIP4665169字节/pin新增公开且匿名字节核验，128旧资产保持、release131资产；新目录离线JAR/ZIP均一致，native仍复用固定官方AAR。主APK48895573字节/17DEX/15685类，体积不变，独立安装摘要及实现隔离通过。其他语言缩进/换行、增量树和更广迁移仍InProgress。见evidence/indent-verification.json。


### Java v16：单字符类型诊断导入

审查固定AddImportAction/AddImport的精确public顶层类匹配后，复用已移植JavaImports库存/可访问性/冲突/header编辑。独立language/add-import重新核对当前真实编译错误及IdentifierTree范围，先按完整simple name筛选再解析类型，支持C及单码点补充平面标识符；不放宽自动补全2码点阈值，也不扫描大量同前缀候选。宿主固定诊断副本并沿用全草稿/版本/集合/选区收据。

7项6022专项、5项宿主及44.312s真实Snake模型流程通过：另一未保存草稿包名、单字符C、取消/重建/选择、CRLF/类注释/选区、单步撤销重做和零新增同步。初始设备末尾把所有诊断视为错误；实际只剩原SnakeActivity的VIBRATOR_SERVICE弃用警告，修正为拒绝ERROR后只重跑该项。压力夹具public类文件名及克隆时误过滤的7份名为build路径均已修复，原锁核验通过。

JAR9768987字节/源码ZIP3332646字节/pin已公开，131旧资产保持、release134资产；6022新目录离线JAR一致，源码ZIP只在远程或内存转发。APK仍48895573字节/17DEX/15685类，设备独立摘要及实现隔离通过；原工程和用户数据保留。静态/嵌套类型的诊断导入、批量动作/其余重构及全局迁移仍InProgress。见evidence/exact-import-verification.json。


### 设计器生成资源：tooling v4已交付

审查AGP8.6.1 DependencyResourcesComputer/DefaultSourcesProviderImpl/SourcesImpl后，复用原AGP v2模型导出的generatedResourceFolders，显式加入等优先级的资源专用DefaultSourceProvider。位置为main/flavor/build type之后、专用variant源集之前，ideGeneratedResources=true，无Java/Kotlin目录；不猜目录或自动生成。原ResourceSet/ResourceMerger及SDK AAPT2/Resources/LayoutInflater继续处理选择/渲染。旧模型声明生成目录却无组标记时，设计器以现有本地化过期提示要求重新同步，避免静默缺资源。

7项远程/3项宿主通过，JAR和对应源码在6022新目录离线复现一致。设备创建唯一freeDebug工程，真实同步435.824秒、resValue及完整APK构建160.542秒；原合并器与实际AGP均选择generated_title覆盖debug/main，专用freeDebug的variant_title覆盖生成值。设计器Activity重建后的两组原生TextView严格像素与实际10597字节APK一致。初轮全部功能断言通过后，测试清理把ide-jobs目录交给workspace专用删除接口，被路径保护拒绝；修正清理边界和嵌套偏好恢复后复用已验证工程，最终宿主22.358秒通过，零新增同步/构建。仅本轮新工程删除，原五个工程保留。

Tooling JAR18207501字节/源码ZIP7586646字节/pin三资产已公开并匿名核验，134旧资产保持、release137资产；源码ZIP只在6022或内存转发。SDK工具仍在本地/设备，远程只复用已有compileOnly平台输入编译JVM服务，未安装SDK或运行SDK工具。最终主APK48895573字节/17DEX/15685类，体积不变，设备安装摘要及实现隔离通过，远程工作区无残留Java。依赖资源、合并Manifest/theme、更多AGP/API及原可编辑inflater仍InProgress。见evidence/generated-resource-verification.json。


### Java v17：签名摘要与源码参数名已交付

原MarkdownHelper的摘要/标记转换实际进入独立JVM插件，生成副本移除未用MarkupContent模型耦合、拒绝原游标不前进的孤立右花括号、关闭JDK XML外部输入。薄适配限制4Ki UTF16/16层括号/256摘要节点，格式坏则保留摘要原文，超限不显示文档但保留签名。DocTrees提供摘要，保留固定编译器对内联标签后句号的切分行为，不另写句子解析器。

项目/其他草稿按实际方法符号取参数名；二进制复用现有JavaSourceNavigation的真实归属、擦除签名及有界ZIP读取链路，拒绝错库/错重载元数据。每附件最多一次编译后立即关闭，最多16文件/每文件1024方法和32Ki摘要，缓存只留字符串。label/parameters协议不变，新增可选documentation/parameterNames。宿主只排版和参数高亮，文档预算不足优先已解析重载，名字超总容量回退原类型，保留所有可显示标签。

21项远程（10项文档/附件＋11项受影响导航）、7项宿主及27.527秒设备流程通过：真实Termux JVM附件重载/泛型、另一未保存草稿、手动与自动签名窗口、varargs类型和名字整体高亮、重建取消与单次撤销，零同步。附件设备探针使用真实Snake模块加显式测试附件，不宣称新的AGP依赖同步；存储模型不改。工程、编辑器/最近项目偏好和IDE开关均独立核对恢复，新探针清理。

首个增量JAR与全新源码仅差一个匿名子类构造器LVT参数名arg0/task，反汇编证据保留；清理语言模块后正式JAR与新目录离线重建完全一致，未放宽摘要校验。JAR9782153字节/源码ZIP3343243字节/pin三资产公开且匿名核验，137旧资产保持、release140资产；JVM源码ZIP只在6022或内存转发。主APK仍48895573字节/17DEX/15687类，插件实现隔离和安装摘要通过，新增引擎字节只在可选载荷。完整/继承文档、更多SDK附件及全局移植仍InProgress。见evidence/signature-documentation-verification.json。


### LogSender公开生产入口验收已闭合

新增设备专项直接调用真实IdeLogInjection.prepare，在全新隔离getFilesDir下下载公开固定AAR，不提供私有候选或测试载荷。18,304字节/SHA256/协议、VERIFIED任务及debuggable注入脚本断言通过，3.323秒完成；用户既有组件缓存/工程/偏好不改，仅删除本次隔离目录。宿主无实现改动，未重复Gradle注入/跨UID日志旧回归。见evidence/logsender-public-metrics.json。


### 设计器依赖资源：资源JVM v5已交付

审查固定AndroidIDE模块/资源表与AGP8.6.1后，确认原tooling的HashMap不能提供覆盖顺序；同步任务私有SDK init直接调用项目原DependencyResourcesComputer.compute(false,null,renderscriptGeneratedResDir)，仅导出所选main变体的原ResourceSet低→高层、等优先级根及dependency标记，不启动构建。实际variant须匹配tooling模型；导出超限/不兼容不阻止普通同步。无资源依赖时保留旧预览，有依赖而缺少可靠输入则明确拒绝不完整预览。宿主只允许项目内及本次导出的Gradle caches依赖根，拒绝链接并保留16组/64根/128文件及既有字节限额。JVM严格boolean标记直接传原ResourceSet.setFromDependency，不另写依赖排序或合并器。

4项6022专项、7项新增宿主与11项原源集测试通过，源码离线JAR/ZIP字节一致。真实四模块debug同步294.080秒、设备内完整APK构建235.216秒；shared→second→first及外部AAR顺序、app覆盖、外部布局include/颜色、缺输出提示且不自动构建均通过。设计器重建后3组原生TextView与实际11,796字节APK严格像素一致，总流程553.703秒。最初Android JSON路径转义及测试库minSdk24/app21不匹配分别修复；复用唯一测试工程，不清数据或重建AVD。

JAR7,518,514字节/源码ZIP3,939,820字节/pin三资产公开并匿名核验，140旧资产保持、release143资产。安装主APK48,896,248字节/17DEX/15,689类，增加675字节，原五个工程/偏好/IDE开关保留。仅清理本轮3个结束任务、约15MB旧本地JAR和23MB远程复现副本；远程无本轮残留Java，公开交付原件保留。AGP版本、复杂依赖namespace/style/theme及完整可编辑inflater仍InProgress；合并Manifest为下一独立任务。见evidence/dependency-resource-verification.json。


### 设计器所选变体合并Manifest主题已交付

SDK同步私有hook复用AGP8.6.1公开SingleArtifact.MERGED_MANIFEST，只导出所选main变体原artifact路径，不猜目录、不执行合并或隐式构建。宿主复用现有有界Manifest解析及application/手选Activity主题界面；文件必须在项目内且无链接，原64KiB/XML/activity限额保留。旧模型/不支持的AGP没有新字段时保留原同源Manifest行为，重新同步启用新功能。已导出但尚未构建时返回空主题及构建提示，不冒用main主题。限定符资源重选和原合并资源链保持新Manifest来源。

5项新增宿主及8项原Manifest测试通过，正式SDK hook的app/library配置期导出探针通过。设备首轮两模块freeDebug同步331.162秒/完整APK构建246.232秒：专用variant覆盖main application主题，依赖Activity主题占位符由原AGP替换；默认application与手选依赖Activity主题跨重建，2组原生TextView与实际10,513字节APK严格像素一致，总673.511秒。无需新插件载荷或发布，原AGP/AAPT2/资源JVM v5/ART v13继续复用。主APK48,896,248字节/17DEX/15,690类，体积不增，安装摘要与实现隔离通过；原五工程/偏好/IDE开关恢复，仅删除新fixture和自有任务。

这是构建产物快照；修改Manifest/占位符后需重新构建，实时输入失效/未保存Manifest、自动布局归属及更多AGP/API/复杂父主题仍待，整体迁移仍InProgress。一次可选UI转储与成功测试收尾并发而返回非XML，未影响首次设备流程，临时文件已删。见evidence/merged-manifest-verification.json。


### 可编辑画布图片与根主题原生绘图：ART v14已交付

复用既有SystemLayoutArchive的AAPT2与公开PackageManager/Resources/Theme载入路径，提取共享openContext，并以LayoutArchivePlugin.Images提供不构造View的资源档案。PNG/JPEG/WebP/九宫格/密度选择和XML vector/gradient/bitmap均交Android SDK，无新解码器、资源排序器或绘图数学。每次返回fresh mutate Drawable，原XML adapter仍可回退。宿主只新增有界快照/档案归属与UI接线，依赖/源集沿用原AGP JVM v5；二进制局部主题明确提示系统预览，局部主题XML沿用原adapter子集。初次手动加载后Activity重建自动再准备；更换主题/配置拒绝旧档案，取消/关闭回收临时目录与facade引用，SDK对象保持正常缓存寿命。

27项受影响宿主测试（主题7/include9/源集11）通过。SDK新目录对应源码复现JAR/ZIP字节一致，132份固定资源依赖类只复用远程构建的官方pin字节，没有本地编译独立JVM组件。设备两项专项通过：两密度14组PNG/JPEG/WebP/九宫格/平铺/mipmap/adaptive原生控件像素、独立实例/关闭拒读/局部主题提示；真实画布7图、自动重建加载、快速连续重建归属清理、图片属性选择/一次撤销重做/磁盘不写通过，UI17.213秒。另仅补跑SDK引擎，增加非等比group/stroke/clip vector和ring/radial两夹具，累计18组严格像素、8.637秒通过。所有新设备用例零Gradle同步/构建，未重跑旧语言/游戏回归。初轮修正mipmap旧准入提示及测试提前采样图库占位图；不放宽像素容差。快速重建已验证结果与清理，不声称逐指令测得native进程中断。

ART JAR812,996字节（比v13增557）/源码ZIP2,844,141字节/pin三资产公开并匿名核验，143旧资产保持、release146资产。主APK48,897,304字节/17DEX/15,694类，增1,056字节，独立安装摘要及实现隔离通过。原五工程/编辑器与最近偏好/IDE开关恢复，新fixture及图片档案清空；清理7,983,954字节SDK复现副本，公开交付原件保留。可编辑资源字体/状态色、直接框架图形、局部主题二进制图片、更多原adapter及完整原inflater/元数据仍InProgress。见evidence/editable-images-verification.json。


### 下一项原TextView handler审查

固定AbstractParser/basicParseUtils/TextViewAdapter核对：fontFamily未注册，parseTypeface仅系统枚举；parseColorStateList只对parseColor的单色调用valueOf，未实现多状态XML。因此可编辑资源字体/多状态颜色列为可选SDK增强，不再作为原AndroidIDE迁移硬缺口。真正尚未接通的是原TextViewAdapter的六个compound Drawable、autoLink/linksClickable/marqueeRepeatLimit。下一步复用原handler及v14资源档案，生成副本修正Start/End相对setter与intrinsic bounds，验证SDK原生LTR/RTL及混合边。见evidence/text-drawable-handlers-source-audit.json。


### 原TextView余下handler：ART v15已交付

六边compound Drawable、autoLink/linksClickable/marqueeRepeatLimit真正连接到固定TextViewAdapter。原编译副本改SDK intrinsic/relative setter；新applyDrawables小ABI整组调用原handler，SDK源码核对RTL模式任一非空Start/End整体覆盖左右，缺边不回退。宿主在detached构造前解析继承方向，资源/框架图标复用v14档案，不传项目ID或新增解码器。autoLink最后重新赋text触发SDK spans，禁预览焦点；marquee_forever映射-1。重建自动加载保留资源需求，修复Dialog.onShow刷新晚于自动加载的框架图标空档案问题；错误保留到状态栏供重试。

3项宿主、两密度×LTR/RTL共28组严格原生TextView像素/compound padding通过（16.925秒），涵盖六边/混用/清除、PNG/vector/mipmap/框架图标、独立实例、链接spans/禁焦点、跑马灯及6类坏值；真实界面首次框架图标、重建自动恢复、属性@null/一次编辑撤销重做/磁盘不写/档案清理通过（83.665秒），整组103.182秒。没有新增项目Gradle同步/构建，未重复旧语言和贪吃蛇回归。初轮参照Context错误继承宿主禁RTL标志已修正并增加方向断言，SDK源码推翻最初物理fallback假设，失败日志保留；不把未实测的外部链接Activity行为写成验证结果。

JAR813,883字节/源码ZIP2,846,129字节/pin干净复现，三资产公开且匿名HTTPS核验，146旧资产保持、release149资产；主APK48,897,304字节/17DEX/15,696类，体积不增、实现隔离和安装摘要通过，五工程及偏好保留。独立JVM组件未本地编译。6022仍在线约54GB空闲、无Java残留。后续接原AdapterView/Spinner/ListView/GridView六份固定源码，审查已保留adapter-collections-source-audit.json；整体移植仍InProgress。见evidence/text-drawables-verification.json。


### 原集合控件：ART v16已交付

六份固定AdapterView/AbsSpinner/Spinner/AbsListView/ListView/GridView源加入按需SDK插件，共59份上游源/38个adapter。原三项示例生成器及ArrayAdapter(simple_list_item_1)通过编译副本工厂复用，entries原handler调用既有资源档案的Resources.getStringArray；本地数组最多64项、每项256/总8192UTF16，语言限定符和字符串引用由SDK解析，无新数组模型或解析器。SDK专用行Inflater隔离宿主AppCompat工厂，集合节点为XML叶子，SDK生成行不进入层级/草稿。接原列表旗标/selector/divider、下拉尺寸/背景及Grid列/间距/拉伸/gravity，保留默认逻辑padding并固定dividerHeight晚于divider。

2项新宿主及两项设备通过：en160LTR/zh320RTL共6组严格SDK控件像素、数组本地化/引用/空数组/65项拒绝、默认3项与6类坏值（5.097秒）；真实纯数组资源画布首次加载/重建、palette添加GridView与撤销、entries改空数组、单次编辑器撤销重做/磁盘不写/清理（14.928秒）。两profile不冒称笛卡尔4组合，Spinner原生参照显式使用原上游行样式，不宣称SDK XML Spinner默认行样式。初轮RTL像素差定位为宿主重设默认padding，修复并保持严格容差；没有项目Gradle同步/构建或旧游戏全量回归。

JAR820,554字节/源码ZIP2,856,381字节/pin新目录字节复现，固定132份JVM资源类仅重用远程字节。三资产公开并匿名核验，149旧资产保持、release152资产；主APK48,897,320字节/17DEX/15,697类，增加16字节，安装摘要与引擎隔离通过。五工程/偏好/IDE开关保留。当前数组引用手输，局部主题数组/spinnerMode/项目Adapter/RecyclerView不在此范围；其余13份原SDK adapter与空AppCompat占位源已盘点，见remaining-widget-adapters-source-inventory.json。完整移植仍InProgress。见evidence/collections-verification.json。


### 原SDK时钟：ART v17已交付

三份固定Chronometer/TextClock/DigitalClock适配源真正进入可选引擎，共62份上游源/41份adapter。SDK拥有自动文字与时区/格式、挂载观察者/计时回调；宿主不再用缺失android:text把时钟清空，显式text原样保留并提示由时钟输出。原Chronometer格式setter只存格式不刷新停止画面，编译副本重设相同公开base触发SDK重绘，不启动ticker或改变时间原点。Chronometer格式限文字、一个%s及%%，避免Formatter巨宽分配；时区限SDK IDs/有界GMT偏移，pattern沿用256单位限制，不改系统时间/时区。

2项新宿主、两profile6组严格SDK对照（0.210秒）、6类格式/时区拒绝通过；真实界面三类SDK控件挂载/DigitalClock生成文字、两次重建旧树detach、时区选择/草稿单次撤销重做/磁盘不写通过（16.817秒）。没有资源档案或项目Gradle同步/构建，也未重复贪吃蛇/旧语言回归。原生TextClock未挂载XML初态不刷新，参照改用公开refreshTime；停止Chronometer探针捕获setFormat刷新问题并以SDK原逻辑修复。Chronometer基准对齐，TextClock字面pattern用于确定性像素，DigitalClock像素只比较未挂载初态，真实UI另验挂载文字；不声称逐回调证明SDK ticker清理。早期日志保留，最终同一公开JAR两项完整设备流程通过。

JAR822,286字节/源码ZIP2,861,109字节/pin干净复现并公开匿名校验，152旧资产保持、release155资产；132份JVM资源依赖仍仅复用远程固定字节。主APK48,897,320字节/17DEX/15,697类，体积不增，五工程/偏好/IDE开关保留；当前轮v15至v17主包累计只增16字节。原AppCompatTextView实际是空类，不当作运行能力迁移。下一步NumberPicker/CalendarView与生成SDK子树只读交互审查已留native-leaf-controls-source-audit.json；整体移植继续InProgress。见evidence/clocks-verification.json。


### 原生生成叶控件：ART v18已交付

原NumberPicker/CalendarView两adapter与basicParseUtils中parseDate实际编入SDK引擎，共65份输入上游源/43份adapter。仅选取日期函数，保留SimpleDateFormat/TextUtils规则，不增加日期解析器。原NumberPicker没有额外min/max/value XML handler，不伪造能力。原日历firstDay/min/maxDate、五种颜色、showWeekNumber/shownWeekCount接通；Material不支持旧版字段明确提示。小ABI只传命名SDK样式，7日历/2数字滚轮；原样式展开器读取插件元数据，保留本地SDK父链，不把资源ID或控件实现放入主包。SDK内部布局通过bootstrap限定Inflater，避开宿主AppCompat工厂。只读SDK子类保留原绘制/测量，拦截触摸/滚轮/按键及原生click，生成子树不属于XML，系统资源入口复用相同控制。

4项新宿主与原样式检查通过。两profile（160LTR/320RTL）6组严格SDK像素及字段/日期字面值与毫秒、事件不变、选择/拖放回调、bootstrap私有编辑器、8类坏值/样式与系统只读入口通过（1.272秒）；真实窗口缩放坐标点击NumberPicker、palette添加/撤销、SDK样式/首日选择、重建和单次编辑历史通过（26.779秒），磁盘不写、五工程/偏好保留。引擎与UI是同一主APK/JAR的分别成功运行；Material Calendar必须挂载才能填充pager，原生参照据SDK约束挂到真实窗口。最初Espresso面积约束及窗口/屏幕坐标注入问题均只修测试，采用公开transformMatrixToGlobal并断言选中节点，不放宽像素容差。相关失败日志保留。1次资源档案AAPT2编译，零项目Gradle同步/构建，未重跑旧游戏/语言全量。

JAR825,963字节/源码ZIP2,870,208字节/pin新目录字节复现并公开匿名核验，155旧资产保持、release158资产；132份JVM资源类继续复用远程固定字节，无本地独立JVM组件构建。主APK48,897,320字节/17DEX/15,697类，体积不增。更多API/OEM/日期locale、其余图形/媒体/手势原adapter及完整inflater/元数据继续InProgress。见evidence/native-leaves-verification.json。


### 图形/媒体叶控件：ART v19已交付

原SurfaceView/TextureView/VideoView/QuickContactBadge四adapter及原DesignerTextureView真实编入按需插件，共70份上游源/47份adapter。Texture原postCreateAttrHandlers保留；原工厂hook由固定注册表调用原DesignerTextureView，子类派发映射回TextureView。原ic_android.xml单独SHA锁定，经既有VectorMaster渲染，不把资源计成源代码。两入口移除SDK联系人启动监听，不查询/打开真实联系人。Surface/Texture/Video只预览SDK表面；固定上游没有媒体URI或项目producer handler，界面明确提示，不声称播放或项目帧。Texture背景/前景XML保留、编辑入口提示不支持；两入口由原类忽略不支持的SDK setter。新增默认尺寸、叶节点/选择/拖放、属性与一次编辑历史，首次插件图片按源标签发现资源需求，同时修复ImageButton同类情况。

4项新宿主检查通过。实际硬件窗口两入口的4次Surface创建/销毁、2次SurfaceTexture创建/释放及QuickContact无监听、原图标类和Texture通用属性通过；真实缩放画布Texture物理点击/重建、添加撤销、alpha修改重建和单步编辑器历史通过。最终同轮2个设备方法成功，初次资源需求遗漏日志保留；无旧语言/游戏全量回归，零项目同步/构建。JAR827,942字节/源码ZIP2,878,778字节干净字节复现并公开匿名核验，158旧资产保持、release161资产。主APK48,897,320字节/17DEX/15,697类，体积不增；现有工程/偏好保留。其余4个原adapter和完整inflater/元数据继续InProgress。见evidence/graphics-widgets-verification.json。


### 模拟时钟/手势容器：ART v20已交付

原AnalogClockAdapter和GestureOverlayViewAdapter编入按需SDK插件，共72份上游源/49份adapter。AnalogClock原API31边界保留，四组tint/BlendMode和timeZone由原handler调用SDK；旧系统仅通用View handler，具体字段提示。手势原公开setter覆盖颜色、阈值、scalar strokeWidth、orientation、flags和fadeOffset；原fadeDuration写私有mFadeDuration无公开setter，编译副本明确排除，XML保留并提示；系统档案构造仍可由SDK自行解析该原生属性。手势是实际FrameLayout容器、子节点保留XML身份。小型只读SDK子类在事件期间经公开isEnabled门控走SDK FrameLayout/子控件分发，避免SDK先于宿主OnTouchListener录入手势；finally恢复门控，无私有反射或自写识别/绘图/坐标分发算法。

3项新宿主检查、两密度LTR/RTL共4组严格SDK像素及原字段/6种BlendMode、手势父子选择/拖放且零录入/监听事件、系统预览无手势录入、坏值拒绝和fadeDuration提示通过。时钟oracle手针透明以消除时间竞态，不声称移动手针时间像素已对照；真实设计器父容器物理点击、添加撤销、fadeOffset属性重建/单步编辑历史通过。2个设备专项成功，零项目同步/构建。JAR831,660字节/源码ZIP2,883,414字节新目录字节复现并公开匿名核验，161旧资产不变、release164资产。主APK48,897,320字节/17DEX/15,697类，体积不增；既有项目/偏好保留。更多旧API/OEM兼容、AbsoluteLayout/WebView及完整inflater/元数据仍待，见evidence/gesture-clock-verification.json。


### 绝对布局：ART v21已交付

原AbsoluteLayoutAdapter实际编入按需SDK插件，共73份上游源/50份adapter。固定注册表和系统档案白名单接真实SDK AbsoluteLayout；宿主只把layout_x/layout_y按当前密度写入公开SDK LayoutParams，位置、父padding、测量和绘图交给原生控件。模型支持容器/子节点，坐标属性提示限该父类型；margin/weight/layout_gravity保留XML并提示不支持。空palette容器默认160dp高度。原TOP_LEFT只代表拖放追加索引，本轮不声称拖放自动写x/y。

2项新宿主、160LTR/320RTL两整布局严格SDK像素/4子控件bounds及原生LayoutParams、选择/拖放/坐标撤销、系统资源入口通过；真实画布子控件物理点击/添加撤销、layout_x修改重建与单步编辑器历史通过。2设备专项成功，零项目同步/构建。JAR831,788字节/源码ZIP2,884,861字节干净字节复现并公开匿名核验，164旧资产不变、release167资产。主APK48,897,320字节/17DEX/15,697类，体积不增，现有工程与偏好保留。WebView及完整原inflater/资源接口/设计器元数据继续InProgress。见evidence/absolute-layout-verification.json。


### WebView下一项：SDK可行性审查通过，生产仍v21

固定上游WebViewAdapter仅继承已接通AbsoluteLayout，无网页URL/JavaScript/资源加载handler。先验证真实SDK创建而非伪造网页预览。普通宿主Context可创建空白WebView；现有资源档案Context在首次provider初始化时触发AssetManager已关闭异常。单换API31公开配置资源API仍失败，未把Resources构造器误判为已确认根因。改用已知私有生成包的ApplicationInfo、不调用getPackageArchiveInfo后，公开配置API和旧Resources构造路径均通过实际SDK空白WebView创建/销毁，资源包ID匹配，无页面请求、缓存/cookie/历史清理。一次探测进程附加失败未进入测试，保留日志，ADB恢复后重试成功，无重启/清空设备。

尚未改v22生产代码、未接原WebView适配器或释放ABI；不能把探测算功能交付。接下来基于已知生成包元数据/资源ID和无代码检查替代档案解析，接只读空白SDK控件及刷新/关闭/系统预览/部分失败中的显式destroy。API35/WebView158验证，不冒称旧API兼容已验。见evidence/webview-lifecycle-source-audit.json及web-context-*探测日志。


### WebView及预览资源回收：ART v22已交付

原WebViewAdapter真实编入按需SDK插件，共74份上游源/51份adapter。固定上游仅继承AbsoluteLayout，无网页URL/HTML/JavaScript加载handler；本轮接真实SDK空白WebView和原生覆盖子控件，不伪称项目网页预览。实例关闭脚本、文件/content与页面/图片网络加载、存储/地理位置/多窗等；不清共享缓存、cookie、历史或用户资料。SDK事件用于XML容器/子控件选择拖放。小ABI新增默认release(tree)，宿主先分离预览根，插件递归快照子树、移除WebView父关系并调用SDK destroy；刷新、重建、应用/取消、系统预览关闭与部分失败均回收，重复回收可用。计数仅是成功SDK销毁前的本插件视口数，不声称provider全局线程/进程退出。

资源档案绕过已观察到provider注册失败的getPackageArchiveInfo路径，使用已知私有生成包元数据；API31+公开配置Resources、旧版fallback，保留BootClassLoader和字体限制。SDK二进制XML读取器通过根布局TypedValue.assetCookie选定本APK，核验包/无代码/SDK/组件；ZIP拒绝任意DEX并要求Manifest/resource table，根资源ID匹配包名。避免WebView共享库同名Manifest干扰，不新造通用APK解析器。

4项宿主、2条设备专项通过：先开关两密度图片/数组/主题档案，再从资源Context首次创建真实硬件窗口WebView；原生覆盖子节点/通用属性/父子选择拖放、SDK destroy幂等、两入口部分失败回收、4类坏Manifest/DEX拒绝，结束计数0（引擎32.833s）。真实画布物理选择、旋转、添加撤销、系统关闭保留编辑视口、alpha重建、应用/不改动取消及单步编辑历史通过（UI17.400s），磁盘不写、五工程/偏好保留。2次快照资源编译与3次坏Manifest重链接，零项目Gradle同步/构建。初次测试目录与系统未返回记录保留；最终两方法同轮通过，不重跑旧游戏/语言。

JAR835,198字节/源码ZIP2,888,776字节新目录字节复现并公开匿名核验，167旧资产不变、release170资产。主APK48,897,320字节/17DEX/15,697类，体积不增。51份原adapter均进入编译清单不等于全部原属性/applyBasic/元数据或完整inflater已迁移。更多旧API/OEM/provider，以及原主循环/视图包装/资源项目接口/元数据仍InProgress。见evidence/webview-verification.json。


### 下一阶段原主循环依赖审查

已读取固定版本LayoutInflaterImpl/ILayoutInflater、IView/IViewGroup、属性/namespace/工厂与WidgetTable等核心源。原主循环消费AAPT XmlProcessor的真实protobuf节点，具备merge/include/ID/namespace和事件；当前瘦IViewAdapter/宿主循环仍不能算该模块完整。既有远程固定XML/tooling输入已经包含原XmlProcessor、WidgetParser/DefaultWidget、protobuf及重定位JAXP/StAX；不要再造parser或为取得这些字节重复构建JVM组件。静态常量池闭包得到905类/3,998,975原始字节及19个JAXP资源包66,378字节，尚未做DEX大小/ART兼容实测；反射和资源闭包仍需确认。原ViewFactory私有默认LP反射应接现有公开SDK参数构造，AndroidModule/Lookup要明确连接选定项目资源，原ViewImpl事件/属性应用和元数据仍待恢复。原库视图路径存在TODO，需按上游事实界定缺口。见evidence/full-inflater-core-source-audit.json和inflater-xmlprocessor-binary-audit.json，暂未把审查计作新功能交付。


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


### 原选中样式表与literal类型：ART v32已交付

原TableExtractor实际Style/Entry选中表导出父样式、点名推断、显式空父和已解析namespace key；宿主优先消费原bag，老插件才走既有DOM fallback。Item字面量/引用类型通过render clone的immutable userData、明确TypedValues/LiteralInput能力传到主题/父继承/default、layout参数、include二次克隆和原生setter；不把token写入XML。已有原XmlStringBuilder处理RawString转义，未在宿主另写解析器。

7项主题宿主、2新ART+1直接受影响原parser专项28.606s通过：locale/night、父/空父、namespace alias、literal/引用、null、嵌套文本、只读结果、theme/XML优先级、clock/include、资源刷新/重建/撤销保存、模型释放及用户工程偏好保留。SDK JAR 1,497,560字节/源码ZIP 3,231,241字节独立目录逐字节复现；3新资产公开匿名核验，197旧资产不变。宿主48,898,412字节/17DEX，较v31体积不增。上游RawString储存前已去外引号，精确引号空白元数据需远程扩展；完整namespace/框架表/链接ID与其余module语义仍待。见evidence/style-bag-verification.json。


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


### 真实框架表与链接身份：XML v6 / ART v35已交付

真实SDK resources.pb有209,343个配置，且同名android包段中存在同名不同entry ID。原ProtoDeserialize编译副本向既有findOrCreateGroup/findOrCreateEntry显式传入type/entry ID，索引仅接受实际存在的package/type/entry ID；显式entry 0仍有效，匹配配置下的同身份重复仍拒绝。固定原源未改，新增小型LinkedResourceTables仅借用原protobuf/config.match及表解码器，保留全部匹配变体供原isBetterThan选择，数字索引来自原表。10项6022专项与独立源码ZIP离线JAR/ZIP字节复现通过。

整表直接解码在192MiB堆溢出；原配置筛选后en-US样本为13,014个链接entry/17,428个配置。设备原生AAPT2按选中SDK生成SHA校验的私有PB缓存，转换档案随即删除，不加载SDK内class；ART按配置读取原表，单项弱缓存不持有Context。真实设计器接通当前模块加android表，原lookup/AttributeResource/flag及qualified scalar/alias/array可用；ID优先于name，源文件中尚未链接的本地值不虚构数字ID，ID元数据不冒充native View ID。

3条新ART用例147.709s通过：四个SDK公有ID、原flags无宿主callback回退、嵌套数组/alias/literal、坏表/取消，以及真实界面重建/资源观察器刷新。正常192MiB最大堆，完成查询时使用39,779,152字节；该模拟器冷启动准备/查询57.338s，首次UI专项89.309s，未把远端小堆测量当作设备性能。只测本轮受影响面，无游戏/语言/全控件回归。宿主仍48,898,412字节/17DEX/15,738类；外置插件1,513,987字节，SDK源码ZIP3,239,630字节逐字节复现。框架表/解码器未嵌入APK。五个既有工程与偏好保留。

六新资产已公开匿名核验，209旧资产未改，release215项，JVM源码ZIP始终远端，临时回环转发已关闭。完整framework theme/父style-bag的按需消费、应用/依赖链接表与qualified native IDs及整体其他待办继续推进；不计完整资源模块完成。见evidence/linked-framework-verification.json。


### 可编辑预览原生主题范围：ART v36已交付

在现有私有AAPT档案上增加显式ThemedImages能力：实际Android Resources.Theme.setTo/applyStyle/resolveAttribute处理framework父主题与局部overlay；原生ColorStateList/Drawable读取同一档案，不另写样式/颜色/绘图解析器。原LayoutInflaterImpl、原model/adapter/ID与源XML路径继续运行。宿主仅保存不可变overlay链与薄绑定：已选Manifest主题自动准备档案，各节点使用私有ApplicationInfo/BootClassLoader的原生Context，框架继承属性缺失时从该主题读取；本地/框架复杂Drawable可在不同局部主题读取，文字颜色保留状态。root/局部/后续兄弟范围隔离，默认Button保留实际SDK padding/文字样式。source-only引用和已有typed literal语义保持，源码不改写。

7项主题/父样式/literal宿主检查2.821s通过；4条设备路径闭合：3新用例与1条直接受影响的原namespace用例。原生LayoutInflater对照验证stateful文字颜色、局部ring/直接framework图片像素、framework父主题下默认Button以及私有Context/关闭后已有Drawable生命周期；真实设计器从Manifest主题自动准备档案，重建与values观察器刷新仍保持局部/兄弟隔离。首次4路径87.034s唯一失败是旧标量路径误报@color，图形/属性断言均已通过；修正后仅重跑该条31.142s，通过。最终补跑前两次进程尚未进用例即启动ANR，设备可用内存约4.1GiB；系统dexopt后通过，未重编组件、重装或清数据来绕过断言。详细各路径/各APK记录见evidence/native-theme-cases.json。

外置JAR1,516,908字节、源码ZIP3,241,158字节独立目录JAR/ZIP字节复现，三新资产公开匿名核验，215旧资产未改，release218项。宿主仍48,898,412字节/17DEX/15,740类，新增API/绑定2类，渲染实现未嵌入APK；沿用已发布远端XML v6和固定tooling，未在本地做独立JVM构建。五个既有工程/编辑器与最近工程偏好保持。实际framework widget显式style/textAppearance的完整应用、应用/依赖链接表/qualified native View ID、其余module/Manifest与整体待办继续，不计完整设计器完成。见evidence/native-theme-verification.json。


### 原生控件style、textAppearance与字体：ART v37已交付

在现有私有AAPT2档案中为源布局及当前设计器草稿生成有界属性探针；Resources.getXml返回真实XmlBlock.Parser，将其传入白名单平台控件两参构造器及既有安全SDK叶控件。直接复用Android的XML/style/defStyleAttr/Theme/TextAppearance优先级、字体与状态颜色，不使用四参defStyleRes近似，也不自写样式解释器。原LayoutInflaterImpl、资源快照、模型/ID/插入/释放保持；显式NativeDefaults能力在原递归Inflater的首次绑定处跳过palette applyBasic，palette插入仍保留原默认模板。主题overlay只由既有词法范围应用一次；raw style=?attr仍由实际局部原生主题选择。草稿XML改变会重新准备私有资源档案，重建后保留。

7项原有文字样式fallback宿主用例通过；4条直接设备路径共14.159s通过：3条新文字/控件/界面用例与1条受影响namespace/include旧用例。真实平台XML对照覆盖framework和项目继承style、局部/后续兄弟范围、主题与显式属性优先级、shadow/features/spacing/caps/stateful颜色、直接TTF及XML字体族度量无系统字体回退、容器方向/padding/默认Button；真实界面重建、values观察器重载及新增未保存style/尺寸/padding探针重编译均通过，零新Gradle工程任务，作者XML和五工程/偏好保持。最初setTextAppearance后置调用反转主题hint优先级；改平台构造器后又定位原Inflater首次bind提前写palette文字。两处均在实际入口修复，失败日志保留；仅补跑受影响路径。

外置JAR1,519,009字节、源码ZIP3,243,041字节独立目录逐字节复现；三新资产公开匿名核验，218旧资产未改、release221项。宿主仍48,898,412字节/17DEX/15,746类，完整实现未入APK，未本地构建独立JVM组件。完整父容器LayoutParams、应用/依赖链接表及qualified native View ID和其余整体待办继续，不宣称完整设计器完成。见evidence/native-text-verification.json。


### 原生父容器LayoutParams：ART v38已交付

在v37实际二进制AttributeSet和白名单原生控件上，父容器LayoutParams直接复用实际ViewGroup.generateLayoutParams。布局尺寸/style/?attr在父Context解析，不被子View的theme overlay污染；LinearLayout权重/重力、FrameLayout定位、GridLayout行列/跨行跨列/权重及RTL margin均由SDK处理，不再在宿主拼出近似GridLayout.LayoutParams。include按平台流程先试include属性，失败再试被包含根；原始模型插入/释放与RelativeLayout预览ID回调保留。merge虚拟FrameLayout根补齐空属性及其真实二进制探针。GridLayout子节点六个参数进入现有属性建议，草稿跨度变化由既有快照刷新重新编译。

只跑2条新设备路径102.102s，无游戏/语言/全palette重跑。引擎在160/240dpi、LTR/RTL四个真实XML树对照中逐节点比较位置/尺寸/LP类型/margin/weight/gravity与Grid原生Spec，覆盖父主题120dp不受子overlay72dp影响、include完整覆盖/缺尺寸回退、相对锚点原ID重映射和merge虚拟根；外部parent资源域拒绝。真实设计器重建、values观察器120→140dp及未保存columnSpan 2→1重编译/重建均通过，源XML/五工程/偏好不改，零新Gradle工程任务。原生grid/rating数量与文字尺寸限制在新入口复用，属性ID先排序再进平台TypedArray；引用style中的129列及129行参数正确拒绝，未增加另一套资源/布局解析器。

外置JAR1,519,928字节、源码ZIP3,243,862字节独立目录逐字节复现，三新资产公开匿名核验、221旧资产不改、release224项。宿主仍48,898,412字节/17DEX/15,747类，完整原生实现未入APK，独立JVM组件未在本地构建。完整应用/依赖链接资源ID、Manifest占位符/草稿与其余module/编辑器/语言/兼容任务继续；此增量不计整个移植完成。见evidence/native-params-verification.json。


### 未保存源Manifest主题已接通

沿用既有不可变editor receipt和IdeResourceInputs，把已准入物理源Manifest的未保存内容交给原有有界主题提取器；干净标签仍读磁盘，不写临时项目Manifest、不隐式保存、不新造XML解析器。该提取器也提供后续原AGP合并结果入口。真实界面补跑发现切换Activity主题只关闭私有档案却不重建，已把theme/config scope失效与草稿失效统一调度既有资源worker。

9项直接相关宿主用例2.430s通过，含草稿不可变性、干净标签随磁盘刷新及UTF8/大小/路径约束。1条界面专项最终84.060s通过：未保存application/Activity主题实际控制v38原生可编辑预览、主题切换/重建保留草稿、不隐式保存、undo/redo及显式保存正确；零新Gradle工程任务，五工程/偏好保持。原v38外置引擎复用，无新增组件资产；宿主APK仍48,898,412字节。此次只计直接source-set Manifest，AGP完整源/依赖/placeholder正在6022复用原ManifestHelper/ManifestMerger推进，未计该模块整体完成。见evidence/manifest-draft-verification.json。


### 原AGP Manifest源/依赖草稿与占位符：JVM v6已交付（2026-12-01）

实际AGP8.6.1 Manifest任务导出main/overlay、原provider顺序、实际依赖变体、navigation、placeholder及注入选项；组件直接编译调用未经修改的完整ManifestHelper.kt和ManifestMerger2。宿主只准入不可变文本图，不重新实现Manifest合并。项目依赖草稿仅在实际consumed variant一致时递归，二进制依赖及生成导航仍读已验证磁盘输入；缺失生成输入明确要求准备资源。

7项远端组件、4项源投影/9项相关宿主检查、独立源码ZIP离线JAR/ZIP逐字节复现通过。设备真实同步1次并执行参考资源任务1次，完整XML语义树与实际processFreeDebugMainManifest输出相同；最终64.404秒专项复用该工程，未再同步/构建，验证变体/依赖未保存Manifest、应用placeholder、namespace与applicationId分离、实际原生主题选择、重建及干净源Manifest观察器。修复准备中主题被旧结果覆盖、首次启用插件状态在取消/重建时丢失两处问题。五个用户工程及偏好保持，无隐式保存。

外置JAR8,567,809字节、源码ZIP8,043,789字节和pin249字节已公开匿名校验，224旧资产保持、release227项，JVM源码ZIP始终留远端。宿主48,898,412字节/17DEX/15,750类，体积不增，ART仍v38。缺少二进制/导航输出、其他AGP版本、自动布局归属及完整链接资源/ID仍待；整体移植继续InProgress。见evidence/manifest-source-verification.json。


### 私有档案真实链接ID：ART v39已交付（2026-12-01）

同一私有AAPT档案的Android Resources负责local/模块限定名/framework ID查找，真实二进制AttributeSet/TypedArray负责显式style/theme中的id。新增明确ResourceIdentifiers/LinkedIds能力，把已验证整数绑定原IDTable；原parseId/ViewAdapter/RelativeLayout/RadioGroup仍实际赋值。生成ID旧入口继续拒绝资源ID。宿主只把资源身份映射成原表的scope键，保留原始XML/模型；原生RelativeLayout锚点先清除，再由既有duplicate/self/cycle准入重放，避免真实ID绕过旧检查。

12项相对布局宿主检查通过。2条新设备路径及1条直接相关旧生成ID路径通过：两密度/LTR-RTL逐节点SDK树ID/几何对照、framework与本地同名ID不混用、模块限定锚点/include覆盖/style提供ID、单选组/两棵同时存活模型释放、坏引用/关闭档案拒绝。原生循环/重复/self规则也用真实档案验证。引擎最终补验6.135秒；单选组真实属性/选择器、未保存切换、重建、设计器undo/redo、应用后编辑器一次undo已通过，不再重复该UI。修复include显式ID应高于被包含根、style ID被生成ID覆盖及fallback RadioButton混入palette默认checked。框架button1开始真实进入预览后，测试对话框定位器按按钮文字收紧，未关闭真实ID语义。

JAR1,520,300字节/源码ZIP3,244,630字节离线字节复现，三资产公开匿名核验、227旧资产不改、release230项。主APK48,898,412字节/17DEX/15,757类，体积不增；五工程/偏好保持，无项目Gradle任务。这里只认实际私有档案/框架资源，独立应用/依赖linked tables和任意依赖包归属、widget专属默认style的id及更多API仍待；整体移植继续InProgress。见evidence/native-ids-verification.json。


### 原生增量语法树：Tree-sitter v5已交付（2026-12-01）

直接编译固定AndroidIDE的完整TsTextDocument.kt（零改动）及原TsAnalyzeWorker的TextInit/TextMod消息类型。原doInit/doMod/reparse实际维护UTF16String、TSParser和TSTree；连续immutable编辑器快照只提取一个变化区间，分成原delete/insert消息并编辑旧树，下一次解析传入该旧树。字节偏移为UTF16，native点按LF行计数，差异边界扩展surrogate/CRLF；原查询、locals、配色/HEX、跨度及代码块流水线保留，返回的Sora结果不带原生句柄。

每编辑器独立Session由原worker串行持有，最多16文档/每文档128Ki UTF16、8192行，原500ms解析及查询/跨度预算保留。同文重配色不重建树，旧一次性analyze调用仍临时开关会话。禁用、超限fallback、失败/取消、切换标签、Activity重建和退出排队关闭句柄后才shutdown worker，补全Language与原换行/缩进接口保持。

只新增两条设备路径，首次62.571秒通过：五语言×LF/CRLF/CR共165组增量/冷解析全跨度、HEX解析色及代码块对照，覆盖emoji、替换/插入/删除/空串/不完整语法与同文配色；16会话容量、取消/关闭/恢复通过。真实编辑器确认同一会话只有一次full parse、后续incremental parse，标签/重建/关闭设置/退出确实关闭旧句柄，草稿/选区/一次undo/磁盘/原任务保持，零Gradle工程任务。

JAR2,720,104字节/源码ZIP4,670,293字节新目录离线字节复现，40份上游编译面；六库四ABI仍用原固定AAR字节，未本地重编native或独立JVM组件。三资产已公开匿名核验，230旧资产保持，release233项。发布过程中首次JAR上传后报告序列化错误，重试复用原资产；按实际重试快照核验最终计数，不覆盖。宿主48,898,412字节/17DEX/15,760类，体积不增，五工程/偏好保持。这里只完成增量树，查询结果仍重建完整detached快照；完整coroutine worker、更多语言/大文件缩进及Java/XML语义缓存继续待移植。见evidence/incremental-verification.json。


### Java原格式化风格：JVM v18已交付（2026-12-01）

固定原JavaServerSettings.getFormatterOptions/getStyle完整方法体实际编译，保留formatJavadoc=true和AOSP/Google分支，只替换Android偏好传输。宿主新增“使用Google Java代码风格”开关，默认关闭=AOSP，与原JavaPreferences一致；Java格式化及导入排序显式传递该值，和编辑器Tab宽度独立。旧RPC未提供字段仍用之前Google默认值，坏类型/枚举拒绝；宿主校验新能力，设置变化取消手动请求并拒绝过期风格结果。

所有JVM实现/构建/测试/对应源码均在6022。6项远端用例、实际fat JAR192MiB堆的新旧能力/AOSP/Google/shutdown、完整源码ZIP离线JAR逐字节复现通过。1项新增宿主偏好测试通过；真实UI首次23.535秒通过：AOSP四空格/Google两空格、实际native导入排序差异、设置取消/重建不提交、草稿选区/重建/单次undo及磁盘/任务保持。没有重跑游戏/语言全套，旧通用格式化用例接受两种合法风格，具体选择由新增专项严格断言。

JAR9,784,438字节、源码ZIP3,349,892字节和pin308字节三资产公开匿名核验，233旧资产不改、release236项。源码ZIP不落宿主，只取SHA验证JAR。主APK48,900,696字节/17DEX/15,761类，增量2284字节用于设置与RPC接线，格式化器未进入APK；五工程/偏好保持。完整XML格式化设置、其他语言/编辑器与语义缓存继续待移植。见evidence/java-format-style-verification.json。


### 固定上游范围更正（2026-12-01）

核对原LayoutInflaterImpl第183行仍TODO库控件支持，未知类型实际创建ErrorView/ErrorLayout，故AppCompat/Material/自定义View类渲染不作为未完成的原功能移植；依赖资源表/父样式继续是真实待办。固定README明确不提供官方NDK，Kotlin语言服务未完成；通用NDK/CMake属于可选扩展，用户Vulkan Snake已通过，不再把安装官方NDK列作验收阻塞。XML/JSON缩进SCM仍发旧indent/outdent，与原provider的新捕获不匹配，保留基础回退；改好这些查询属于修上游缺陷。这里只校正范围，不冒充新增功能交付，也不据此标记整个移植完成。证据evidence/remaining-scope-correction.json。


### XML共享缩进：JVM v7已交付（2026-12-01）

原XMLFormatterDocument与XMLBuilder继续完成排版，薄适配把共同编辑器的tabWidth/softTabs按请求交给原BaseXmlFormattingOptions虚方法及EditorPreferences；2/4/6/8空格和Tab一致生效，属性继续缩进复用原tabSize/2。ThreadLocal嵌套scope在finally恢复，错误/并发请求不串配置；旧RPC无字段保持4/spaces。未增加格式化算法、控件或第二份tooling依赖，现有显著文本、strings/item、CDATA/xml:space/注释和外实体/大小约束不变。

8项新远端测试通过，覆盖所有宽度/Tab、旧默认与回执、类型/整数准入、混合内容、嵌套/错误恢复、线程隔离与CRLF/属性幂等；实际双JAR192MiB JVM的新能力/旧补全缓存/shutdown通过。源码ZIP独立目录离线重跑八测、JAR和源码ZIP均字节复现；归档Gradle默认改为1GiB/双worker/不保留daemon，全部组件工作仍只在6022。

真实编辑器专项最终22.306秒通过：现有设置的2/8空格/Tab实际改变native XML格式化，取消不改选区/配置，草稿/重建/一次undo及混合字符串保留，源磁盘/原任务/五工程/偏好保持，零项目Gradle任务。首次已过2/8空格，在重建后Undo菜单文本90%可见性约束处失败；保留首次真实菜单路径，后两次通过实际编辑器undo事务验证历史，不改产品逻辑或组件重测。

JAR10,111,014字节、源码ZIP328,299字节与pin公开匿名核验，236旧资产保持、release239项，固定tooling SHA不变。源码ZIP始终远端；宿主48,901,796字节/17DEX/15,761类，仅增1100字节RPC/提示。旧XML v6本地JAR仍是v39 SDK源码锁输入，按需保留，不作重复候选误删。其他原XML格式化偏好、完整资源接口与其余实际待办继续；不计整体完成。见evidence/xml-indent-verification.json。


### Java批量修复导入：JVM v19已交付（2026-12-01）

复用已经编译的relocated javac与精确JavaImports引擎，按固定AutoFixImportsAction收集当前文件全部NOT_IMPORTED名称、同名去重、歧义逐项选择，最终一个导入预览事务；原Kotlin动作只作固定交互参考，没有冒称新编译。每请求共享类型库存，不新增类型解析器/持久索引；apply重新计算全部真实候选，缺失/未知/重复/错误类型选择拒绝。组合原ImportEdit header位置/前后缀及CRLF，再编译全部草稿拒绝新增ERROR，取消/重建不提交。

7项远端定向用例、192MiB实际fat JAR协议和完整源码ZIP独立目录离线字节复现通过；没有重跑旧游戏/全语言回归。真实编辑器专项首次22.319秒通过：java.util.Date/java.sql.Date选择、List与另一未保存草稿中的单字符Q、重复名去重、chooser/preview取消与preview重建、正文/CRLF/emoji/选区保留、应用后重建单次undo，磁盘和原模型/任务不变，零项目Gradle任务。

JAR9,787,083字节、源码ZIP3,355,800字节与pin308字节三资产公开匿名校验，239旧资产保持，release242项；源码ZIP始终远端。APK48,903,260字节/17DEX/15,762类，只增1464B选择与RPC接线，五工程/偏好保持。未使用声明动作、缺失方法创建及其余真实范围继续，整体仍InProgress。见evidence/auto-imports-verification.json。


### 原未使用声明诊断与四动作：JVM v20已交付（2026-12-01）

完整未改原DiagnosticVisitor.kt/DiagnosticsProvider.kt/DiagnosticCode.kt实际编译，按请求把不可变compiler/root/草稿及取消传给薄facade。接通unused local/param/field/method/class/other及empty-block；默认旧RPC不变，宿主显式启用，当前文件最多100条、有编译错误时保守停用；HINT/INFO显示低优先级标记。原unused-throws结果仍由既有保守类型checker提供，避免重复或退化。

四个原ConvertVariableToStatement/ConvertFieldToBlock/RemoveClass/RemoveMethod重写器实际运行，方法体未改，仅生成副本包迁移和移除Android NonNull；原removeTree/findMethod/isSameMethod方法体提取编译。精确重验实际诊断、目标与原编辑区间，全部草稿重新编译拒绝新错误；变量/字段转换保留初始化表达式副作用，纯表达式/多声明及不适用构造器拒绝，不改磁盘。

首次四动作UI通过后，Tab专项发现原javac getPosition对tab-expanded列号逆映射偏移；原重新编译防线已拒绝错误产物。薄范围传输改为对同一个原getColumnNumber精确单调逆查，不改重写算法。9项远端/1项宿主及最终36.979秒真实UI通过（leading/inline Tab、CRLF、emoji、四种诊断菜单、取消/重建/单次undo、可达私有方法保留及源盘/模型/任务不变），零工程Gradle任务。增量候选与干净重建摘要不同，未发布；改用干净构建后完整对应源码独立目录离线JAR字节一致，见reproduction证据。

最终JAR9,841,683字节与源码ZIP/pin三资产公开匿名核验，242旧资产保持、release245项；源码ZIP远端。APK48,906,236字节/17DEX/15,764类，只增2976B入口/提示，五工程/偏好保持。原Java菜单明确剩余CreateMissingMethod，继续移植；其他语言/资源范围仍InProgress。见evidence/unused-declarations-verification.json。


### 原创建缺失方法：JVM v21已交付（2026-12-01）

原CreateMissingMethod/FindMethodCallAt及完整未改editorUtil实际编译，复用原EditHelper类型/缩进/插入点方法。重写仅包迁移、移除Android NonNull及SLF4J日志，保留原参数猜名、返回默认值、TODO与目标源选择；薄任务/模型和请求偏好facade传输，不新增方法生成器。精确重验missing-call ERROR，全部当前源码草稿编译必须无新增错误且选中缺失调用确实消失，返回调用方收据和目标before快照。保留原静态推断；重复参数猜名、缺失import/不可用插入点等原不支持情形拒绝不修改。

当前文件复用既有最小编辑预览/映射/撤销。跨源码目标复用项目替换Plan的磁盘与草稿preflight，只新增单源编辑工厂；预览保留目标相对路径，再查调用方全部草稿receipt与目标磁盘/版本，应用只改Content草稿，不写盘；已有目标选区用原最小编辑映射、调用方标签保持。

7项远端/2项宿主、192MiB实际fat JAR当前与另一草稿生成/过期拒绝、完整对应源码干净离线JAR字节复现通过。真实UI首次39.458秒通过：两文件真实诊断入口、当前文件取消/重建/应用undo、另一未保存源码字段保留、调用方在预览后变化拒绝跨源编辑、CRLF/Tab/emoji/两边选区、目标重建单次undo、磁盘/模型/任务保持，零工程Gradle任务。没有重跑游戏或旧全套。

JAR9,859,339字节、源码ZIP3,392,209字节及pin三资产公开匿名核验，245旧资产保持、release248项；源码ZIP远端。APK48,907,744字节/17DEX/15,769类，只增1508B接线；检查原生成器/定位器/缩进工具均在可选JVM而未进入DEX。五工程/偏好保持。固定上游Java菜单实际注册22项目前均已接通，本轮补齐六项；这是动作入口闭合，不是Java语言服务/整体移植完成。完整语言缓存、XML偏好、资源接口/依赖表及其他真实范围继续，见evidence/missing-method-verification.json和java-registered-actions-coverage.json。


### 原XML全部15项格式化偏好：JVM v8已交付（2026-12-01）

完整原XmlPreferences.kt、XMLFormattingOptions.kt和FormatElementCategory实际编译，方法体未改；仅Android prefManager改为不可变请求scope，EditorPreferences补原Kotlin object ABI。原formatter/builder接通11个Boolean、行宽/保留空行/属性缩进3个整数及原空元素枚举，属性缩进留空继续按共同缩进宽度/2动态计算。旧无profile请求保持此前joinCommentLines/preserveAttributeLineBreaks=false，未默默切换用户默认。

宿主新增独立“XML格式化设置”页及小型偏好快照，保存/取消、数值合法性、应用后持久化、设置变化取消/拒绝旧结果。显式选择文本/CDATA/注释合并时，已有内容签名仅允许对应类别空白规范化；其他结构/节点/属性/数据检查及DTD/深度/大小限制保持。Android string/item、xml:space=preserve和原保留空白标签仍逐字保留，未另造格式化器或XML解析器。

8项远端定向用例通过，覆盖15原getter及真实属性/空元素/换行/合并输出、旧默认/自动缩进、坏类型/键/枚举/边界、错误/嵌套/线程scope恢复和内容保护；192MiB真实双JAR新旧能力/显式合并/Expand及错误后默认恢复通过。干净8测后完整源码ZIP独立目录离线JAR与源码ZIP均字节复现，未重复旧全套。1项宿主快照/校验测试与42.001秒真实UI首次通过：取消不改草稿/选区，非法值不保存不关闭，Boolean/三数值/空元素枚举持久化并实际改变native输出，Expand/Collapse/空格、混合字符串保真、重建和一次undo及磁盘/任务保持，零工程Gradle任务。

JAR10,124,454字节、源码ZIP337,517字节及pin三资产公开匿名核验，248旧资产保持、release251项；固定tooling SHA不变，源码ZIP远端。APK48,919,560字节/17DEX/15,771类，设置页/中英文本与RPC增11816B；额外检查三原类不在宿主DEX，五工程/偏好保持。原15偏好入口闭合，语义缓存/方法引用上下文/资源依赖表及其他实际范围继续，整体仍InProgress。见evidence/xml-format-options-verification.json。


### 原方法引用完成器：JVM v22已交付（2026-12-01）

完整原MemberReferenceCompletionProvider实际编译，仅移除日志行，原类型分发/方法限定/访问检查/实例静态过滤/重载分组/类型变量上界递归及构造器new选择逻辑不改。Native薄facade只承接既有prefix/Item/任务接口，原javac继续解析符号、Types.asMemberOf保留泛型详情，重载组不借用某个重载API信息；普通dot成员完成路径保持。修正String::length被静态规则漏掉、value::错误建议静态方法/字段，并接通Type::new。未冒称完整fuzzy基类或目标函数接口推断，保留原数组实例/交集上界及宽松new候选边界。

宿主第二个冒号触发现有自动请求，单冒号不触发；沿用既有UTF16 token/suffix收据和原子编辑。7项远端/1项宿主、192MiB实际fat JAR语义/旧能力/收据/shutdown和完整源码干净离线JAR字节复现通过。真实UI首次56.458秒通过：手动实例方法/构造器关键字、取消/重建/一次undo、真实键入第二冒号的自动窗口、无字段候选、完整替换中间token/suffix及正确caret/单次undo保留刚输入冒号，磁盘/模型/任务保持，零工程Gradle任务。

三资产已公开匿名核验，251旧资产保持、release254项。前两次直接GitHub TLS超时，已上传的JAR/源码ZIP断点复用；最终REST/pin经既有GitHub专用HTTPS隧道完成，TLS验证保留，令牌仅stdin内存，不覆盖资产。源码ZIP远端。APK48,919,560字节/17DEX/15,771类，净增0字节，原完成器不在DEX；五工程/偏好保持。另核对原模板registry有8种工程模板，而当前仅手写Java骨架，已明确列为下一真实待办，不能把没有Kotlin语义LSP误推为不需Kotlin/Compose模板。其余语言缓存/依赖资源接口继续，整体InProgress。见evidence/member-reference-verification.json、template-source-audit.json。


### 原八种工程模板：JVM v1已交付（2026-12-01）

原TemplateProviderImpl、参数/observer/ConstraintVerifier、builders与八套recipes/assets实际编译，共75原Kotlin、原权限enum/常量以及从固定AndroidUtils提取的六个原纯函数。原源码138文件SHA锁保持；只隔离两份Android View渲染器、AutoService发现与资源/环境传输，模板ID改用稳定资源key。明确固定AGP8.5.2/Gradle8.7/API34/Kotlin1.9.24/Compose编译器1.5.14和最低SDK21–34配置，原Java11/依赖BOM与recipes主体保留；不冒称原缩略图图库或Kotlin语义LSP。

宿主新建工程改走按需模板JAR与既有三JAR精确依赖，五参数小型向导支持Java/Kotlin、Groovy/KTS、最低SDK及Compose Kotlin-only，参数/模板跨重建保留。saveLocation固定任务私有目录，真实recipe直接生成文件；关闭stdin并等待正常进程退出后，宿主独立检查路径/链接/文件清单/大小/SHA/受信wrapper及distribution checksum，复制到workspace暂存并移动为新工程，不替换已有工程。旧手写factory仅保留既有测试fixture兼容，生产入口已切换。

5项6022定向测试覆盖30种原模板/语言/DSL组合、Compose拒绝Java、原包名约束及隐藏位置/非法输入，192MiB实际四JAR stdio/正常退出通过。完整对应源码独立目录离线JAR和源码ZIP字节一致；3项宿主发布检查和32.001秒设备向导首次通过（八模板、取消/非法名/重复工程、参数恢复、原Java和Compose文件、wrapper许可、任务清理、零Gradle任务）。从该设备生成输出仅添加本地local.properties，Java/Groovy与Compose/KTS均通过本地SDK构建；没有重跑既有Snake验收。额外安装新示例前ADB shell变为无响应，get-state/console仍在线，单设备传输重连与原AVD执行暂停恢复未解决；未重启或清数据，安装运行证据待补。

JAR541,528B、完整对应源码ZIP345,777B、pin302B已公开匿名核验，254旧资产不变、release257项；源码ZIP始终远端。宿主48,927,643B/17DEX/15,790类，只增8083B，原引擎/资源不入APK，五工程/偏好保持。原资源接口/依赖表、语言缓存及其余真实范围继续，整体InProgress。见evidence/templates-verification.json。


### 新模板AGP8.5.2资源输入兼容已实现（2026-12-01）

源码审计发现资源导出与宿主三处入口只允许AGP8.6.1，导致新模板8.5.2无法使用完整源集/依赖资源及Manifest关联。两个固定AGP版本的DependencyResourcesComputer源码字节完全一致，Manifest任务差异仅报告路径Provider和8.6.1新增可选警告抑制，所用导出API不变。以明确8.5.2/8.6.1白名单替换原单版本门禁，不放开未验证patch/minor，不改原排序或合并算法。

真实8.5.2 SDK探针复现旧门禁拒绝后，app/library双模块debug/release导出全部通过，原缺失library Manifest生成、生产变体/依赖顺序保留；不运行构建的help导出没有创建依赖输出。随后用原SDK任务生成debug/release参考，再把只读输入送至6022现有Manifest组件，两个完整语义树与SDK一致，无需新增组件。本地仅SDK任务，独立JVM仍在6022。19项直接相关宿主检查和宿主APK打包通过，APK48,927,643B/17DEX/15,790类，体积不增；当前APK SHA63980191…fc6cd9d，安装/新版本设备同步预览仍待ADB shell恢复，未声称设备闭合。原资源表/完整module接口仍待，见evidence/agp852-resource-verification.json。

模板补充：随后adbd恢复且确认未处于root，两个设备生成后SDK构建的示例均已安装启动；UIAutomator分别核验真实Hello World!/Hello Android!，本轮两包已卸载。未重启或清除AVD。见evidence/templates-platform-apk.json与templates-compose-apk.json；模板验收附加安装项已闭合。

AGP8.5.2设备补充：67.555秒真实专项已通过，1次native同步+1次原资源参考任务，app/library模型确认为8.5.2，完整Manifest语义与原任务一致；variant/库草稿占位符、原可编辑主题/活动选择、磁盘观察刷新/重建/不隐式保存均通过。五工程、偏好及原任务已恢复，最新宿主63980191…fc6cd9d已安装。该兼容增量设备路径闭合，见evidence/agp852-resource-ui.json和agp852-resource-install.json。


### 原模块独立项目/AAR资源表：XML v9 / ART v40 已交付（2026-12-01）

6022实际编译固定AndroidModule四个资源选表方法，保留原匹配/类型筛选/集合顺序，仅修正findAllResourceTableForPackage收集结果后始终返回emptyList的上游错误。原tooling extractPackageName解析AAR Manifest的真实包名；项目namespace取原模型，RES_AUTO/文件名/应用ID不作猜测。宿主按实际可达项目/依赖变体收集不可变values快照，原合并器分包处理，源码依赖允许当前草稿，AAR只读；资源根/Manifest进入既有观察器，输入变化重新拒绝。当前合并表仍承担原overlay顺序，独立source/external表保留qualified别名、数组条目和style parent/item来源。

SDK v40只复制远端锁定的原模块类，不在本地编译JVM源码；原AAPT表/配置选择和原parser继续运行。真实设备先发现旧widget entries只收local数组而拒绝合法qualified输入，修正为只有具备ModuleSnapshot时开放包限定名；失败工程留证后精确清理。最终9项远端/3项宿主、两端完整源码JAR/ZIP独立离线字节复现及两条43.79s设备通过，其中真实设计器40.49s：1次native同步+1次原processDebugResources，项目库草稿文字/跨包数组、同名AAR独立颜色、重建/取消/单次编辑器undo和源盘保持，预览零Gradle任务。ADB反复失联时重启同一AVD并用3GiB临时内存参数替代6GiB，持久配置/数据及其他VM不改；用户五工程/偏好保持。

六新资产已公开匿名大小/SHA核验，257旧资产保持、release263项。XML JAR10,131,873B/源码348,996B；ART JAR1,525,460B/源码3,247,453B。宿主48,927,643B/17DEX/15,798类，字节数不增，可选原模块/表实现未入DEX，安装SHA95615566…c80907e。未冒称完整AndroidModule/registry，应用与依赖真实链接ID、任意依赖XML drawable/原生二进制包所有权仍待；原表已导出依赖样式，但宿主旧local-only样式父链/主题准入仍待，作为下一项推进。见evidence/module-resource-graph-verification.json。


### 依赖样式父链/主题宿主接线已交付（2026-12-01）

复用已公开XML v9/ART v40导出的原Style/Entry，不新增引擎或解析器。宿主只允许实际ModuleSnapshot中已存在的qualified样式参与父链/默认控件样式/主题，未声明包不猜映射；旧无module能力保持local-only。原跨包父链的literal标记、布局参数、XML优先级、样式循环/深度保护继续保留。原生档案尚未提供依赖包时不伪造native别名，限定包主题仅在原可编辑表路径使用。

2项新宿主检查及实际原组件/可编辑原生树专项通过：app→project→AAR父链、推断父样式、同名隔离、literal文本、依赖主题的widget默认值与兄弟overlay隔离、布局宽高、XML覆盖、跨包循环拒绝及原模型释放。与独立SDK探针合跑共3.737s，零新工程同步/任务，五工程/偏好保持；首两次失败仅为新测试字号预期未采用既有TextView XML取整，已按源码核对修正，未改变生产尺寸语义。宿主48,927,643B不增，安装SHA1c9bc2ca…c22c3508，无新组件发布。见evidence/dependency-styles-verification.json。

下一原生依赖包探针已证明：SDK AAPT2可把公开资源链接到0x7d/0x7e/0x7f独立包，原公开PackageManager split资源加载能解析同名隔离和TextView跨包二进制属性，无资源APK安装。外包private资源由原AAPT2拒绝；此为可行性探针，生产快照编译/验证/加载及私有输入策略尚未接通，不能计作完整二进制依赖功能完成。见evidence/dependency-native-link-sdk-probe.json与native-package-probe.json。

### 原生独立资源包 ART v41（2026-12-01）

项目依赖与 AAR 的公开 values 资源通过 AAPT2 生成独立预览档案。原表引用决定编译顺序，AAPT2 检查可见性。Android 通过公开 SDK 加载临时资源包并保留真实包身份，按 asset cookie 核对各包 Manifest。可编辑与系统预览共用输入。宿主不内嵌插件。

原生引擎专项和真实 AGP 8.5.2 工程验收均通过，覆盖同名包隔离、跨包主题、草稿内容、重建、取消和编辑器撤销。修复了专项测试在可编辑画布已显示值、原生档案尚未恢复时提前断言的问题。设备总耗时 312.693 秒，其中首个界面操作前 280.184 秒，Gradle 模型连接 150.477 秒，参考资源任务 99 秒，界面阶段 32.439 秒。采样中宿主 ADB 在等待 Android shell 输出。先前简单 shell 的偶发超时仍未定位到底层原因。设备限时探针在 5.15 秒返回并确认进程退出。

JAR 1,527,656 B 和对应源码 ZIP 3,252,159 B 独立离线复现通过。JAR、源码 ZIP、pin 已发布，匿名下载验证通过，release 共 266 项。宿主 APK 48,927,643 B，原五工程已核对，两份失败测试工程已回收。真实应用 R ID、任意依赖绘图与布局文件以及完整资源注册生命周期仍在移植范围内。见 evidence/native-packages-verification.json。

### 依赖包布局及绘图 ART v42（2026-12-01）

已通过原生引擎专项和真实 AGP 8.5.2 设备工程。可编辑预览与系统预览均保留跨包布局、绘图及同名资源的归属。真实工程用例 253.137 秒，其中 tooling 读取模型约 128 秒，参考资源任务 67 秒。预览操作期间零 Gradle 工程任务。工程列表、编辑器和最近项目偏好保持。

JAR 1,528,515 B、源码 ZIP 3,254,961 B 和 pin 已新增发布，匿名下载逐字节核对通过，266 个既有资产未变。源码 JAR 和 ZIP 已独立离线复现。宿主 APK 48,927,643 B，插件实现未打入宿主。见 evidence/native-package-files-ui.json 和 evidence/native-package-files-publication.json。

应用真实链接资源 ID 仍待接入。AAPT2 已用实际 AGP `R.txt` 将 `string/layer_shared` 保持为 `0x7f010003`，另一个草稿资源获不同 ID。见 evidence/application-linked-ids-aapt-probe.json。

### 应用真实链接资源 ID ART v43（2026-12-01）

AGP 导出选中应用变体的原始 `stableIds.txt` 路径。宿主对产物做有界只读快照、监听后续构建并在编译前后核对内容。插件将构建应用包名映射到预览 namespace，保留原资源名和 ID，交给 AAPT2 `--stable-ids` 链接主资源档案。构建前仍使用 AAPT2 默认分配；依赖预览档案使用独立包 ID。

12 项定向宿主测试通过。真实 AGP 8.5.2 工程验证可编辑预览与系统预览的已有 View、布局、带点的样式 ID，以及独立草稿 ID。首轮仅在最后一步 Espresso 点击被裁切的撤销菜单时失败。复用原工程模型和构建产物，37.761 秒通过界面重建和编辑器撤销，零额外同步或工程构建。AGP 8.6.1 本地探针验证构建前可导出选中变体路径，库模块无应用 ID 产物。

JAR 1,529,131 B、源码 ZIP 3,255,984 B 和 pin 已新增发布并匿名验证，269 个既有资产保留。源码 JAR 和 ZIP 离线复现一致。宿主 APK 48,927,643 B，已核对模拟器安装摘要，原工程和编辑器偏好保留。见 evidence/linked-resource-ids-verification.json。

### Java 编译快照缓存 v23（2026-12-01）

复用固定上游 `JavaCompilerService.needsCompilation` 的源码集合检查。Termux 传入真实模块及全部受理草稿，用实际文本替换时间戳比较，并检查有序类路径的文件状态。诊断、补全、签名、定义、引用、扩大选区的只读请求可在同一 IDE 界面复用一个按需 JVM。源码、模型或类路径变化时重新分析。界面暂停、销毁及 20 秒空闲会回收 worker。固定上游关闭了方法体局部重解析。

6022 两项新缓存测试及七项原方法引用测试通过，源码在独立目录离线重建 JAR 字节一致。模拟器用已有 Vulkan Snake 模型完成 10.698 秒定向验收，诊断到补全命中同一编译，修改另一草稿触发失效，恢复稳定后的诊断再命中，暂停回收，零工程 Gradle 任务。原工程、偏好和安装摘要已核对。

JAR、源码 ZIP 和 pin 共三个新资产公开并匿名核验，272 个旧资产保留，宿主 APK 仍为 48,927,643 B。源码 ZIP 留在 6022。Java 细粒度重解析、XML 项目缓存和资源注册生命周期仍待。见 evidence/java-compilation-cache-verification.json。

### XML 项目文件级缓存 v10（2026-12-01）

XML 补全缓存原 AAPT `TableExtractor` 的项目 `values` 条目和原 DOM 提取的布局 ID。原扫描顺序、配置归并、草稿覆盖和 SDK 资源缓存独立保留。有效文本、文件名或同步模块变化时更新，删除文件或关闭其草稿后清掉不再扫描的缓存条目。Java 和 XML 共用一个空闲 JVM 槽，暂停、销毁或空闲超时后回收。

6022 上 11 项测试通过，覆盖同时间戳改写、增删和重命名、草稿覆盖及已有资源图。远端独立离线复现 JAR 和源码 ZIP 逐字节相同。现有 Vulkan Snake 工程的模拟器 XML 与 Java 定向测试共 43.393 秒，XML 热请求命中 3 个文件、解析 0 个，修改一个草稿后命中 2 个、解析 1 个。关闭草稿后旧候选消失，暂停时回收进程，全程零工程 Gradle 任务。

JAR、源码 ZIP 和 pin 已发布并匿名核对摘要，原 275 个资产保留。宿主 APK 仍为 48,927,643 B，核对设备安装摘要及原项目、偏好。设计器资源注册生命周期、XML 命名空间导入及其他 schema 继续推进。见 evidence/xml-project-cache-verification.json。

### XML 属性命名空间声明 v11（2026-12-01）

编译固定 AndroidIDE 的 `findAllNamespaces`，同一前缀取最近绑定。补全已知 Android 或 `res-auto` 属性时复用已有别名，或在根元素加入缺失声明。局部遮蔽及同 URI 的重复属性会过滤。宿主通过协议能力启用声明编辑并校验固定 URI、前缀、插入位置和 UTF16 边界。手动与自动补全共享 Sora 编辑事务，选择候选后可一次撤销属性和声明。

6022 上 13 项定向测试、8 项宿主检查和 12.482 秒模拟器手动补全流程通过，设备验证了 UTF16 光标、属性后缀、界面重建及单次撤销，原 Manifest 字节保持且零工程 Gradle 任务。JAR 和源码 ZIP 离线逐字节复现，三个新资产已发布并匿名核对，保留 278 个既有资产。宿主 APK 体积不变。按包 URI 补全、其他 schema 和设计器资源注册生命周期仍待。见 evidence/xml-namespace-import-verification.json。

### 设计器资源注册生命周期 ART v44（2026-12-01）

沿用 AndroidIDE 按包查找、更新和清理资源表的行为。每个可编辑设计器持有独立注册表，按模型、变体、包归属和所选 XML 输入保留原 AAPT 表。变化的包重新编译，移除的包退出注册表。配置选择发生在返回的快照上，失败或取消保留上一完整集合。设计器关闭时释放注册表，界面重建按当前资源新建注册表并保留编辑草稿。

16 项宿主检查和两项模拟器流程通过，设备共 45.349 秒。验证相同包表对象复用、配置值、局部重建、变体隔离、失败回退，以及视图重建后旧注册表关闭和编辑撤销。没有工程 Gradle 任务。SDK JAR 和源码 ZIP 离线逐字节复现，三个新资产已发布并匿名核验，保留 281 个旧资产。宿主 APK 体积不变，系统预览原生档案仍独立编译。见 evidence/designer-registry-verification.json。

### XML 按包补全和五类资源规则 v13（2026-12-01）

宿主为显式包 URI 和限定资源引用传入同步模型中的资源根归属。源码库使用 Gradle namespace，AAR 在 XML worker 内调用上游 Manifest 包名解析。已验证同名属性和枚举的隔离、局部绑定、未知包、草稿覆盖及 Android/res-auto 回退。编入固定上游动画、属性动画、绘图、菜单和转场的 styleable 变换，接通手动与自动补全入口。

27 项 6022 专项、14 项宿主测试和两项模拟器专项通过。新测试工程在线和离线同步均超时，设备专项复用了保存的真实 Gradle 模型并验证源码库、AAR 和候选撤销，另外使用真实 SDK 验证五类资源候选。ADB 客户端已回收，两个临时工程已清理并核对原有五个工程及偏好。ARM64 APK 为 46,986,810 B，XML 引擎仍按需下载。源码 JAR 和 ZIP 离线逐字节一致，三个 v13 资产已公开并匿名核验，保留 284 个既有资产。Manifest 专用值补全后续继续。见 evidence/xml-resource-schemas-verification.json。

### Manifest 专用值补全 v14（2026-12-01）

编入固定上游权限常量和模糊匹配器，从所选 SDK 读取 Activity、Receiver、Service 的 action 列表及 category 和 feature。支持简称和模糊匹配，限定编辑范围为 Manifest 引号内的值，并保持最近命名空间绑定。

30 项 6022 检查、10 项宿主测试及 33.350 秒真实 SDK 设备专项通过，覆盖 CAMERA、camera feature、三类 Intent action 和 LAUNCHER，零工程 Gradle 任务。源码 JAR/ZIP 离线逐字节一致，三个 v14 资产已公开并匿名核验，保留既有 287 项。重新打包去除 1,999,590 B ZIP 空洞，2,540 项有效载荷逐字节相同。最终 46,986,801 B ARM64 APK 已安装并核对摘要，XML 引擎继续按需。权限 API 提示和项目/依赖标签仍待。见 evidence/xml-manifest-values-verification.json。

### XML 布局项目/依赖标签 v15（2026-12-01）

按上游的包根、限定包子节点和类名规则查询现有 ClassTrie。索引使用当前模块的源码根和编译类路径，并用未保存 Java 草稿覆盖磁盘包名。宿主只向按需 XML worker 传当前包的有界候选，原模糊匹配允许用候选替换整个开始标签名。简单及限定 SDK 标签同时可用。

33 项 6022 检查、15 项宿主及 73.788 秒设备专项通过。设备用历史同步模型重建隔离夹具，以实际 SDK JAR 作为该测试模型的二进制依赖，验证项目库源码、草稿、二进制、UTF16 标签替换和撤销。首次发生用例前启动 ANR，经 ART 预编译后同一用例通过，零新同步。三个资产公开并匿名核验，既有 290 项保留。ARM64 APK 46,986,806 B。见 evidence/xml-layout-class-tags-verification.json。

### Manifest 权限 API 提示 v16（2026-12-01）

编入固定上游 API 版本解析器和受限输入适配，读取所选 SDK 的 `data/api-versions.xml`，仅保留 `android.Manifest$permission` 对应字段的新增、弃用、移除版本。SDK 元数据缺失或无效时继续给出权限候选。自动与手动路径使用现有 API 文案。

36 项 6022 检查、11 项宿主及 27.013 秒设备专项通过。真实 SDK 的 `POST_NOTIFICATIONS` 显示 `Added in API 33`，选择后单步撤销，磁盘 Manifest 和原有工程保持，零 Gradle 任务。JAR 和源码 ZIP 离线逐字节一致，三个新资产公开并匿名核验，保留 293 个旧资产。已安装并核验 46,986,806 B ARM64 APK。见 evidence/xml-manifest-permission-api-verification.json。

### XML 分段属性值补全 v17（2026-12-01）

编入原资源引用模式与尺寸单位。可以从部分包名补到 `@package:`，从部分类型补到 `@package:type/`，再按包筛选条目。属性格式用于从裸名称推荐资源引用，尺寸支持带符号小数。宿主校验引号、尾部和候选语法，保留已交付的枚举与 flag 路径。

39 项 6022 检查、17 项宿主及 59.572 秒设备专项通过。真实 SDK 配合保存的 Gradle 模型验证 AAR 三阶段引用、项目库引用、裸字符串及 `-12.5dp`。零新 Gradle 任务，磁盘布局保持。JAR 和源码 ZIP 离线逐字节一致，三个新资产公开并匿名核验，保留 296 个旧资产。已安装并核验 46,986,812 B ARM64 APK。见 evidence/xml-attribute-values-verification.json。

### Gradle 本地外部配置失效（2026-12-01）

同步随 Gradle 8.7 实际选择记录本地外部脚本、外部模块构建脚本、复合构建设置和默认版本目录，并核对 Gradle 用户目录的 properties 和生效 init 脚本。保存模型前复查指纹，语言服务读取时再次检查，发现变更即要求重新同步，保留上次快照。已有缓存按原格式兼容。任意远程 URL 脚本、动态文件读取、外部约定插件源代码和其他 Gradle 版本的观察兼容仍需覆盖。

直接 Gradle 8.7 夹具实际观察到外部模块、复合构建、外部应用脚本和用户 init 脚本。7 项定向宿主测试通过，含配置缓存开启时的真实 Tooling API、同内容的链接重定向、同大小和时间戳改写、用户 init 优先级、缓存目录排除、旧模型兼容。ARM64 宿主和测试 APK 组装成功，主 APK 已安装并核对摘要。未重建或发布组件。

耗时排查：原生独立资源包设备用例的 312.693 秒中，模型连接占 150.477 秒，参考资源任务占 99 秒，界面阶段占 32.439 秒。另一条 XML 用例在等待 IDE 同步时耗尽 240 秒，历史另有 Termux 冷启动 ANR。本轮短时 ADB 连接和 shell 探针正常，单独 shell 超时根因仍未复现。

同一隔离纯 Java 设备用例两次在 180 秒同步期限内未拿到模型。第一次 Gradle 8.7 daemon 在任务启动约 86 秒后接到构建，日志止于开始执行构建。第二次日志止于 Tooling API 加载现有 Gradle 发行版，未生成该任务的新 daemon 日志，因此未取得线程栈。两次 ADB 均正常收回 instrumentation 失败结果。取消后原有五个工程和上次任务状态核对一致，未发现本轮遗留 ADB 客户端或 Gradle daemon。外部脚本失效的设备断言仍待完成。见 evidence/external-gradle-configuration-verification.json。

第三次设备同步仍在 180 秒期限耗尽，新 daemon 约第 121 秒开始执行。设备单独运行无仓库纯 Java 工程的 Gradle 8.7 `help` 成功，进程用时 122 秒，证明 Tooling API 之外也有慢启动。各用独立临时用户目录进行对照，仅设置 `-XX:TieredStopAtLevel=1` 的第二组用时 103 秒。一次对照未隔离设备文件缓存的影响，生产 JVM 参数保持。两组临时目录和进程均已回收。

一次临时将设备专项等待延长到 480 秒仍未返回模型。Tooling 层记录的连接耗时为 64 毫秒，Gradle daemon 实际在作业第 268 秒启动、第 317 秒收到构建、第 333 秒开始执行。ADB 正常返回 495.633 秒的测试失败结果，原工程列表与作业状态已核对。超时调整已撤回，设备模型失效断言仍待验证。

模拟器系统服务恢复后，同一个真实设备专项在 14.157 秒内通过。Gradle 模型记录了项目外的本地脚本，设备修改脚本时保持原大小和时间戳，下一次语言服务读取正确拒绝旧模型。旧模型仍可读取。测试已接入按需同进程组 jcmd 取样，本次未达到采样阈值。

### 编辑器代码键盘模式（2026-12-01）

按固定 AndroidIDE 的 `EditorPreferences.visiblePasswordFlag` 和 `IDEEditor.createInputTypeFlags` 接通设置，默认开启，切换后由 Sora 重建输入连接。两种模式均保留多行和禁止建议标志。7 项宿主测试及 56.177 秒的真实设备设置流程通过，覆盖 `EditorInfo` 输入标志、取消、重建、恢复默认、草稿选区和撤销。首次设备检查由模拟器硬键盘令 Sora 返回 `TYPE_NULL`，调整测试仅在读取输入连接时暂时允许软键盘，生产逻辑无需修改。

ARM64 APK 46,989,642 字节，已安装并核对摘要与插件边界。原工程、三组偏好和原 Gradle 任务保持，设备用例无需 Gradle 同步。见 evidence/editor-code-keyboard-verification.json。

### Java 类名匹配设置 v24（2026-12-01）

标识符补全按固定 `IdentifierCompletionProvider` 的规则决定是否在小写时查类名。默认开启，采用固定上游应用 Preference 后端的有效默认值。复用原 `Completions.kt` 的匹配分级、模糊比率和原 `FuzzySearch`。大写标识符继续查类名。作用域、接收者成员、import 语句和诊断精确导入沿用原路径。宿主限制候选编辑位置并在设置变化时清除旧的自动候选。

6022 定向 22 项测试及对应源码离线逐字节复现通过。宿主定向 21 项测试通过。17.987 秒设备专项用已有的 Vulkan Snake 真实模型，验证开关两侧结果、Javac 快照复用、候选与 import 一次应用和一次撤销，零新 Gradle 任务。原有模型、工程和偏好已核对。

新 JAR、对应源码和 pin 已公开并匿名核对 SHA256，299 个既有资产保持。ARM64 APK 为 46,990,757 字节，核对安装摘要和 DEX 边界。原匹配引擎仅在按需 JVM 组件中。证据见 evidence/java-class-completion-component.json、java-class-completion-device.json 和 java-class-completion-publication.json。

### 大批项目替换与语义草稿（2026-12-01）

项目替换保留 12 个标签。超出部分加入草稿审阅列表，打开时建立 Sora 缓冲区并重放逐文件撤销历史。预览和应用对搜索截断、草稿容量、磁盘基线和草稿版本执行整批校验。显式保存复查所有替换目标，逐文件写盘并回读。较晚的 IO 失败保留先前已写入文件的基线，其余草稿仍待保存。

Java v25 和 XML v18 每次支持最多 512 份草稿及合计 8 Mi UTF-16 字符。宿主按语言过滤请求文档，两种插件各自使用相关草稿。15 项宿主及 9 项远程测试通过，组件在 6022 由对应源码离线复现。模拟器通过 51.557 秒的 16 文件替换流程，覆盖重建、审阅、逐文件撤销重做、冲突阻止写盘及重试。另用现有 Vulkan Snake 模型在 27.961 秒内核验 Java/XML 各自第 17 份草稿，零新 Gradle 任务。

六个组件资产公开并匿名核对，302 个旧资产保持。最终 ARM64 APK 为 47,009,105 字节，安装摘要及可选插件边界已核对。用户工程、偏好和原任务保持。证据见 evidence/bulk-replacement-device.json、bulk-language-components.json、bulk-language-device.json 与 bulk-language-publication.json。

最近一批替换支持整批撤销。先校验所有目标草稿的身份、版本及撤销记录，任一目标有后续编辑即拒绝整批撤销。撤销恢复原草稿和选区，磁盘内容由显式保存更新。12 项项目替换宿主测试通过，15 文件设备流程在 40.907 秒内通过，覆盖保存、界面重建、未打开草稿重做与再次保存。原工程、偏好和任务状态已核对。见 evidence/project-batch-undo-device.json。

### 文件树按类型新建（2026-12-01）

接通目录长按的新建文件和文件夹。Java 包目录提供类、接口、枚举和 Activity，Activity 可在相同源集生成布局。资源目录支持布局、菜单和绘图 XML，三个模板按固定上游字节打包。新建使用独占写入，拒绝符号链接、现有文件和打开的草稿路径，组合创建失败回滚已建条目。

4 项宿主测试、ARM64 构建和 DEX 边界检查通过，设备上宿主 APK 摘要已核对。测试包安装返回 Android package 服务断管，复查该服务一度不可用，设备界面专项未启动。见 evidence/file-creation-verification.json。

包服务恢复后完成 6.109 秒设备专项。实际创建 Activity 与同源集布局、在资源根新建菜单并打开编辑器，原项目和 Gradle 作业保持。见 evidence/file-creation-device.json。

### Gradle、项目启动和设计器属性（2026-12-01）

宿主接通堆栈、日志等级、扫描、警告、构建缓存和离线模式。同步及选定任务共用该配置，并支持用选定的安装目录替代项目 Wrapper。切换安装目录使旧模型失效。缓存清理需要在工具页确认，检查 IDE 作业状态后仅清理 Gradle 缓存目录。项目启动可启用最近项目恢复和打开前确认。

设计器属性列表接入已发布的原 adapter 属性名。新增属性时过滤现有字段，保留最近生效的 Android 命名空间，处理局部前缀遮蔽。属性值建议通过已发布的 XML worker 和真实项目模型计算。请求在私有内存副本上构建，仅采用所选属性引号中的编辑。关闭属性窗口时取消本次请求。

32 项宿主检查通过，覆盖上述 Gradle、项目启动、属性列表及文件树配置。属性值建议及 XML 编辑边界另有 21 项定向宿主检查通过。ARM64 APK 已构建，并通过实际 DEX 插件隔离检查。设计器属性值设备专项在 7.461 秒内通过，验证原 XML worker 返回 SDK 枚举，选择候选只更新输入框，确认后可在设计器内撤销。现有同步模型、Gradle 作业及磁盘文件保持。见 evidence/designer-attribute-values-device.json。

项目启动及 Gradle 设置设备专项在 5.273 秒内通过。实际工具页保存离线选项，并验证重开确认的取消和接受。Gradle 外部 apply-from 脚本改变后的旧模型拒绝与重新同步专项在 14.157 秒内通过。早前一次同步卡住后未取得线程取样，根因仍未确认。见 evidence/project-startup-settings-device.json 与 evidence/external-gradle-configuration-verification.json。

### Java 构造器导航及编辑器位置恢复（2026-12-01）

Java v26 处理构造器声明、new 表达式及 Type::new 的跳转与引用。排除 javac 隐式构造器调用抢占光标。19 项远端检查通过，1 项跳过，6022 干净源码重建逐字节一致。模拟器实际 native JVM 检查通过，三个新资产公开并匿名核验。见 evidence/java-constructor-navigation-publication.json。

Sora 在实际视图尺寸及异步布局就绪后恢复双轴滚动，标签和 Activity 重建保留选区。导航历史保存双轴位置，只读依赖源码也可在布局完成时显示目标。8 项宿主和 2.243 秒设备专项通过，工程列表与磁盘原文保持。见 evidence/editor-viewport-verification.json。

### 彩色 Vulkan 贪吃蛇交付（2026-12-01）

通过精简宿主再次在模拟器内用 IDE 构建、原地安装并启动贪吃蛇，耗时 14.617 秒。交付 APK 和 native 库与完整玩法、六节六色及存档设置验收的产物字节一致。可在 build/ide-delivery 取得 IDE 与贪吃蛇 APK。见 evidence/vulkan-snake-delivery-recheck.json。

### LogSender v2 多进程采集（2026-12-01）

Android 12 起用系统 logcat UID 过滤收集选定调试应用的多个进程，旧系统继续走主进程 PID。Binder 的 UID 和发起 PID 校验、私有管道及会话限额继续生效。API 35 设备通过实际 Activity 和后台服务的双 PID 采集，并排除了宿主 UID 日志。6022 离线复现 AAR，三个新资产公开且匿名核验。手机端空白私有目录实际下载、验证并生成注入配置通过。见 evidence/logsender-v2-device.json、logsender-v2-publication.json 和 logsender-v2-public-download.json。

### 原版模板缩略图（2026-12-01）

固定上游八张原图按模板 ID 展示，组件下载不可用时仍保留文字选择。75,612 字节的外置组件在 6022 由对应源码离线复现。三个新资产已发布并匿名核对。模拟器空缓存下载后显示八种原预览，选中 Compose 并重建仍保留选择。见 evidence/template-gallery-public-download.json。

工具路径页现可选择实际安装的 JDK 或恢复自动检测。验证所选路径保存在工具配置中，并进入运行环境。4.301 秒设备专项通过。见 evidence/jdk-picker-device.json。

交付宿主从实际 IDE 再次构建、安装并启动彩色 Vulkan 贪吃蛇。生成的 APK 与完整玩法验收版本字节一致，工程列表和原任务保持。见 evidence/vulkan-snake-final-delivery.json。

### Java 静态导入、依赖源码与 XML 值补全（2026-12-02）

Java v27 的诊断提供静态方法及字段导入。候选通过 javac 检查可见性、重载和已有同名绑定，应用后可单步撤销。模块或源码集目录下的源码附件可按实际二进制和擦除签名定位，真实 Maven 工程通过只读打开和返回草稿验证。

XML v19 补全主题属性引用及百分比。混合属性同时保留百分比和尺寸候选。模拟器使用真实 SDK 验证 `12.5%p` 和 `12.5dp` 同时可选，保留引号和撤销。41 项远端组件测试、22 项宿主测试及三条设备功能流程通过。六个新资产已公开并匿名核对，ARM64 APK 已保留数据安装并核对 SHA-256。输入过程中的静态成员候选及更广依赖附件兼容仍待。见 evidence/java-xml-priority-verification.json。

### Java 静态成员输入补全及平台和 AGP 源码（2026-12-02）

Java v28 使用 javac 语法位置、实际作用域和类路径，提供未导入的静态方法和字段。类路径索引在草稿修改时复用，选择候选同时替换标识符和插入精确静态导入。模拟器验证静态方法和字段的弹窗选择、CRLF、单步撤销及磁盘不写入。

SDK 源码按实际 `android.jar` 的 API 版本查找已安装的对应目录。AGP 缺失 `srcJar` 时绑定同坐标 Maven 附件或唯一 Gradle 缓存附件，AAR 绑定实际主编译 JAR。Android 34 的 `Log.isLoggable` 只读跳转与返回，以及真实 AGP 8.5.2 本地 Maven AAR 的缺失附件重载定位通过。22 项远端、29 项宿主和两项设备专项通过。源码离线复现与三个资产公开校验通过，交付 ARM64 APK 保持 46,125,105 字节。见 evidence/java-v28-verification.json。

### Java 扩展平台、分类制品和空白编辑诊断复用（2026-12-02）

Java v29 匹配 SDK 扩展或预览平台的同名源码目录，并支持可选 SDK JAR。数字扩展平台缺少专用目录时可使用同 API 基础源码；javac 继续核对实际二进制与声明。AGP 已解析的带 classifier 制品和外部测试夹具使用自己的源码附件。宿主覆盖扩展 SDK 和夹具。模拟器的真实 AGP 8.5.2 工程使用 `paidDebug` AAR，验证仅有基础附件时不返回定义，添加正确附件后定位到指定重载。

空白编辑经 javac 扫描确认 token 及注释原样后复用诊断，并重算范围和行列。模拟器逐项对照冷编译，覆盖 CRLF、Tab 和 UTF-16，修复标识符后重新分析。18 项远端、23 项宿主和两条设备流程通过。三个外置资产离线复现并公开核验，ARM64 APK 保留数据安装，增加 4 KiB。语义 token 修改的局部分析仍待。见 evidence/java-v29-verification.json。

### 本地 AGP 项目测试夹具导航（2026-12-02）

从现有同步 init 脚本取得 AGP 已选变体的测试夹具组件、源码根及独立编译类路径。夹具作为独立 Java 编辑上下文，可访问本模块主源码。消费者通过已解析的测试夹具依赖边取得源码，校验构建类型和维度，夹具私有类路径保留在夹具上下文。

19 项宿主检查及本地 AGP 8.5.2、8.6.1 两模块同步通过。模拟器使用 AGP 8.5.2，18.046 秒专项覆盖定制目录的精确重载、`paidDebug` 变体隔离和夹具到主源码跳转。复用现有 tooling v4 和 Java v29。ARM64 APK 保留数据安装，体积保持 46,129,201 字节。见 evidence/agp-test-fixtures-verification.json。

### Java 方法体局部诊断（2026-12-02）

Java v30 复用 javac 已有符号，重新解析并归因单个普通方法体，再调用原 javac 控制流检查。更新诊断范围、未使用声明和异常提示。签名、多文件、类路径变化和不支持的语法回退全量分析。局部快照仅服务诊断，补全和导航取完整快照。

6022 八项定向检查及干净源码离线复现通过。模拟器复用真实同步工程和 native JVM，2.758 秒专项逐项对照冷编译，覆盖连续编辑、类型错误、确定赋值错误、修复、签名回退及草稿保留。ARM64 APK 已保留数据安装并核对 SHA-256，体积保持 46,129,201 字节。三个组件资产已发布并匿名核验。见 evidence/java-v30-verification.json。

### Java 局部诊断、补全和定义扩展（2026-12-03）

Java v31 复用原 javac 的归因、局部类清理和控制流分析。隐式 `super()` 构造器按所属类检查空白 final 字段，普通方法支持 lambda 及现有局部类的重解析。光标位于修改方法体内且快照无编译错误时，补全和定义共用该快照。显式委托、局部类清单变化、语法问题和跨方法查询触发全量分析。

6022 的 11 项定向测试和源码离线逐字节复现通过。模拟器 4.277 秒专项验证了构造器诊断与冷 javac 一致、含 lambda 及局部类的草稿可补全并定位定义。20 项宿主检查通过。官方 SDK 34-ext12 临时环境使用 AGP 8.5.2 release 和 8.6.1 debug，实际同步并跳到 `Log.isLoggable`，同时验证可选 boot JAR 源码附件。SDK 36.1 按同版本目录匹配源码，真实设备和 AGP 8.13+ 尚待验收。三个组件资产已发布并匿名核验，ARM64 APK 已保留数据安装。见 evidence/java-v31-verification.json。

### 布局设计器的静态布局别名（2026-12-03）

ART v45 通过现有 AAPT2 构建和 Android Resources 取得当前配置选中的布局资源 ID。可编辑画布按目标包和资源名展开静态布局别名，保留 include 的编辑位置、局部主题、尺寸覆盖和原 XML。预览前对从布局可达的别名检查循环、深度与展开节点数。

SDK 34 资源在现有模拟器与系统 LayoutInflater 对照通过。白天使用应用布局文件，夜间跨依赖包沿两段别名解析，背景、颜色和尺寸一致。循环别名提前拒绝。外置 DEX 和源码归档均逐字节复现，三个公开资产已匿名核验。ARM64 APK 保留数据安装，大小为 46,129,201 字节。动态布局引用、通过别名推断 Activity 归属及其余预览一致性待做。见 evidence/layout-alias-v45-verification.json。

### 布局别名的 Activity 主题（2026-12-03）

Activity 归属使用 v45 已链接的资源表解析直接布局引用和多层 include，忽略被所选配置下别名覆盖的源文件。解析出不同自动主题时在同一资源归档上重新创建主题上下文。

14 项宿主检查通过。模拟器内实际设计器 13.788 秒专项通过，白天经两层别名匹配 Activity 并应用 `setTheme`，切到夜间后别名指向另一布局，当前布局恢复应用主题。原 XML 和工程任务未改动。复用已发布 v45，ARM64 APK 保留数据安装。动态 `?attr` 布局引用仍待接入。见 evidence/layout-owner-alias-verification.json。

### 布局设计器的主题属性 include（2026-12-03）

ART v46 使用 Android 资源表按当前配置和布局主题解析 `<include layout="?attr/…">`。可编辑画布展开实际目标并保留 XML。系统预览沿选中的二进制布局树预检主题作用域、布局包归属、循环及展开上限，再由 LayoutInflater 构造控件。

SDK 34 的模拟器专项验证了白天布局别名、夜间跨包 `<merge>`、主题覆盖、尺寸、同级主题隔离和无效引用拒绝。外置 DEX 与源码 ZIP 逐字节复现，三个资产已发布并匿名核验。ARM64 APK 保留数据安装，大小为 46,129,201 字节。动态引用参与 Activity 反向关联仍待。见 evidence/layout-include-v46-verification.json。

### 动态 include 的 Activity 主题（2026-12-03）

ART v47 使用私有 APK 的二进制 XML 和各 Activity 的主题反查动态 include。View Binding 和直接布局 ID 进入同一条查询路径，保留间接静态别名。可编辑画布查询 Android 的 `View_theme`，处理样式提供的局部主题及显式覆盖。

21 项宿主检查及两项模拟器验证通过。实际设计器验证日夜分别匹配不同 Activity、重建、资源变化后共享目标回到应用主题、XML 和任务不变。组件离线复现并匿名核验，ARM64 APK 保留数据安装。见 evidence/layout-v47-verification.json。

### RTL 原生布局、拖放与 XML 输出（2026-12-03）

ART v48 在系统预览和可编辑画布根容器上应用预览方向，宿主 IDE 方向不受影响。RTL 横向拖放按视觉顺序计算插入点，合并展开仍只占一个作者节点。XML 输出沿用只读 Sora 及 XML 着色，复制原草稿。

SDK 34 对照测试覆盖四组原生含 LTR/RTL 与两种根布局。最终 ARM64 APK 保留数据安装并核对摘要，真实界面验证动态 Activity 归属、RTL 拖放、复制和撤销。15 项宿主检查通过。外置组件与源码逐字节复现，三个资产已公开核验。交付 APK 46,137,393 字节。见 evidence/layout-v48-verification.json。

### 自定义生成资源和最终 Manifest（2026-12-03）

同步时读取 AGP 注册的自定义资源生成目录及生产任务的声明输出，沿用原 AGP 依赖层、源集层和生成层顺序。导航输入记录生成产物和可验证的源目录。已确认没有导航 XML 时可合并空 JSON。待生成文件出现后，设计器自动重载。干净项目使用所选变体最终 `MERGED_MANIFEST` 的主题，含未保存 Manifest 草稿时仍使用现有源码合并。

AGP 8.5.2/8.6.1 在 SDK 34 上完成干净导出以及双模块 `freeDebug` 参考构建。模拟器实际 IDE 同步 238.484 秒、构建 115.307 秒，核对导航合并结果与原 AGP 一致，两种预览使用生成文字、依赖颜色和最终主题，并验证删除及恢复 Manifest 产物时自动重载。7 项宿主检查通过。沿用已有组件，ARM64 APK 增加 4 KiB，保留数据安装。见 evidence/designer-generated-inputs-verification.json。

### 原生控件样式与状态色对照（2026-12-03）

编辑画布保留 SDK 二进制 XML 解析后的行数、行距、断行和着色属性。修复二次应用 `singleLine=false` 将显式 `maxLines=2` 重置为无限行，以及已由 SDK 加载的依赖绘图被兼容路径误报。

模拟器对照两种预览验证应用、依赖和框架三层样式混合继承，日夜资源中的文字、复合图形、图标和勾选标记状态色保持一致。7 项宿主检查通过。SDK 34/AGP 8.6.1 双模块参考工程按常规资源合并方式完成构建。ARM64 APK 保留数据安装，复用现有设计器组件。见 evidence/designer-widget-parity-verification.json。

### 原生 RelativeLayout 锚点和 include ID（2026-12-03）

用 `<include>` 自身的 SDK 主题解析样式 ID。SDK 父容器生成的锚点保留包限定引用、样式清除及缺失目标时的父级对齐。编辑画布按实际挂接子项检查重复、自引用及同轴循环，原 XML 保持原样。

旧包在模拟器复现 include ID 取错。修复后两项设备专项在 15.394 秒内通过，覆盖 LTR、RTL 以及既有 GridLayout、权重和 merge 参数。28 项宿主检查通过。ARM64 APK 大小保持 46,141,489 字节，已保留数据安装并核对 SHA-256，继续使用 ART v48。见 evidence/designer-relative-layout-verification.json。

### 设计器属性面板的 SDK 元数据（2026-12-03）

属性名和值选择复用 XML v19。请求使用所选节点的草稿及命名空间，属性候选随控件继承和父容器变化。值选择在缺少专用候选时查询 SDK 属性定义。关闭属性面板取消请求，过期结果丢弃。

相对布局锚点和单选组值列表按当前画布子控件的实际链接 ID 构建，保留 ID 的包身份，排除重复和编辑目标自身。模拟器验证普通值选择、`showDividers=middle`、单步撤销、原文件保留，以及 LTR 和 RTL 下样式化 include 的锚点候选。两项专项合计 21.768 秒。

搜索测试补上当前构造器所需的遮罩 View 和测量后的视口。11 项设计器、12 项相对布局及 9 项搜索宿主测试通过。ARM64 APK 保留数据安装，沿用现有组件。见 evidence/designer-property-metadata-verification.json。

### 设计器资源接口与外置 AAR 验收（2026-12-03）

取值菜单从当前合并快照筛选实色和状态色。SDK 已构造的 Spinner 和 ListView 保留带样式文本的原生 adapter，分隔线和下拉背景按 SDK 读取。选中描边叠加到原前景之外，`<include>` 可见性使用与 ID 同源的已编译属性及局部主题。

SDK 34、AGP 8.6.1 真实外置 AAR 的 `freeDebug` APK 通过日夜对照，设备导出的 XML 在原工程成功重建。23 项宿主检查及两项模拟器专项通过。ARM64 APK 已保留数据安装并核对 SHA-256，复用 ART v48。布局设计器在固定上游内置控件范围的两项剩余任务已完成。见 evidence/designer-aar-completion-verification.json。

### 编辑器剪贴板命令及 Java 输入控制（2026-12-03）

编辑器更多菜单委托 Sora 剪切、复制、粘贴。Java 括号换行和查询缩进独立设置。后台分析完成后读取最新等待版本，保留普通设置变更前的原生文档，禁用 Tree-sitter 后关闭句柄。

12 项宿主测试和 46.513 秒模拟器专项通过。设备验证选区剪贴板操作、两项输入设置互不影响、复用同一原生文档、硬 Tab、IME 与硬件 Enter、重建后单步撤销。ARM64 APK 保留数据安装，沿用 Tree-sitter v5。见 evidence/editor-input-controls-verification.json。

### Java v32 局部分析及 SDK 源码 ZIP（2026-12-03）

复用 javac 快照处理显式 `this()` 和 `super()`，重新归因后检查委托目标。命名局部类可增删改名，其他方法的生成类编号有变化风险时回退完整分析。方法体内可定位的语法错误保留可复用的编译树，修正后继续局部分析。无错误快照支持同类跨方法补全和定义，并更新偏移。宿主可匹配扩展平台与同 API 基础平台的 SDK 源码 ZIP。

6022 上 15 项定向测试通过。增量产物与干净构建仅有一个匿名类的调试变量名差异，采用干净产物，从发布源码离线重建 JAR、源码 ZIP 和配置逐字节一致。21 项宿主测试及模拟器 32.416 秒专项通过，实际补全及语法诊断与冷 javac 对照。三个资产已发布并匿名核验，359 个旧资产保持。ARM64 APK 保留数据安装，大小维持 46,145,585 字节。见 evidence/java-v32-verification.json。

### Gradle 配置失效与变体资源索引（2026-12-03）

Gradle 8.7 同步记录约定插件和 buildSrc 的主源码树、资源目录及 `providers.fileContents` 实际读取的文件。增删与同时间戳内容改写均使缓存失效。旧快照保持可读，下一次同步后使用新增指纹。XML 索引和资源归属补入选中 AGP 变体实际导出的本模块资源根，包含旧 tooling 模型未列出的生成目录。

29 项宿主测试通过，包含真实 Gradle 8.7 Tooling API 同步及自定义源码目录。模拟器实际同步和缓存失效在 148.180 秒内通过，补齐夹具命名空间后的资源归属、预览和重建专项在 30.397 秒内通过。已保留数据安装 ARM64 APK，大小维持 46,145,585 字节，沿用现有组件。见 evidence/gradle-inputs-resource-index-verification.json。

### 模拟器单工程集成验收（2026-12-03）

在 IDE 内完成五个旧项目的删除确认和 `verfication` 的模板创建。模拟器私有目录保留旧项目归档，工作区只剩 `verfication`。同一工程的 Java 补全、跨文件定义和返回、XML 资源补全、布局设计器添加与撤销及 XML 对照均通过。

从 IDE 同步并构建 Java、C/C++ 和 Vulkan APK，已安装并核对摘要。从 IDE 启动后通过 Java 按钮、Vulkan 出帧、五节五色像素核对和游戏存档。见 evidence/verfication-project-ui.json。

### C/C++ 定义跳转与引用查找（2026-12-03）

编辑器复用 Termux `clang` 软件包内的 clangd 和现有 JSON-RPC 传输。支持工程目录及常见构建目录的 `compile_commands.json`，索引存放在应用私有缓存。查询采用 UTF-16 位置和当前草稿，其他未保存标签页先完成语法分析再返回位置。结果复用编辑器的跳转历史。

`verfication` 实测从未保存的 Vulkan C++ 草稿跳到 `snake.c` 实现、从实现查找调用位置并按历史返回。已核对磁盘源码与查询后进程回收。JNI 跨语言跳转尚待接入。

clangd 自动读取 AGP 发布到 `.cxx/tools/<variant>/<abi>` 的编译数据库。模块和变体取自有效的同步模型，优先选设备 ABI。保留手动配置的数据库；多个非设备 ABI 并存时保持 clangd 默认解析。3 项宿主测试通过。模拟器基于真实 `:app` 同步模型和 `debug`、`release` 目录夹具，验证 `debug/arm64-v8a` 的跨文件定义、引用和返回。

### JNI 命名导出的跨语言跳转（2026-12-04）

Java、C 和 C++ 编辑器加入 JNI 对应位置。复用 Termux Ctags 和带草稿的项目搜索，按 JNI 短名、长名参数和包、类归属匹配。模拟器验证 `GameNative.reset` 双向跳转，以及未保存标签页中的 `int` 与 `long` 重载定位、UTF-16 光标和返回历史。3 项宿主测试和 2 项设备专项通过，查询后回收工作进程。

### JNI 动态注册的跨语言跳转（2026-12-04）

识别 C 和 C++ 直接调用 `RegisterNatives` 的源码注册表。以 `FindClass` 的类名、注册方法名、参数和返回描述符匹配 Java 声明，定位同一翻译单元中唯一可解析的 Ctags 函数定义。支持从定义或注册表中的函数指针反向跳转。运行时拼装、宏封装、跨翻译单元和依赖编译条件的注册仍超出解析范围。

7 项宿主测试通过。模拟器 `verfication` 动态注册专项用时 9.431 秒，命名导出专项用时 8.880 秒。覆盖未保存 Java/C++ 草稿、重载、返回类型过滤、指针跳转、返回历史、磁盘源码及进程回收。arm64 交付 APK 已安装，增加 4096 字节，组件资产未新增。见 evidence/jni-registrations-verification.json。

### JNI 注册函数跨文件跳转（2026-12-04）

注册表引用另一个 C/C++ 源文件中的函数时，按注册表中的指针位置复用 clangd 定义查询。反向跳转也验证 clangd 返回的文件及光标位置，排除同名函数。每次查询在同一注册文件内批量复用 clangd 会话。同一个表和 `RegisterNatives` 调用仍需出现在同一个源码文件中。

8 项宿主测试通过。模拟器跨文件专项 10.973 秒，同文件注册专项 9.017 秒，独立 clangd 定义及引用专项 8.060 秒。核对三份磁盘源码、进程回收和安装摘要。arm64 APK 大小保持 46,198,917 字节。见 evidence/jni-cross-file-verification.json。

### JNI 注册调用与注册表分文件（2026-12-04）

解析注册调用的表参数，用 clangd 返回的定义文件、偏移和草稿内容确认注册表。支持限定表名和取首元素地址，同一查询复用解析结果和候选文件的 Ctags 输出。宏封装和运行时组装的表仍超出源码解析范围。

9 项宿主测试通过。模拟器独立调用、表和 C 实现专项 14.026 秒，跨文件实现专项 10.232 秒，同文件注册专项 8.936 秒。已安装 arm64 APK，增加 8192 字节。见 evidence/jni-split-table-verification.json。

### JNI 表项与计数宏（2026-12-04）

识别同文件中可确认的宏定义，支持直接传入指针，以及用 `#` 提取 Java 方法名、用 `##` 拼接本地函数名。验证 `sizeof` 计数宏实际按数组元素数计算，遇到未知定义或 `#undef` 时跳过。ABI、头文件宏、宏封装整个注册调用和运行时生成的表未作推断。

11 项宿主测试通过。模拟器宏专项 9.773 秒，同文件注册 9.661 秒，分文件注册 13.264 秒。覆盖双向跳转、宏调用处回跳、草稿、签名区分和源码保留。已保留数据安装 arm64 APK，体积 46,207,109 字节。见 evidence/jni-macro-rows-verification.json。

### JNI 注册调用包装宏（2026-12-04）

解析同文件定义的 C/C++ 宏，按形参对应调用中的环境指针、类、表和数量，支持宏内同一环境的 `FindClass`、数组计数与 C 的 `do…while (0)` 包装。clangd 按调用实参位置确认跨文件表，排除同名表。头文件定义和运行时组装的表仍待处理。

13 项宿主测试通过。模拟器包装宏专项 14.171 秒，直接分文件注册 14.046 秒，表项宏 9.005 秒。已核对草稿、双向跳转、返回和进程回收。arm64 APK 增加 4096 字节，已保留数据安装。见 evidence/jni-register-wrapper-verification.json。

### JNI 项目头文件宏（2026-12-04）

批量查询项目头文件中的表项、计数与注册调用包装宏。使用 clangd 返回的定义位置和已保存头文件确认每个调用点的实际宏，按当前编译参数处理预处理条件。保留翻译单元草稿位置，头文件的编辑需保存后才参与解析。

14 项宿主测试通过。模拟器头文件宏专项 20.546 秒，本地调用包装宏 13.443 秒，本地表项宏 9.133 秒。覆盖同名宏条件分支、同名注册表排除、双向跳转、返回和进程回收。arm64 APK 增加 4096 字节，已保留数据安装。见 evidence/jni-header-macros-verification.json。

### JNI 运行时填充固定数组（2026-12-04）

解析未初始化或零初始化的本地固定数组，支持在同一代码块连续按固定下标写入完整表项。重复赋值使用注册前的最后一项，且注册范围内每个下标都需有可解析的表项。暂限直线赋值，条件、动态下标或数组被传给其他函数时跳过。

16 项宿主测试通过。模拟器固定数组专项 9.714 秒，头文件宏专项 18.866 秒。验证重载、重复赋值、部分注册、草稿、历史和进程回收。arm64 APK 已保留数据安装，体积保持 46,215,301 字节。见 evidence/jni-runtime-array-verification.json。

### JNI 运行时填表的分支、下标和辅助函数（2026-12-04）

跟踪本地数组的 `if/else` 与可求值的 `for` 循环。条件未定时保留可确认的候选，依据每条路径的整数值确定槽位和注册数量。直接辅助函数可通过 `JNINativeMethod*` 或数组形参写表。跨文件通过 clangd 确认定义，再使用实际写入位置解析函数指针。任意指针写入、不可求值的循环或下标及超过分析上限的路径仍会跳过。

19 项宿主测试通过。模拟器集成专项 19.080 秒，验证两个分支候选、动态下标和数量、定义在另一文件的辅助函数、C 实现、表项回跳及草稿历史。固定数组专项 9.093 秒。arm64 APK 增加 8192 字节，已保留数据安装。见 evidence/jni-runtime-flow-verification.json。

### Gradle 工程模型（2026-12-04）

两维度 flavor 的应用和库模块在 AGP 8.5.2／8.6.1、8.10.1 和 8.13.2 的真实工程上验证了 debug、release 两套模型。每套模型覆盖实际依赖、应用 ID、源集、生成资源、Manifest 和稳定资源 ID。同步复用 Gradle 配置文件访问事件，跟踪文件内容、路径状态和目录清单，并保留复合构建、buildSrc 和文件 Provider 跟踪。

Tooling v5 使用官方 AGP 8.11.1 参数接口补齐新版依赖请求。Wrapper 安装输出进入任务日志，JSON-RPC 使用独立输出。基础工具链将官方 Build Tools 35.0.0 加入现有安装入口。6022 的 8 项组件测试、离线源码复现和三个公开资产的匿名摘要核验通过，保留 362 个旧资产。17 项宿主工具链测试通过。

模拟器的 AGP 8.6.1、8.10.1 和 8.13.2 旋转同步分别通过，耗时 117.901、196.366 和 342.702 秒。后两个组合使用独立 Maven 测试仓库和已补齐的 SDK，AGP 8.13.2 通过首次 Wrapper 下载与同步。已核对真实项目依赖、选中变体、同大小同时间戳配置改写失效及历史快照保留。最终 46,223,493 字节 arm64 APK 已保留数据安装。见 evidence/gradle-model-verification.json。

## 2026-12-04 IDE 组件版本收敛

ARM64 宿主改用 XML v20、模板 v2 和设计器 v49。XML 与模板使用共享的 Tooling v5、Java v33、XML v20 配置，移除四份独立依赖配置。6013 上 XML 和模板共通过 103 项测试及独立源码离线复现。设计器在本机 SDK 复现，DEX 与 v48 字节一致。

主 APK 签名、DEX 边界及九份组件配置均通过。模拟器保留三个现有项目，安装摘要一致。两项宿主测试和四项设备用例通过，覆盖设计器公开下载和渲染、XML 格式化、模板列表及 Java/Compose 项目创建。公开 Release 累计删除 348 个旧资产，保留九组现行组件及两份公共文件。6013 另删除 102 份旧 JAR/AAR 生成品。详见 evidence/ide-component-latest-verification.json。
