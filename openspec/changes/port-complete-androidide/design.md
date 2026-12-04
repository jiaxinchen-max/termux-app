# 设计

采用固定上游源码及可复现依赖，先闭合 Sora、编译器、Tree-sitter 和 tooling 依赖，再接入宿主。保留 GPL 许可和版权。宿主最低 API21 不变，IDE API26 门禁不变；不靠 overrideLibrary 掩盖运行时兼容性。

复用现有欢迎页、会话、任务服务和原生 Termux。编辑器替换为 Sora，保留未保存文本、UTF16 光标、标签和旋转恢复。语言请求携带项目及文档版本，过期结果丢弃，项目模型提供实际类路径，禁止用词表假装语义补全。

原日志 IPC 必须适配包名、校验调用者及会话并限制日志量；不得自动开启统计遥测。XML 上游未实现的定义、引用、签名和诊断，以及 Kotlin 语言服务、翻译器、Asset Studio、完整 NDK 支持均明确为上游缺口。

受保护构建路径：settings.gradle、各模块 build.gradle 和必要的 Manifest。影响仅限新增 IDE 依赖及连接；通过 revert 本次变更回滚。验证包含依赖解析、模块编译、宿主 API21/API26 兼容、原有 IDE 测试和人工安装后设备验证。用户已批准完整移植所需构建适配；当前本地环境已获直接安装 APK 授权，使用 adb install -r 保留数据。

## 依赖与宿主适配核对

Sora 原 snapshot 元数据返回404，采用相同 ce8de8e 完整源码并在 preBuild 校验284个上游文件；宿主 Gradle 直接依赖模块，不依赖本地预发布二进制。六个 Tree-sitter 4.3.1 组件的 Maven Central POM 可获取；尚不能仅凭 POM 判定运行验证通过。

原 core/common 的 BaseApplication.onCreate 会调用 ToolsManager.init，不能让 TermuxApplication 直接继承它并执行原初始化。迁移时以宿主上下文适配公共服务，复用现有 Termux 环境和 IdeToolchain 的自定义 JDK/SDK 设置；不得覆盖已有运行环境。原核心路径 Environment.init 使用 context.filesDir，但默认 JDK 为 usr/opt/openjdk、SDK 为 home/android-sdk，需要接入宿主实际配置。

上游独立构建使用已由本仓库源码生成的 Sora AAR 替换失效 snapshot，仅用于验证语言服务依赖闭合；该本地验证目录不成为宿主运行或发布依赖。独立构建的缺失 Git tag 版本解析通过其原生构建版本配置解决，不改变 termux-app 版本或 APK 命名。

## Native Java 语义适配

继续复用现有 native JDK，将固定上游 java-compiler、jdk-compiler、properties-parser、google-java-format 以及原始 AST 访问器构建成独立 JVM 组件。
宿主不直接加载依赖原 BaseApplication、ToolsManager 和 ART 环境的 JavaLanguageServer AAR，而通过私有 stdio 协议适配真实模块上下文和未保存文档。
这只是原服务的语义子集，原动作、设置、增量编译器、自动补全及完整诊断/语言接口仍待移植；自动诊断宿主子集接入见后文；不能将本适配层描述为原 JavaLanguageServer 完整接入。

每个请求使用独立编译状态，禁止注解处理和类文件生成。请求携带文档版本和项目身份，结果应用前再次验证文档、配置和工具路径；取消只回收身份核验通过的私有 runner 进程组。
基础接入先提供手动菜单操作；新增可选自动Java诊断的防抖和资源策略见后文，仍未默认在输入过程中反复启动JVM。真实 Android 平台分析、组件进程退出和取消分别保留设备证据。

项目配置使用本地 Gradle 脚本、属性、版本目录、Wrapper 和 buildSrc/build-logic 源码的内容指纹；普通 Java 源文件保存不要求重新同步。
Gradle 8.7 同步同时记录被选中的外部脚本、复合构建约定插件和 buildSrc 的主源码树，以及 `providers.fileContents` 实际读取的文件。仅保存路径和内容摘要，模型发布前及语言服务读取时复查。任意直接文件读取以及其他 Gradle 版本的扩展监听仍待覆盖。Android boot classpath 按模块独立解析。

