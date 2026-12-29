# 呈现继续修复：源码与原生候选通过，真机游戏待复验

本轮定位并修复四处问题，聚焦测试和原生候选编译通过。新组件尚未封装发布、新APK尚未构建安装，不能据此声明小米11游戏已恢复。

| 问题 | 原因与修复 |
| --- | --- |
| glibc启动探针连接XServer失败 | 探针没有DISPLAY；现在与GLX/Wine统一显式指定`:0`。 |
| 内置XServer反复断连 | 小米11实测：申请1,050,008字节共享内存，fstat为0，Android共享内存API返回1,050,008。旧校验误拒绝有效共享内存；现改用平台API，保留精确长度、偏移和范围校验。 |
| libxserver呈现被拒绝`-95` | 原检查函数只接受普通纹理，误拒绝带FBO的DRM根窗口；改为检查实际FBO，保留GPU导入/复制并补充有界分阶段错误日志。 |
| 单帧探针误报成功 | 最后一帧后通过同交换链Acquire消费异步错误、等待Fence，并读取真实XCB/Xlib窗口像素核对颜色后才报告成功。 |

37项Python聚焦测试、4项C行为测试及同组UBSan检查通过，涵盖DISPLAY缺失与冲突、DRM目标、无FBO、导入失败、共享内存长度/偏移异常、最后一帧拒绝、同步超时、黑屏、颜色错位及资源清理。本地Android ARM64原生库编译通过；指定编译机的Android Xlorie与GLIBC探针候选编译通过，架构和依赖核验通过，探针最高GLIBC要求仍为2.34。

本轮手机只运行了独立共享内存诊断，临时程序已删除，没有修改App配置或安装新APK。组件候选是未发布的独立二进制，现有组件库、APK索引未更新。代码未暂存、提交或推送，保留既有未提交修改。没有新增旧数据兼容、虚报特性或软件回退。

下一步需要封装发布新组件并构建APK，安装后先验收glibc Wine10在两个XServer的真实游戏画面、退出和重新启动；通过后再测PRoot/Hangover。Mali未验证。Harness脚本和OpenSpec CLI缺失，strict gate未执行；产品文档一致性与用户验收保持Pending。

证据：presentation-verification-evidence.json、presentation-review-findings.yaml。

---

# 共用 Vortek/Zink 初始化发布交付与真机验证（未通过）

用户“发布组件编译apk给我”已授权本轮组件发布、组件库索引同步和本地 APK 构建交付。两个组件已发布至 https://github.com/jiaxinchen-max/termux-app-packages/releases/tag/wine-vortek-zink-20261228-r1；所有发布资产均通过匿名完整下载大小/SHA256校验。GitHub草稿曾返回untagged临时URL，首次校验捕获404后刷新正式release资产地址并完整验证，未把临时地址写入APK索引。

Vortek r2实现loader interface 5协商与物理设备函数查询；全局查询延后broker初始化，实例及设备版本取真实能力上限。Vortek采用固定Mesa24.1.7和子进程lazy descriptor，Turnip继续原Zink27。菜单、草稿、保存校验、依赖和PRoot绑定遵循同一组合，不兼容旧数据。GLX零退出但无上下文分类为上下文创建失败；探针增加终止信号清理；Zink与DXVK分别使用自身引擎视图。

组件在指定编译机独立Debian13交叉根构建。Vortek归档128992字节，SHA256为64e7234a3b22cf191b320a7f47812b342af04349cbbf3461e25c92ea88156bf1；Zink归档5517576字节，SHA256为3aeada9761ca46c00d1172ffaaad60b09fdaf05ad26882c8e5c4ad3df24f4a1c。ARM64、GLIBC依赖闭包、清单与许可证审计通过，最高GLIBC要求分别2.34/2.38。旧r1归档未覆盖。

组件库catalog-v1.json与repository/index-v1.json已同步，提交为98cc14d32bc50f2f7de6197cf34bc8d77f829e74，只替换本次Vortek/Zink条目并保留其余既有远端条目。App正式源码索引已应用82项候选目录，APK改回直接读取正式源码资产，不再替换成任务目录索引。

此前113项Java/UI聚焦测试、13项Zink、12项Vortek脚本测试及2项原生契约测试通过。本轮正式索引另复跑19项相关测试，零失败、零跳过。本地assembleDebug成功。Native启动集成通过；RootFS集成首次未通过、带trace重跑通过，两轮证据保留。Harness bootstrap/verify.sh及OpenSpec CLI缺失，不能声明strict gate通过。

最终APK：66066663字节，SHA256为0acda288dd768e9533bbfbcb1ecdf9f24d75abd3d39d7cdb35b6cd714c7636bc。签名证书与前版相同，对齐、ZIP完整性、无testOnly、arm64 ABI、当前脚本及新native Build ID核验通过。它与发布前候选APK字节相同（正式索引与已验证候选索引一致，Gradle确认增量输入未变）。实际产物通过intermediates/apk元数据定位，未使用outputs中的旧APK。

