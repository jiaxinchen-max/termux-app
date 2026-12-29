# 实施与验证记录

日期：2026-12-29。代码已经实施，独立组件远端完整构建和配套候选APK本地构建已完成；组件发布与公开下载校验已完成，真实App整体验收未完成。本文件记录实测边界，不表示正式发布就绪。

## 已实现行为

- 工具使用原生X11完整根画面按需离屏取帧，像素与根尺寸/几何代次同一次返回；不依赖Android宿主Surface，不主动展开程序面板，不叠加renderer光标层。
- 最终JPEG再降采样后仍按最终宽高进行像素中心到X11根绝对坐标换算，越界拒绝；返回根尺寸、代次和映射后的输入坐标。
- 宿主可见性、布局、平移、焦点、Surface及合成hover进入/离开与实际人工X11输入分离；源分辨率、运行、连接或人工输入变化使旧帧失效。保留每帧一次输入与权限/模式审批。
- 点击/双击/按键/触摸/拖动按实际上一片段发送完成安排下一间隔，卡顿后不集中追赶按下/抬起；报告排队、开始、结束和步骤发送时间。
- 未发送拒绝尽可能附带新图；JS不再丢弃拒绝结果中的图片。已发送后的观察失败保留动作状态，不自动重放。
- 两种当前后端源码及桥协议使用v3，新候选包脚本标记r13/termux-render0.3.0；无旧协议或旧数据迁移。

## 已通过验证

| 范围 | 实际结果 | 边界 |
| --- | --- | --- |
| 聚焦Java | 22项通过 | 输入映射/时序6、观察4、输入释放3、根帧守卫4、Agent工具5；JVM/Robolectric隔离测试 |
| Node工具适配 | 4项通过 | 拒绝恢复图、真实动作状态、图片校验及schema |
| 原生host协议/FD/生命周期/同步 | 通过 | 包含v2拒绝、v3布局、几何seqlock/代次及快照完成屏障；不替代Android运行 |
| 模拟器原生EGL | 1项通过，内部覆盖多个场景 | 直接提取生产shader/draw/readback函数，以隔离EGL和缓冲区验证RGB/BGRA、stride、方向、降采样、新像素及清理；未运行完整App/JNI事件链路 |
| libxserver Python | 6项中5通过，1因host EGL架构缺失跳过 | 跳过项已另在Android模拟器隔离执行通过 |
| Vortek运行脚本 | 13项通过 | 当前v3 marker和现有环境启动守卫 |
| App本地构建 | 最终ARM64 debug APK构建成功 | 签名校验通过，无testOnly；文件名虽含universal，实际只含arm64-v8a；未安装 |
| termux-render | ARM64库和C/C++样例完整编译链接通过 | 只含桥库及样例，不是整个独立Xorg组件 |
| 独立后端 | 固定r9源码校验、fuzz=0补丁应用、远端完整配置/编译/链接及候选包校验通过 | 7013恢复后在独立任务目录完成；不是设备运行验证 |
| 差异检查 | git diff --check通过 | 没有提交、推送或修改既有脏子模块 |

APK构建在本地进行，独立组件最新完整构建在7013编译机进行。磁盘不足时使用task专属/dev/termux-agent-build-root-tools保存APK的RAM构建中间文件；没有删除未知构建、用户数据或已有子模块改动。现有签名设置未改变。

## 命令与证据

工作证据目录：`/home/user/workspace/task-state/stabilize-agent-x11-root-coordinates/`。包括`final-build-tests.log`、`final-verification.json`、`apk-manifest.log`、`apk-signature.log`、`implementation-source-hashes.json`、`native-host-tests.log`、`root-capture-android-tests.log`、`node-tests.log`、`libxserver-python-tests.log`、`vortek-runtime-tests.log`、`render-build.log`、`external-compile.json`和`builder-connectivity.json`。

聚焦Java与最终APK使用JDK17、离线Gradle8.7、`-Pandroid.injected.build.abi=arm64-v8a -Pandroid.injected.testOnly=false`、`--max-workers=2`，任务为`:termux-ui:testDebugUnitTest`（上述5个测试类）和`:app:assembleDebug`。任务专用init脚本只把app/X11构建目录转到/dev，未改仓库构建或签名配置。

其他主要命令：

```sh
node --test termux-ui/src/test/js/ide-root-tools.test.mjs
JAVA_HOME=/home/user/.local/jdks/temurin-17 sh tools/libxserver/tests/run-host-tests.sh
python3 -m unittest discover -s tools/libxserver/tests -p 'test_*.py'
python3 -m unittest discover -s termux-ui/src/test/python -p test_vortek_runtime.py
ROOT_CAPTURE_ANDROID_SERIAL=120.24.191.156:8055 \
ROOT_CAPTURE_ADB=/home/user/.local/android-sdk/platform-tools/adb \
ROOT_CAPTURE_CC=/home/user/.local/android-sdk/ndk/25.1.8937393/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang \
python3 tools/libxserver/tests/test_root_capture.py
/home/user/.local/android-sdk/cmake/3.22.1/bin/cmake --build /dev/termux-agent-build-root-tools/render-build --parallel 2
```