组件使用不可变摘要文件名，主 APK 仅保留清单及许可；源码包可不依赖主仓库或 AndroidIDE checkout 独立构建，并与发布 JAR 比对完整 SHA256。
归档条目时间与权限均固定。宿主正常构建不上传组件；本地安装及回归按用户授权单独执行。
## XML 格式化 native 适配

从同一固定提交保留原 XMLFormatter/XMLFormatterDocument/XMLBuilder 和 TextEdit 的完整字节，使用独立 XML 薄组件运行于 native JDK17。通过固定摘要依赖现有 tooling JAR 的原 DOM/JAXP 与共享模型，不重复携带解析器或启动原 Application；主 APK 仅保存小型 pin、GPLv3/EPL2 许可及宿主交互。

宿主在当前未保存缓冲区上执行整文件格式化，沿用私有 runner 进程组、取消/超时和文档身份校验；修改通过 Sora 的整体替换保留撤销。格式化不依赖 Gradle 模型。保留 string/item、混合文本、CDATA 与 xml:space 子树的原始内容，严格解析并核对前后结构、属性、文本、注释及声明，拒绝无效 XML、DOCTYPE/外部实体和改变数据的结果。固定四空格与属性换行策略，避免原格式化器首次/再次执行的缩进差异；完整 XML 偏好设置尚未迁移。

XML pin 同时固定自身摘要和 toolingSha256，薄组件 Manifest 声明对应依赖摘要。独立对应源码可用固定已发布 tooling JAR 编译，并执行格式化/协议测试；其依赖的 tooling 对应源码继续由既有 release 独立提供。该层仅提供 xml/metadata、xml/format、xml/shutdown，不代表完整 XMLLanguageServer、资源索引或语义补全已完成。

## Gradle 任务与变体宿主适配

任务列表和变体使用原 tooling 返回的完整任务路径、BasicAndroidVariantMetadata 和 assembleTaskName，不从显示名称猜测任务或构建 flavor。构建 APK 只提供当前已同步应用变体，库及其他任务经独立任务入口执行；普通任务无 APK 也可成功。任务参数作为单独 argv 传给项目 Wrapper，不插值到 shell。

服务在执行前校验模型配置指纹、工具身份和同步时间，并确认目标仍属于该模型。变体选择携带所有模块现有选择重新调用原 initialize；明确选择未被原服务采用时拒绝发布新模型。同步成功后一次替换项目模型和语言上下文，失败保留上次成功模型；常规重新同步沿用先前变体选择。

## 文件内与项目文本搜索

文件内匹配直接使用固定Sora EditorSearcher；宿主桥接只读取已经发布且查询选项一致的匹配快照，不修改上游源码。宿主在界面线程核对当前缓冲区后一次性应用替换，预先核对128Ki UTF16文档上限，避免上游异步replaceAll在生命周期变化时应用过期结果。保留整体撤销，不写盘。搜索UI/订阅随编辑器释放，查询与选项随文档保留。正则使用原TYPE_REGULAR_EXPRESSION及多行匹配语义，启用后禁用全字选项但保留其偏好；PatternSyntaxException清除旧搜索并显示错误，匹配发布前不允许替换。沿用原匹配器忽略零长度结果的行为，默认保持字面替换。

Android 8起可单独开启捕获组展开（使用平台命名组API）。IdeRegexReplacement只持有不可变输入、匹配区间副本和结果收据，独立线程按原Sora的find(offset)遍历重新匹配，逐项核对已发布区间，保留完整文本的前后向断言上下文。替换模板支持$0/数字组、${name}及反斜杠转义，数字引用按最长合法组号解释；可选组未匹配时为空。输出每次追加前检查文档上限，不生成超大中间结果。计算不持有Activity、编辑器或UI回调；恢复到界面线程后再核对原草稿、查询、选项、替换文本及选择位置，才一次提交并设置按实际展开长度计算的光标。文档/查询/选择变化、关闭查找或页面销毁均取消收据及轮询，后台不直接改缓冲区；单次平台匹配仍无强制中断保证。模板错误、匹配差异或超限均不产生部分编辑。