交付文件：/home/user/workspace/artifacts/apk-download/termux-app-vortek-zink-r2-20261228-arm64.apk。平台链接：https://de.shopee.io/api/platform/file/v1/objects/skynet-platform/7a798abcc4ab48f482e3d53361097f7c.apk，已匿名完整下载验证HTTP200、APK媒体类型、ZIP头、字节数及SHA256。产物位于apk-download目录。

主仓库HEAD保持31965649c1374ad85d874985b6b6cf322b678813，未暂存、提交或推送App代码；原有修改及dirty子模块保留。本轮用户已安装并授权小米11验证，APK散列确认一致；通过App正常入口安装了r2与专用Zink24.1.7。glibc在两套XServer均于GLX探针段错误退出，真实游戏未执行；PRoot/Hangover、Turnip回归和Mali未验。临时配置已恢复，新组件保留。产品文档及一致性Pending，未归档。

## 本轮真机证据

设备为小米11 M2102K1C / Android14 / Adreno660。App界面下载、校验、安装及选择Vortek r2、专用Zink24.1.7成功，实际安装库散列与发布候选一致。固定glibc Wine10 + DXVK verteck1.10.3。外置libxserver任务launch-893c7dc0-997f-4dc9-9be4-0b62e78ee189耗时4249ms；内置任务launch-9f89a5d0-b023-47e5-bb0a-590348283291耗时4996ms，均FAILED / zink_context_probe_failed。两轮均通过Vulkan设备/内存提交探针，能力视图为Vulkan1.1.128，随后glxinfo报告have_EXT_custom_border_color缺失警告并Segmentation fault，未创建有效OpenGL上下文且未执行Wine游戏。警告与崩溃的因果关系尚未建立，不能归咎于设备缺失此扩展；下一步需要原生崩溃调用栈。Android crash buffer无对应本轮GLIBC探针栈。

原始日志、冻结launchspec、终态properties、安装/菜单截图及清理核验均保存在task-state/fix-vortek-zink-initialization/device-mi11。原glibc配置及last-success逐字节恢复，PRoot配置未改，两套设置键值一致，XServer恢复libxserver，页面模式恢复Proot；临时探针文件和本次启动PID已退出，日志采集停止，新组件保留。主App业务代码、本轮Git提交与发布资产未变更。产品验收未通过，不归档。

## 2026-12-29 原生采栈补充

用户授权“抓取原生崩溃栈继续定位”后，使用手机已有 GDB，三次截获 GLX 探针 SIGSEGV。相同 Build ID 符号确认 `zink_kopper_displaytarget_create` 的 `vkCreateXcbSurfaceKHR` 分发为空：`PC=0`、`blr x4` 且 `x4=0`，入参为 XCB surface；直接查询 ICD 的 XCB 两个入口均为空、Xlib 创建入口非空。直接故障为缺少 XCB WSI，不能再将本次崩溃归因于 custom_border_color 警告。详见 `native-backtrace-findings.md` 和 `verification-evidence.json.nativeBacktrace`。手机临时包装器、配置和进程已清理恢复；屏幕回到 Dozing。未修改业务代码、未提交推送、未发布。建议补齐真实 XCB WSI 与 broker 扩展消费，先完成规划确认；游戏验收仍失败，产品一致性仍 Pending。

## 2026-12-29 已批准的XCB修复
已实现客户端XCB WSI与真实呈现查询、broker扩展消费及容量安全枚举，启动前探针增加实际XCB交换链及部分失败清理。49项聚焦测试通过，真实客户端入口派发、r3组件审计、本地Android原生构建通过。未发布新组件、未构建安装新APK，未修改手机，本轮不声称真机GLX或游戏通过。正式索引仍为已发布r2，候选覆盖层及补丁保存在task-state/xcb-repair。

## r3组件发布与本地APK交付
用户明确授权后，r3已发布至 wine-vortek-xcb-20261229-r1；所有发布附件均通过匿名完整下载校验。组件库两份目录在提交727b35562224ae65d4e39ae9d0b2790f7402826c原子同步，APK内置索引一致，其他组件条目不变。本地构建成功，19项正式索引测试通过；新APK签名与前版一致、无testOnly，打包的是本次新broker。产物位于artifacts/apk-download/termux-app-vortek-xcb-r3-20261229-arm64.apk，57173397字节，公开下载链接已验证。未安装手机，真实GLX及游戏验收继续待用户安装后执行。App仓库未提交推送，dirty子模块保留；Harness严格门禁仍不可用。

## r3本轮真机验证

结论：游戏验收未通过。新APK安装正确，原先GLX空XCB入口崩溃没有在补全显示地址的诊断配置中复现，两套XServer均创建了Zink/Vortek硬件GLX上下文；实际游戏显示仍失败。

