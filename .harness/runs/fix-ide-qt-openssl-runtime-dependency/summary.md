# Qt 运行时依赖修复结果

## 已完成

用户在诊断和定向升级方案后明确要求“据此修复”。已将范围落实为中文四项规划，并直接自审后修改 `termux-ui/src/main/assets/ide/toolchain.sh` 和聚焦测试。

主动准备不可用的标准仓库 Qt 时显式选择 `openssl`，让 APT 升级并解析兼容包；只缺 Vulkan 头文件不选择 OpenSSL。Qt 检查显示缺失文件路径及 uic 原始加载错误。保持健康环境复用、构建检查不维护包、定制桌面 Qt 保护、禁止移除包、保留配置及失败停止。

## 验证

- 生产脚本隔离测试共 49 项通过（新增 5 项），旧脚本在新增测试中出现 3 项失败；覆盖定向修复、诊断、重复准备、Vulkan 单独缺失、刷新/安装失败和定制 Qt。
- Gradle `:termux-ui:testDebugUnitTest --tests com.termux.ui.ide.IdeToolchainScriptTest` 离线成功，所需 Java 编译成功；shell 语法和差异空白检查通过。
- 8055 运行与当前源码哈希一致的生产脚本完成实际准备：OpenSSL 升级至 `1:4.1.1`，保留 `openssl3 3.6.5`，Qt 仍为 `6.12.1-1`，没有移除包，保留已有配置。包管理器审计无输出。
- uic、moc、rcc 版本探测均成功；修复后检查成功，重复准备直接复用，不访问包源。
- 原样复制 IDE 自带 Qt Widgets 模板至独立验证目录，经 CMake/Ninja 配置、编译和链接成功。
- 扩展示例实际执行 AUTOUIC/AUTOMOC/AUTORCC，最终链接及离屏运行通过，读取资源并验证元对象。首轮因临时示例把 Q_OBJECT 写在单行而未被 AUTOMOC 识别，已仅修正该临时头文件后重跑通过；原始失败和修正后的成功日志均保留，不隐藏失败。

原始诊断、单测和设备日志均在 `build/agent-tmp/qt-dependencies/`，哈希及结果见 `verification.json`。设备临时验证目录为 `files/home/build/qt-runtime-verification/`。用户工程未覆盖，小米11未访问，APK 未替换；未来自动补齐和诊断改进需打包入新版 APK 才会进入常规 IDE 流程。当前模拟器包环境已修复，可直接在原工程重试构建。

## 限制与后续

代码直接自审未发现开放 MUST_FIX；没有声称独立评审。仓库缺少 Harness 引导、规则及严格门禁，OpenSpec CLI 不可用，严格门禁状态为 Unavailable。实际验证通过 ADB 执行生产脚本和 CMake/Ninja，未进行 IDE 界面点击回归；原先截图中的 ANR 未在本范围处理。

最终用户验收前不更新权威产品能力声明或归档，产品一致性保持 Pending；本次没有提交、推送或部署 APK。

## 后续：落实到工具链安装链路

用户进一步要求正式安装链路覆盖该修复。已将 `openssl` 明确列入 Qt 安装清单，UI 和 Agent 经同一服务执行 `prepare-linux-native qt6`，无需另行执行手工补包命令。保留运行时健康复用、Vulkan 单独补齐、定制 Qt 保护、失败停止及非 Qt 工具链隔离。

补强首次安装场景，只有显式选择 OpenSSL 后模拟 uic 才能加载；新增 X11 源首次启用顺序和刷新失败停止验证。当前总计 51 项测试通过，Gradle 所需编译及资源合并成功。库打包和合并资产中的生产脚本都与当前源码一致；8055 的当前脚本检查和重复准备也通过，uic/moc/rcc 均正常。未为测试卸载或降级设备包，首次安装由隔离测试覆盖。最新源代码/调用链哈希及证据见 `installation-integration-verification.json`；原 `verification.json` 保留上一阶段实际包修复和 Qt 编译历史证据，不将其旧源码哈希冒充为当前源码哈希。没有构建或替换 APK，也没有提交推送。