项目文本查询复用固定Sora TextUtils的字面匹配，正则使用与原EditorSearcher相同的Pattern.MULTILINE、可选CASE_INSENSITIVE和零长度跳过规则，每次请求编译一次Pattern。独立线程扫描当前项目，扫描及每次匹配前后检查取消，代次校验阻止旧请求更新界面；平台单次Matcher.find没有强制中断保证。优先使用打开文档的快照，过滤符号链接、二进制、无效UTF8及构建/依赖目录；限制文件、字节、深度及结果数，明确显示不完整结果。非法表达式清除旧结果并显示错误；匹配递归溢出按结果不完整处理。命中保存UTF16位置与完整内容摘要，CRLF内部的换行匹配位置与原Sora索引器一致；打开时再次核对实际目标缓冲区，成功后才写导航历史。项目查询不执行脚本。

项目替换复用当前搜索和捕获组规则生成不可变预览。扫描截断、预计草稿体积超限或目标发生变化时整批拒绝。确认后复查磁盘内容及文件身份，提交前复查草稿版本、已保存基线和编辑缓冲区。12 个标签之外的文件保留在审阅列表，首次进入编辑器才构建 Sora 缓冲区和逐文件撤销记录。切换文件及 Activity 重建保留本次草稿。累计草稿与延迟撤销受容量控制。

预览和应用只更新草稿。显式保存先校验所有替换目标的磁盘基线，再逐文件原子写入并回读结果。遇到后续 IO 失败，成功写入的文档更新已保存基线，其余保留草稿。保留的保存收据可由重建后的 Activity 接收。

## Git 克隆

克隆由既有IdeBuildService管理，不绑定Activity；任务页恢复状态、日志、取消及完成后的打开入口。HTTP(S)/SSH地址和项目名在入口与服务执行时校验，拒绝本地/外部helper协议、HTTP内嵌凭据、查询/片段及控制字符；SCP地址保留相对路径语义。所有用户参数经argv和两个脚本的原样$@传递，不拼接用户输入到shell源码。子进程不读取全局/系统Git配置，禁用交互认证和hooks，协议白名单为HTTP/HTTPS/SSH；SSH使用Termux密钥/known_hosts且禁用ControlMaster，子模块及LFS不自动下载。

工作区内分配隐藏.clone-UUID/repository，完成前项目列表不可见。真实Git在任务私有setsid进程组内运行，输出沿用两个2MiB日志，stdin关闭，15分钟定时终止；取消使用既有/proc身份核对后信号整个进程组。Git成功、未取消且checkout/.git/HEAD结构有效后才无覆盖移动到目标；发布与取消使用JOB_LOCK确定提交顺序。终态在进程和暂存清理之后写入。失败/取消删除自有暂存，不跟随链接；清理有节点/深度上限，失败记录保留位置并阻止覆盖任务收据，任务页或下次进入IDE在后台重试。进程中断恢复只处理记录过的暂存目录，绝不删除已发布目标；极短发布窗口若终态未落盘，目标保留且任务记为interrupted，可从打开项目进入。

HTTP(S)启动前尝试Android系统DNS，使用进程级http.curloptResolve传给native libcurl，保留原URL、Host/SNI和证书校验，不修改Termux全局resolv.conf或克隆仓库配置。映射包含实际端口及至多8个IPv4/IPv6地址；SSH别名和IPv6字面地址不改写，系统解析失败时保留native Git的原有错误报告路径。已验证设备上原生Git使用8.8.8.8/8.8.4.4配置时无法解析github.com，而系统解析可用，适配后前台服务公开HTTPS克隆成功。

## 编辑器通用设置

