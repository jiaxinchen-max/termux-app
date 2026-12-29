# 任务

- [x] 1. 核对发布 Zink 的精确源码、普通及同引擎扩展视图、Vortek 版本上报和两个 XServer 的失败日志，建立诊断与规划。
- [x] 2. 用户确认本次 proposal/design/specs/tasks 及原生、客户端配方影响范围。
- [x] 3. 保存涉及文件的当前基线，实现真实版本协商和 ICD interface 5 契约，增加行为级故障测试。
- [x] 4. 在编译机固定源码构建 Vortek r2 与 Zink 24.1.7 候选，审计 ABI、依赖、清单和许可证；不发布。
- [x] 5. 统一后端对应的 Zink 候选、默认值、正常菜单保存校验、依赖解析和三种 Wine 的启动绑定；不兼容旧数据。候选索引与发布补丁已准备并参与测试，正式索引须在发布授权及公开下载核验后应用。
- [x] 6. 修复上下文、renderer 和版本错误分类，覆盖 glxinfo 零退出但创建失败的测试，验证环境隔离与临时文件清理。
- [x] 7. 运行聚焦测试及直接代码审查，本地构建 Android native/APK，校验签名、载荷和无 testOnly，记录 strict gate 不可用。候选阶段使用单独索引；发布授权后已同步组件库及正式APK索引，不代表设备游戏验收通过。
- [x] 8. 获得候选安装所需授权后，先验证 glibc Wine 10 在两个 XServer 的实际 GLX、游戏画面、退出与再次启动，恢复临时配置。
- [ ] 9. glibc 通过后验证 PRoot Wine、ARM64 Hangover，并回归 Turnip 两个版本；按实际设备分别报告已验与未验范围。
- [ ] 10. 用户验收后更新产品文档并进行一致性审查；Git 操作、候选发布和归档遵循各自明确授权。

小米11本轮结果：用户已安装并授权验证。第8项已执行两套XServer尝试，但均因GLX探针段错误失败，故不标完成；Vulkan设备/内存提交探针通过。原配置已恢复，新组件保留。第9项按glibc验收前置条件未执行。证据：`.harness/runs/fix-vortek-zink-initialization/verification-evidence.json` 的 device 字段及任务目录 device-mi11 原始文件。

2026-12-29 原生采栈：三次 GLX SIGSEGV 的符号/寄存器/指令及函数查询确认 `vkCreateXcbSurfaceKHR` 为空，Vortek 缺少 XCB WSI。诊断完成，业务修复尚待规划确认，第8/9项仍未完成。证据：`.harness/runs/fix-vortek-zink-initialization/native-backtrace-findings.md`。

## 已批准的 XCB 修复任务（2026-12-29）
- [x] 11. 记录用户“批准修复方案”及 XCB 作用域，保存实施前文件基线。
- [x] 12. 实现客户端 XCB WSI、真实呈现能力查询和派发；修复 broker 扩展消费与枚举容量。
- [x] 13. 扩展启动探针以实际验证 XCB 交换链，覆盖缺入口、连接及队列失败、枚举容量和清理。
- [x] 14. 在指定编译机构建 r3 候选，完成行为测试、依赖审计及本地 Android 原生编译，自审并记录结果；不发布、不推送。
- [x] 15. 候选获准安装后先验收 glibc 两套 XServer 的 GLX 与游戏；通过后才继续其他环境。

2026-12-29 XCB修复：第12–14项完成。5项C行为契约、12项Vortek脚本、13项Zink脚本、19项Java测试通过；真实候选客户端入口派发检查通过；指定编译机r3候选与本地Android原生库构建通过。正式索引保持r2，新APK未构建安装，故第8/9/15项不得标完成。证据：运行目录xcb-verification-evidence.json。

- [x] 16. 根据用户“发布组件，构建新 APK”授权发布 r3，核验匿名下载；原子更新组件库两份目录并同步 APK 正式索引；本地构建、校验签名/原生 Build ID/载荷及无 testOnly，放入 apk-download 并完整下载验证交付链接。

2026-12-29 r3发布交付：组件库提交727b35562224ae65d4e39ae9d0b2790f7402826c；APK为57173397字节，SHA256 3067224beebcbf49d21d1a6fca37b9a7f7a03b3e9825361b63c3a995cc7b58d9。正式索引下19项Java测试再次通过；APK条目与上一版无缺失或新增，签名、zipalign、新原生Build ID和公开完整下载通过。未替用户安装，不声称真机GLX和游戏通过，第8/9/15项仍未完成。证据：运行目录xcb-publication-evidence.json。