## 尚未完成与发布阻断

1. 7013连接阻断已于本轮解决：完整构建及候选包校验通过。构建日志与输入哈希已收集；设备运行验证仍待完成。
2. 真实v3候选包已生成，工作树索引、Java下载地址及desktop包版本/二进制哈希已与实际产物同步至r13，配套候选APK已构建；r13已按用户授权发布到GitHub，14个资产匿名完整下载和SHA256验证通过；可用于匹配版本的网络安装及后续完整设备验证。
3. 完整App尚未验证隐藏后CPU/GPU更新、目标程序收到的坐标/事件时间、两种后端和人工X11/Wine/桌面回归。没有安装APK、唤醒小米11或中断设备上当前App任务。
4. 仓库缺少Harness bootstrap/verify.sh及OpenSpec CLI，未运行严格门禁。直接代码审查记录在`.harness/runs/stabilize-agent-x11-root-coordinates/code-review-findings.yaml`，不是独立审查。
5. 能力文档`docs/product/android-development.md`保持Required/Pending，等待用户验收；未归档、未Git stage/commit/push、未安装APK。

## 本地空间清理与构建位置调整（2026-12-29 08:08 UTC）

用户指定后续组件只在`120.24.191.156:7013`编译，本地只构建APK。本轮未在本地编译独立组件。

- 检查无活动进程引用、无Git跟踪文件后，删除`build/agent-tmp`中8处旧Wine/Proton/DXVK下载或解包产物，以及本任务`/dev`中的5处组件构建/源准备目录；保留源码、APK构建缓存、固定r9源码输入、既有证据和子模块改动。清理前后Git状态完全一致。
- 根磁盘可用空间由70,103,040字节增加至877,359,104字节，释放约770 MiB；另释放`/dev`约46 MiB。逐项路径与大小见`local-component-cleanup.json`。
- 清理后执行相同离线`:app:assembleDebug`，26秒增量构建成功；未强制重编译未变动源码。APK仍为63,419,279字节，SHA256为`54cc15db4da952fc42280d59b6e9cc9dce47e85ca82f8f56e94d9ee5c451f770`。重新验证签名通过，只有`arm64-v8a`，无`testOnly`。
- 为远端准备当前组件源码输入包与哈希清单`remote-component-inputs-v3.{tar.gz,json}`，尚未上传或执行。代理地址按用户要求使用`172.17.0.1:7897`。
- 清理后再次实测7013：TCP连接成功，但SSH banner前由远端关闭，错误为`kex_exchange_identification: Connection closed by remote host`，尚未进入认证。6022/7022连接超时；6013虽有SSH服务，但此前已确认无所需组件工作目录和工具链。

新证据：`apk-after-cleanup.log`、`apk-after-cleanup-signature.log`、`apk-after-cleanup-manifest.log`、`build-after-cleanup.json`、`builder-after-cleanup.json`、`builder-7013-final-ssh.log`。独立组件构建及配套发布仍未完成，APK仍非正式配套发布版。

## 7013恢复后的远端组件构建与本地配套APK（2026-12-29 08:19 UTC）

- SSH认证成功；编译机具有Python3.14、NDK r30、Termux交叉编译依赖和22GiB可用空间。按用户指定代理`172.17.0.1:7897`访问GitHub返回HTTP200。
- 独立目录`/workspace/stabilize-agent-x11-root-coordinates-20261229`内校验固定源码和当前输入，执行`prepare-sources.py`、`build-native.sh`及`package-candidates.py`，整个任务退出码0。本轮未在本地编译独立组件。
- 完整配置/链接生成`xorg-server_21.1.16-13_aarch64.deb`（1,464,700字节，SHA256 `8734c4f1747d337dba6c7450bd104f4ab59494848639b9b2821ba56c158671d0`）与`termux-render_0.3.0_aarch64.deb`（3,584,616字节，SHA256 `38d12a1e2e53a4c4cae6c83e402d9052dbe93cba6141cbfd3c19899e98b722d6`）。另外4个依赖包与固定基线逐字节哈希一致。
- 检查候选deb控制信息、v3 marker、协议头、ARM64 ELF、动态依赖、运行库路径和真实负载哈希通过；无任务构建路径进入动态运行库搜索路径。编译机已有桥库及此前Xlorie二进制哈希未变。远端输入与当前仓库对应源码哈希完全匹配。
- 使用真实候选包和负载哈希同步`x-server-packages.txt`、`XServerTasks.java`和`desktop_install.sh`的发布标识、三个安装组与两处路由；1项Python路由测试、真实包/负载哈希核对、shell语法检查通过。所指r13属于待发布候选，未声称其网络下载已可用。
- 索引同步后本地`:app:assembleDebug`在1分14秒成功。配套候选APK为63,419,279字节，SHA256 `3105811118b542485bff3cb36bf81994ef3be188ad734e9bf686bde90a2e6e02`；签名验证通过、仅ARM64、无testOnly，包内两份安装资产与源码一致，DEX中的下载地址为r13。
- 同步索引后的`XServerPackageManifestTest`新增执行5项全部通过，包含实际内置清单解析；命令退出码0，证据为`candidate-manifest-java-tests.log`及`candidate-manifest-java-results.json`。此前22项Java/4项Node和原生验证仍按各自原始证据记载，未冒充本轮完整重跑。
- 候选APK保存于`/home/user/workspace/artifacts/apk-download/termux-app-agent-x11-root-r13-candidate-arm64.apk`；未安装、未唤醒手机、未推送代码，也未发布组件。组件发布计划见同目录`release-candidate.md`。