按固定上游EditorPreferences、editorPrefExts、CodeEditorView和IDELanguage，将字号/缩进/换行/行号/连字/放大镜/ICU/退格与五类空白显示设置适配到固定Sora。设置存放于独立termux_ide_editor偏好文件，与工具链路径及项目文档分离；对话框草稿仅确认后写入，取消或Activity销毁不写，重置按钮明确提交默认值。当前编辑器原位更新，后续编辑器从持久偏好加载，不更换Content、不添加文档撤销步骤。选区保存左右UTF16偏移，跨标签和Activity重建恢复；显式导航仍恢复单点光标。

固定Sora的indentLines中requiredSpaces=tabWidth-(spaces%tabWidth)，整齐缩进时得到tabWidth而非0，其实际路径仍插入空格。宿主只对硬Tab缩进覆盖indentLines，将所选行前导空白归一到下一Tab宽度，使用原Content批量编辑保留单步撤销；固定Sora源码及锁保持不变，接入其他语言策略时需读取同一softTabs偏好。空格缩进、行内Tab提交及反缩进继续使用原Sora。单字符退格依赖Android原生字形布局，Robolectric不用于证明该实际行为，另由设备检查。

通用设置尚不包括自定义字体/配色、自动保存、粘滞作用域，以及尚未接入的语言补全/格式化设置；不因本轮设置适配而宣称完整编辑器设置已迁移。XML定义/引用/签名/诊断仍按既有设计列为上游缺口，移除任务与产品未交付清单中将XML诊断误算移植缺口的表述。

## 已安装应用启动与任务日志导出

按固定上游LaunchAppAction/IntentUtils，使用真实已选应用变体mainArtifact.applicationId，不从namespace/源码/Manifest猜测。选择模块后显示模块、变体和应用ID，确认前重新读取带配置指纹和工具身份的模型，并核对syncedAt/模块/变体/应用ID；取消或确认前销毁页面不启动，启动不保存草稿、不构建或安装。API33起使用PackageManager的getLaunchIntentSenderForPackage，旧平台使用原生launcher Intent并核对组件包名；只增加MAIN+INFO/LAUNCHER用途的包可见性查询。不能凭应用ID判断已安装版本/签名是否匹配当前产物。

上游EditorBottomSheet/ShareableOutputFragment支持输出内容分享，宿主以系统ACTION_CREATE_DOCUMENT适配任务日志导出。任务须已结束，私有快照按旧日志→当前日志顺序合并，再统一UTF8解码以保留跨轮转段字符；附加有界任务元信息。源日志每段上限2MiB，最终快照上限4MiB+8192字节；拒绝目录/日志链接、路径越界和异常大小。快照在打开文件选择器前固定，不随当前任务变化；准备阶段Pending收据处理销毁与完成的两种顺序，销毁取消并清理未交付文件，已交付快照路径进入Bundle，在选择器期间重建可恢复。复制完成或取消仅删除私有自有快照；最多8份，24小时遗留清理不触及其他文件。输出目标由ContentResolver写入，失败可能留下部分目标文件；写入中页面销毁不保证恢复传输。

运行日志使用独立的LogSender适配：默认关闭注入，启用后为每个构建任务生成init脚本，仅给Android应用debuggable build type的RuntimeOnly加入按SHA固定、远程构建的AAR，不编辑工程源码，不影响非调试release。客户端provider自动连接com.termux，签名权限保护的显式receiver支持同进程重连；无客户端FGS或TCP监听，仅采集自身主进程logcat/threadtime。宿主每次握手校验已明确选择的debug包、唯一UID及实际Binder PID，返还独立pipe；最多4个读取器，pipe轮询有界取消，停止/死亡关闭读取器及客户端logcat。服务公开绑定但不允许任意包建立日志会话。会话限10分钟/8MiB原始字节，单行8192字节截断、缓冲2000行/256Ki字符，实时日志仅存内存；筛选/清空/停止和Activity重建保留会话，不改草稿或磁盘正文。新AAR公开交付待授权；多进程、更多AGP/flavor/API及完整上游交互仍待完成。运行日志与原构建日志导出是两条独立链路。