2026-12-29 r3真机复验：第8/15项已执行但游戏验收未通过，保持未完成。正常配置的两个后端均因glibc探针未指定DISPLAY失败；只添加临时DISPLAY=:0后，两后端均创建硬件GLX上下文，原空XCB入口崩溃未复现。libxserver实际呈现返回-95，内置后端持续断连重绑且最终被系统低内存杀进程。还确认单帧探针可在后台呈现被拒时误报OK。本轮配置逐字节恢复，新r3组件保留；未继续第9项，未改业务代码、提交推送或归档。证据：运行目录xcb-device-verification-evidence.json。

## 已授权的呈现继续修复任务（2026-12-29）
- [x] 17. 根据用户“继续排查修复问题”记录四项继续修复范围、风险与回滚，保存当前基线；真机独立确认ashmem大小契约并核对Glamor类型限制。
- [x] 18. 修复glibc探针DISPLAY、GPU目标FBO检查及Android共享内存边界校验，补充准确失败阶段诊断。
- [x] 19. 探针增加最后呈现错误消费及X窗口像素核对，新增覆盖四类故障的行为回归。
- [x] 20. 完成聚焦测试、指定编译机候选及本地原生编译，直接代码审查并记录结果；不发布、不安装、不推送。
- [x] 21. 新候选获准安装后继续第8/15项glibc两后端真实游戏验证，配置重新备份并恢复；通过后再执行第9项。

2026-12-29 呈现继续修复：第18–20项完成。小米11独立探针确认ashmem的fstat为0而ASharedMemory_getSize返回1050008；修复DISPLAY、DRM根窗口FBO判断和共享内存长度/偏移校验。呈现确认消费最后异步错误，并读回XCB/Xlib像素验证。37项Python测试、4项C测试及同组UBSan检查通过；本地Android ARM64原生库及指定编译机Android/GLIBC候选编译通过。候选未封装发布，新APK未构建安装，正式索引未变；第8/9/15/21项仍待真实游戏验收。证据：运行目录presentation-verification-evidence.json。

- [x] 22. 根据本轮“发布组件，构建新 APK”授权，以Vortek r4、libxserver r12、termux-render 0.2.2独立发布本轮呈现修复，核验完整匿名下载，同步两份组件库目录和APK索引；本地构建并校验APK后交付真实下载链接。用户自行安装，游戏验收待后续执行。

2026-12-29 呈现修复发布交付：Vortek r4、libxserver r12、termux-render 0.2.2已独立发布，所有附件匿名完整下载通过。组件库两份目录提交feffc2a520674b47a2aea01287d5a0291de26642，APK正式索引同步；74项Python、19项Java及60项桌面恢复前置检查、外置XServer脚本和本地原生/APK构建通过。APK 57173418字节，SHA256 52c9ba8cab22802cef421b18a9a36f3f5afe792aed3f01bd7d935b5b07ddeb26；签名、无testOnly、原生Build ID、载荷和真实公开链接完整下载通过。额外桌面总脚本因夹具缺少私有python/音频服务依赖失败，未记通过；原日志保留。用户自行安装，真实游戏验收第8/9/15/21项仍待执行，App未提交推送。证据：presentation-publication-evidence.json。

2026-12-29 r4小米11实机验证：第8/15/21项完成，精确恢复本轮8项配置备份。glibc Wine10+Vortek r4+Zink24.1.7+DXVK verteck1.10.3在内置和libxserver r12均通过硬件GLX、实际古剑奇谭二开场房间画面、UI退出和再次启动；木地板与人物纹理可见，未见本次观察区域黑地板。ARM64 Hangover11.16在外置后端同样进入三维房间，确认无外层Box64，所加载d3d9与选定补丁组件哈希一致。普通PRoot Wine10+Box64仅完成GLX、呈现探针、Wine文件管理器和退出；真实游戏未验。Turnip v6.6+Zink27+DXVK GPLAsync2.7.1-1显示动态片头，v6.5同组合GLX成功但DXVK报告shaderInt64缺失/No adapters found，游戏未启动；无前后对照，不归因为本次修复。第9项维持未完成，不能将上述范围记为全环境/全设备游戏通过。外置r11无该设置页更新入口，本轮通过APK同源安装器更新至r12，不宣称UI升级通过。另记录程序库移除遗留profile问题，已清除本轮生成文件，未改业务代码。9个任务均经UI退出，App无残留进程、设备已熄屏；新r4/r12组件保留。悬浮键盘位置按观察拖回，但原偏好文件未备份，不声称该文件逐字节恢复。未提交推送、未归档，用户验收/产品一致性仍Pending。证据：运行目录presentation-device-verification-evidence.json、presentation-device-review-findings.yaml。