设备：小米11系列 M2102K1C，Android 14，Adreno 660。已安装APK的SHA256与交付文件完全一致。通过App界面完成Vortek r3网络下载、校验、安装、选择及正常参数保存；载荷SHA256SUMS全部通过。使用glibc Wine10、专用Zink24.1.7、DXVK verteck1.10.3。

| 条件 | libxserver | 内置 Termux-X11 |
| --- | --- | --- |
| 原正常配置 | 探针XCB connection failed | 探针XCB connection failed |
| 临时profile加DISPLAY=:0 | XCB调用完成，GLX 3.1 Mesa24.1.7 | XCB调用完成，GLX 3.1 Mesa24.1.7 |
| 实际游戏画面 | 黑屏，呈现返回-95 | 等待首帧，断连/Surface重复重绑 |
| 最终状态 | 经App菜单退出，CANCELLED | 系统低内存杀进程，host_process_lost |

## 已确认问题

1. glibc的native_probe_vortek没有指定DISPLAY；后续GLX和Wine调用都显式指定了:0。只添加临时profile环境变量后，两个后端都完成XCB调用并创建GLX上下文，确认首个启动阻断是显示地址缺失。
2. libxserver的VortekSwapchain先对探针窗口2097152、后对游戏窗口8388707记录present rejected: status=-95 result=-4。-95是操作不支持。尚未确认GPU上传路径中的具体拒绝分支，不能宣称GPU缺少某项Vulkan特性。
3. 内置后端持续断连与Surface重绑，始终没有首帧。10:53:11.583系统lowmemorykiller明确杀死com.termux，原因为system processes are being throttled。Surface循环与内存压力之间的完整因果仍待诊断。
4. 单帧探针会误报：libxserver探针输出VORTEK_XCB_PRESENT_OK frames=1，但同一窗口在后台呈现被拒绝。服务端把异步呈现错误留到下次Acquire返回，单帧无法消费该错误。标记和初始化首帧时间均不能替代真实游戏画面验收。

## 恢复与边界

本轮只验证和诊断，没有修改业务代码、提交推送或重新发布。当前手机profile、last-success、XServer选择及相关设置均使用本轮开始前备份逐字节恢复；移除临时DISPLAY，保留新装r3组件。测试进程已退出，App停止，屏幕恢复关闭。PRoot/Hangover及Turnip回归因glibc游戏验收未通过而未执行。

## 建议后续修复范围

先补齐glibc探针的DISPLAY，修复单帧成功判定，再分别定位libxserver的GPU上传拒绝与内置后端重连循环；保持真实特性校验，不添加软件回退。先完成glibc两后端真实游戏显示、退出与再启动，再继续其他环境。


完整证据：xcb-device-verification-evidence.json及task-state/fix-vortek-zink-initialization/xcb-repair/device-mi11。

## 呈现修复发布与APK交付
Vortek r4、libxserver r12和termux-render 0.2.2已在明确授权下发布；原发布归档未覆盖。附件、两份线上目录和APK正式索引均核验。本地APK签名与前版一致，无testOnly，实际打包新共享内存修复原生库；未增删APK条目。交付：https://de.shopee.io/api/platform/file/v1/objects/skynet-platform/9be7d31545084b189e73a49ac5d240c4.apk，57173418字节，SHA256 52c9ba8cab22802cef421b18a9a36f3f5afe792aed3f01bd7d935b5b07ddeb26。74项Python、19项Java、60项桌面恢复前置检查及外置XServer脚本通过。额外桌面总脚本的音频夹具缺失导致失败，不声明其通过；原日志保留。本轮未安装手机、未验收游戏、未提交推送App代码。产品一致性与严格门禁状态保持原样。

2026-12-29 r4真机验证已结束：glibc两套XServer真实三维场景及退出重启通过；Hangover外置后端真实房间通过；普通PRoot Wine仅验GLX和Wine文件管理器。Turnip v6.6动态片头通过，v6.5被DXVK的shaderInt64需求拦截，不能写为全部组合通过。8项配置备份精确恢复、临时新建容器和profile清理、设备退出熄屏。两项UI维护问题已记录，未修业务代码，未提交推送/归档。详见presentation-device-verification-evidence.json与presentation-device-review-findings.yaml。

## 2026-12-29 用户授权代码提交推送
用户“推送代码”已明确授权将libxserver对齐、Vortek呈现优化与共用初始化修复提交推送至master-x11-submodule-tmp。已完成当前资源与验收APK比对、原生库散列核验和提交前直接自审；已知两项UI问题、矩阵限制及严格门禁缺失保持公开记录。子模块按既有指示不提交推送，历史原始证据与缓存保留本地。提交和远端最终核验结果另记于task-state/push-vortek-libxserver-20261229/push-result.json，未完成前不宣称推送成功。