运行日志导出在用户点击时一次捕获不可变Snapshot（会话ID/包名/正文/筛选/连接数/丢弃数/时间），后台序列化到独立的ide-run-log-exports私有只读快照，再发起ACTION_CREATE_DOCUMENT。仅保存小路径/待写URI到Bundle，不将日志正文塞入恢复状态；选择器旋转后可继续交付同一快照，忙状态下延迟复制。取消、失败和准备阶段销毁清理自有快照；路径/链接/UTF8容量/8份配额/24小时过期边界与构建日志目录隔离。只接受content URI，防止外部返回file URI写入宿主路径；复制期间退出/进程死亡不保证恢复，目标提供器可能留下部分文件。筛选条件保留在无View/Activity引用的编辑器会话状态，不影响草稿或撤销。本轮不改LogSender AAR及任何组件pin。

## 可选自动 Java 诊断

固定上游JavaLanguageServer在内容变化/打开文件后重启AnalyzeTimer，默认400ms且JavaPreferences诊断默认开启。宿主保留菜单，新增显式开启、默认关闭的自动诊断适配：停止编辑至少2000ms后由既有1秒界面轮询调度，复用固定已发布Java组件的真实编译诊断。它仍每次建立独立编译器进程，不是原JavaLanguageServer的增量编译缓存；该差异以及输入到结果的实际耗时必须在产品/证据中明确。

IdeAutoDiagnostics只在界面线程调度和消费收据，单一后台通道执行静态Job。工作任务仅持有Application上下文和独立的路径/文本/版本快照，不持有Activity、Document、Content或界面回调；关闭协调器即清理回调，并取消/移除待运行任务。编辑、切换、失焦/暂停、重建或手动请求使代次失效；已完成但尚未消费的旧结果也不能应用。慢任务退出前不启动下一任务，失败在状态行显示且不自行循环重试；恢复活动或新编辑可重试。

同一宿主进程中的手动和自动Java/XML请求共用可取消等待的全局Semaphore，释放发生在原生进程组/RPC/任务目录清理之后。自动请求在后台任务活跃时不启动，界面轮询发现任务活跃后也会取消已有自动请求；这是轮询粒度的暂停，未声明与Gradle任务启动有原子互斥。取消仍核对原任务组身份，不触及其他进程。

收据包含全部已打开草稿的不可变文本和版本，提交时核对打开集合、活动文件及保留缓冲区；同文本撤销但版本变化也会拒绝旧结果。Native客户端继续核对项目配置、工具链、同步时间、文件及版本。当前只将属于当前文件的有效UTF16区间映射到Sora，并明确显示当前文件数量；空结果清除标注，点击状态重新走菜单检查详情。尚未加入未打开源文件的外部变更监视，也不将自动诊断本身声明为完整LSP、代码动作或XML诊断；Java自动补全交互另见下节。

自动诊断本轮验证Activity重建与正常关闭，不声明强杀宿主/整机进程死亡后的旧请求恢复。跨宿主进程的强杀重启、未打开源文件的外部变化及更大工程性能仍需后续专项验证；既有语言任务目录基线不由新协调器擅自清理。

## 可选 Java 自动补全交互

参照固定上游IDELanguage.requireAutoComplete → CommonCompletionProvider → CompletionPublisher接入Sora原EditorAutoCompletion弹窗。宿主复用已发布Java组件的真实作用域/接收者语义候选；不以关键字表替代。显式开启、默认关闭，单行插入标识符或点号后至少2秒空闲，由既有1秒轮询调度；删除、撤销重做、打开文件不触发。每次仍创建独立编译进程，尚无上游增量缓存、导入补全、片段或完整重载签名，不能声明完整Java补全已迁移。

复用自动诊断的泛型调度器和静态后台通道，长任务仅持有Application与独立源码/版本/光标快照。请求期间暂停自动诊断，仍与手动Java/XML请求共用既有可取消Semaphore；后台任务暂停为轮询粒度，不提供与Gradle启动的原子互斥。主线程接收结果后才启动短Sora发布线程，发布线程不执行native工作。Sora候选显示/键盘导航/选择沿用原实现，选择前在UI线程重检全部打开草稿/版本/缓冲区、当前文件、光标、选区及活动状态；候选只替换整个标识符，保持Content及单步撤销。范围以UTF16存储，计算不拆Unicode代理对，补全名和大小有界校验。