新增证据位于task-state：`remote-build.log`、`remote-build-inputs.json`、`remote-build-final-verification.json`、`remote-output/{publication-manifest.json,candidate-verification.json,SHA256SUMS}`、`candidate-index-verification.json`、`candidate-index-tests.log`、`apk-r13-candidate-build.log`和`apk-r13-candidate-verification.json`。

## 已授权的组件及APK发布（2026-12-29T09:07:33.857269+00:00）

- 用户明确要求“发布组件，给我apk下载链接”；仅发布r13及配套APK，无Git stage/commit/push、设备安装或手机唤醒。
- 组件：https://github.com/jiaxinchen-max/xserver/releases/tag/libxserver-21.1.16-r13。14个资产的GitHub digest、字节数与本地一致；发布后重新获取最终URL，全部匿名完整下载并验证SHA256、类型及文件魔数。
- APK：https://github.com/jiaxinchen-max/xserver/releases/download/libxserver-21.1.16-r13/termux-app-agent-x11-root-r13-arm64.apk；63,419,279字节，ARM64，签名验证通过，无testOnly。SHA256为3105811118b542485bff3cb36bf81994ef3be188ad734e9bf686bde90a2e6e02。
- 证据：task-state下publication-result.json、publication-resume.log及publication/清单。公开产物可用不表示完整App或两后端运行验收完成；严格门禁仍缺失。

## IDE Agent计算器真实任务验证（2026-12-29）

用户自行在模拟器安装最新APK后，要求把玫瑰线任务交给App内IDE Agent完成。此前人工试画不计入Agent成果；新会话要求重新清空及输入五瓣和八瓣公式。下发后未人工点击计算器，仅只读拉取会话、指标和结果图片；约12分钟时追加一次“停止源码读取、使用GUI工具执行”的指令，未取消模型请求。会话为`c9bceb9d-6b86-4f31-af50-1240416c595f`。

- Agent自行完成`8*cos(5*θ)`与`8*cos(4*θ)`，实际返回图像分别显示5瓣和8瓣；最后根画面停在8瓣图。两次清空及两次文本输入的返回图像均已人工核对，不把人工旧图或工具completed标志单独当作成功。
- 计算器宿主面板隐藏在Agent页面期间，2次`ide_screenshot`和8次`ide_input`均成功，所有输入均返回新帧及pixels_changed。根画面376×680，点击坐标与截图一致；队列延迟0–14ms，输入序列31–198ms，观察516–1377ms；无坐标拒绝、输入重放或工具错误。Qt计算器main.cpp前后SHA256一致，无源码修改或重编译。
- 任务约1817秒（30分17秒）；9次bash调用均为读取源码。Extra high配置下累计约25472个推理token，需要一次执行约束追加，因此不能把本次任务记为完全自主或高效通过。耗时主要在模型请求。
- 上下文整理摘要480token，耗时117262ms；整理前主请求53924token，整理后14711token。固定规则/工具指纹保持不变；整理后仅保留2条消息的公共前缀，后续又恢复追加。服务端cache_read_tokens/cache_write_tokens均未提供，不能宣称真实KV缓存命中。
- 验证仅覆盖当前内置后端、固定376×680根画面和隐藏宿主的计算器GUI。未覆盖所有旋转/缩放/GPU程序、独立后端或人工Wine/桌面回归；任务4/10和产品验收仍保持未完成。未Git提交/推送，未自动安装APK或操作小米手机。

证据：`/home/user/workspace/task-state/emulator-rose-curve/ide-agent-rose-verification.json`、`agent-observation-latest.json`、`ide-agent-session.jsonl`、`ide-agent-handoff.json`和`agent-images/`。交付截图位于`artifacts/ide-agent-rose/`。