编辑、光标移动/选区、切换、失焦、更多菜单、手动语言请求、暂停和重建清除候选并取消旧请求；IME组合输入尚未结束时不捕获请求。重建保留草稿，不自动重放补全请求，须再次输入。失败显示状态且不自行循环重试，下一次输入可重试。Native请求前后仍核对模型/配置/工具链身份；弹窗显示后的外部配置及未打开源文件变化尚无完整监视。XML自动交互仍待迁移。

## 可选 XML 自动补全交互

沿用固定上游 XML 补全和 Sora 弹窗，复用 Manifest 与布局的 SDK 资源和控件模型。自动补全独立于 Java 设置，默认关闭，至少 2 秒空闲。属性分隔符、引号、资源前缀和 flags 分隔符也可触发请求，原 DOM 和 AAPT 模型负责判断上下文。XML v11 为 Android 和 `res-auto` 属性提供缺失声明，并保留作用域中的已有绑定。按包 URI 补全、其他 schema 及完整 XMLLanguageServer 继续适配。

Java 和 XML 复用自动请求状态机、全草稿与光标收据、后台单通道及可取消信号量。任务仅持有 Application 和不可变快照。宿主按 XML 候选验证替换区间、UTF16、输入前缀和容量，对协商后的 Android 或 `res-auto` 声明校验前缀和插入点。手动与自动补全共用 Sora 批量编辑，属性替换和声明可一并撤销。Java 沿用标识符区间和命名规则。

资源库存警告或500项截断在状态行显示“可能不完整”，点按才打开有界原因对话框，同时清理候选；对话框随Activity销毁关闭。自动请求不主动弹出警告或保存文件。候选发布及选中再次校验当前文件、全部草稿/版本/保留Content、打开集合和折叠光标；切换、编辑、暂停、重建和手动操作仍使旧工作失效。两类自动补全都优先于自动Java诊断；Gradle暂停仍按轮询粒度，不声明启动原子互斥。无增量缓存、物理旋转/进程死亡或完整外部变化监视承诺。

设备回归发现固定Sora在宽编辑区、长行水平滚动且光标靠右时，其跟随光标窗口被裁成零宽。宿主在右侧剩余空间不足以显示原推荐窗口宽度时，使用Sora现有FULL_WIDTH_ALWAYS居中模式，其他位置保留AUTO，不更改固定源码。另一个实际问题是资源源路径较长导致默认说明多行，实际候选行高超过窗口假设的45dp。IdeCompletionAdapter委托原DefaultCompletionItemAdapter创建布局/主题/图标和选中态，将标题/说明限制为单行省略，完整内容保留为辅助描述；按实际主题的单行模板测量并兼顾字体缩放，窗口估算和实际行高使用同一值。真实长行与长路径、常规/2倍字体测量验证均保留原断言。


## 手动 Java 重载签名

参照固定上游 SignatureProvider/FindInvocationAt/ScopeHelper，使用原javac的lexer、attributed AST、可访问性与asMemberOf，枚举方法、new/this/super构造器和静态导入重载。词法成员名遮蔽外层类和静态导入，静态上下文不引入实例方法，支持泛型接收者与方法界限、继承、外层作用域及数组clone合成符号回退。已绑定签名优先；调用区间存在编译错误或歧义时不标为已解析。

参数索引以token及AST参数区间定位，排除嵌套调用、字符串/文本块、注释、泛型、数组和lambda内部逗号；varargs钳制到最后参数，无对应参数返回-1。响应至多256个重载、标签8192字符，超限失败；宿主校验参数范围并使用本地化的已解析标记和1基参数序号。组件元数据signatureHelp=overloads-v1；固定v2的SHA预编译JAR，组件编译/测试/源码复现仅在6022。仍由菜单手动触发，无签名文档、依赖源码参数名补充或原自动签名窗口；JavaLanguageServer其余范围继续待迁移。


## 自动补全的删除更新

参照固定Sora ce8de8e的EditorAutoCompletion.onContentChange，Java/XML弹窗已经显示时，同一行删除一列会关闭旧候选并重新请求真实native语义结果。保留宿主2秒空闲/1秒轮询、全打开草稿/版本/缓冲区与光标收据、共享后台通道及可取消进程组；不会以旧结果本地过滤代替重新查询。连续退格仅在首次可见弹窗启动的删除刷新尚为WAITING/WORKING时延续，取消旧代次并重新计时；空结果或失败之后不因后续普通删除持续请求。

Sora自身ContentChangeEvent监听器可能先隐藏或重启候选线程，宿主因此在IdeCodeEditor.afterDelete调用super之前捕获弹窗可见状态，仅在该次删除回调期间暴露，finally恢复。未修改固定Sora源码。撤销/重做、补全插入、IME组合中的删除、多列/跨行删除、setText及没有可见或待刷新候选的普通删除均不启动删除查询；移动光标/选择、切换/菜单/失焦/暂停/重建沿用原取消路径。插入的IME调度保持原行为，native捕获仍等待组合结束。


本轮设备原始Java策略在普通complete调用的90秒RPC上限内未返回，保留TimeoutException调用栈后，将同一现有JAR的Java短进程也设为TieredStopAtLevel=1，与XML短进程一致。仍为每请求一个JVM、Xmx512MiB，metadata20秒、语言90秒和界面等待上限不变；生产Gradle JVM参数未变。宿主直接将无message的TimeoutException显示为本地化“操作响应超时”，避免误报文件读写失败。没有修改独立组件或协议。

## Java 导入补全

参照固定77ee1a3的ImportCompletionProvider/ClassNamesCompletionProvider，以javac实际源码声明及file manager的依赖/平台类库存补全import中的包、类型、成员类型及可访问静态成员。其他打开文件的未保存声明参与库存；静态重载按导入名字去重。普通标识符前缀至少2个code point时增加未导入顶层类型，不自动导入静态方法或嵌套类型。

候选可带单条importEdit，元数据completion=imports-v1。显式导入、同包类型、局部/成员类型及类型形参冲突不重绑；无歧义通配导入不重复，竞争通配导入通过显式导入消歧。保留普通许可证头、类JavaDoc、package注解及CRLF；Unicode escape形式的import标识符不拼接。库存最多100000类型、候选最多1000项，超限明确失败。

手动/自动补全都验证全部打开草稿、版本、Content、集合及光标；宿主额外校验import限定名、单条语句文本、位置和容量，按UTF16/code point边界替换。在同一次Content batch内先替换标识符，再插入header import并恢复光标，作为一次撤销/重做，不写盘。独立组件及源码复现仅在6022构建，宿主只消费固定SHA预编译JAR；v3三个资产经明确授权公开发布，匿名HTTPS大小/摘要一致，设备移走私有副本后正常下载及摘要核对也通过。

## 诊断添加缺失导入

参照固定AddImportAction/DiagnosticCode，在检查Java诊断的当前文件未解析标识符上提供“跳转到问题/添加缺失导入”。只接受ERROR及compiler.err.cant.resolve.location，并要求诊断区间覆盖完整、至少2个code point的Java标识符；其他诊断继续跳转。范围不匹配、Unicode escape或其他文件不创建修复目标。两字符限制来自已发布imports-v1库存策略；不把单字符类型或方法导入计作已支持。

选择添加导入后复用已发布Java v3的complete协议，以完整标识符末尾为查询位置；只保留名字完全相同且携带已验证importEdit的类型，不把前缀更长的类型或无需导入的作用域项作为修复。所有候选均先由用户选择，没有类型候选时提示无结果。沿用真实模块、全部未保存草稿、组件/模型身份、20/90秒上限及可取消私有进程组，没有新组件载荷。

诊断显示和修复应用都核对全部打开草稿、版本、Content和打开集合；修复请求及选择还核对原选区。只插入header import，不替换问题标识符，恢复原选区指向的文本，保留一次撤销/重做。页面销毁关闭操作/候选弹窗并取消请求；不自动保存文件，不提供整理导入、批量修复或完整代码动作框架。

## Java 自动参数提示

参照固定IDEEditor.checkForSignatureHelp、SignatureHelpWindow/BaseEditorWindow，加入独立且默认关闭的参数提示偏好。输入长度1–2的单行文本且首字符为(或,时启动；会话内单行1–2字符的参数插入/删除重新去抖，其他输入、批量修改、撤销重做及语义编辑取消会话。仍等待至少2秒和原1秒轮询，使用现有Java v3的overloads-v1协议；原生编译器识别调用、重载及当前参数，宿主不解析逗号推断参数。

IdeSignatureSnapshot捕获全部打开草稿/版本/集合及折叠UTF16光标；后台只持有应用Context和不可变快照。Java/XML补全优先，签名随后，自动诊断等待补全/签名请求结束；沿用共享后台通道、原生请求信号量和可取消私有进程组。参数提示结果再次核对快照/光标；输入法组合未结束不发请求。补全候选可见时暂不显示签名，保留仍匹配的结果供候选关闭后展示。保持metadata20秒、语言90秒和每请求一个JVM，没有增量语言进程/文档缓存或响应时间保证。

使用固定Sora的EditorPopupWindow适配原签名窗口，非焦点、可滚动，尺寸不超过编辑区宽度及200dp/编辑区高度三分之一，优先位于光标上方。显示全部有界重载、已解析标记和1基参数序号；按原生参数文本边界加粗着色，不按泛型内逗号切割，零参数不高亮。至多256重载/参数，标签8192字符、总展示64KiB，非法或超限响应显示失败。窗口不改草稿、光标或撤销历史。

当前文件变化、手动移动光标/选区、失焦、实际用户滚动、菜单/其他任务、切换文件、暂停或销毁取消请求并隐藏窗口。固定Sora在尺寸调整中也用USER_DRAG报告scrollBy（可为零位移），因此排除编辑区尺寸事务与零位移，避免状态行布局误取消签名。空签名结果结束会话，不循环启动进程；失败等待下一次编辑。重建保留草稿/撤销，不重放自动请求。签名文档、依赖源码参数名及完整原语言接口仍未接入。

同时按固定JavaLanguage/CommonSymbolPairs注册每编辑器独立的Java括号/尖括号和引号配对；固定Sora的裸括号对因空shouldReplace钩子不执行，宿主提供显式替换钩子，第三方源码不修改。commitText事务包含配对插入与最终光标回移，后者不会误取消该次签名触发。其他文件类型保留原输入行为；没有据此声明Tree-sitter语言分析/完整缩进或语法感知配对已迁移。

## 整理与移除未使用的 Java 导入

按固定OrganizeImportsAction/RemoveUnusedImportsAction分别暴露两个操作：sort-imports使用原ImportOrderer的Google排序/静态导入分组，remove-unused-imports使用原RemoveUnusedImports的javac AST名称及JavaDoc引用扫描。不是类型绑定分析：变量引用同名也可能保留导入；原算法保留星号/JavaDoc引用，移除当前包/java.lang显式导入。没有补充绑定消歧或批量添加缺失导入；排序不负责未使用判断，允许原算法合并重复导入。语法错误或非连续导入分组按各自上游算法处理。

组件metadata importActions=google-v1，沿用原格式化的128Ki UTF16上限、文件/版本/项目收据和20/90秒RPC，无需Gradle同步、平台或依赖类路径；只处理传入草稿，不写盘。两个原算法和许可证保持固定源码，组件及对应源码复现只在6022完成。

宿主先显示原文/修改后预览，取消或重建不应用；确认及排队编辑执行前重检全部打开草稿/版本/缓冲区/集合。只替换共同前后缀之间的最小区间，不拆代理对或CRLF，保持Content和一次撤销/重做。区间外光标/选区按长度差映射；区间内位置相对钳制，未宣称能恢复重排后导入的符号位置。预览扩展到整行方便审阅，最大仍受编辑器容量约束。默认操作仅修改缓冲区，必须显式保存才写入文件。
