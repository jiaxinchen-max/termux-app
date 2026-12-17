# 实施与验证记录

## 交付状态

用户已批准本变更的具体规划。OpenSSL 非交互安装、组件提取诊断及字体维护实现完成；截图中的 Wine 10 新包设备故障、原安装器缺字的最终视觉验证仍未完成，本变更保持活动状态。

- Native 核心安装统一传入 `--force-confdef`、`--force-confold`、`--no-remove` 等参数并关闭标准输入。保留现有 OpenSSL 配置，失败中止后续阶段。
- 生产安全提取器记录有界原因类别、操作阶段和归档相对路径，保留异常链与原有安全、取消、暂停和事务规则。未根据猜测更换解压算法。
- Native 五种 Wine 构建配方共享字体路径及回退规则；新 prefix 在发布前的 staging 目录完成规范化。按用户后续要求，现有模板、APK 描述及组件库本地索引已更新为原包替换候选；组件 ID、版本、文件名和 URL 保持不变，线上资产尚未替换。上线须同步包和索引，不能单独部署当前候选描述。
- Wine 运行参数中增加“修复字体”，提供确认、进度和错误反馈。已有 prefix 必须停止 Wine 后主动修复；正常启动仅检查，不自动重写注册表。备份位于 `termux-boxmeta/font-repair-backups/`，中断事务在重试前恢复。旧 prefix 缺少本次字体修订标记时，会提示先修复字体。

## 已通过检查

工作日志目录为 `build/agent-tmp/fix-component-install-wine-text/`，测试临时目录使用项目 build。

| 检查 | 结果与范围 | 日志 |
| --- | --- | --- |
| Native GLIBC 安装脚本 | 24 项；pkg/apt、配置保留、无输入、失败停止 | `test-install-termux-glibc-runtime.log` |
| 字体维护脚本 | 10 项；自定义字体及回退保留、备份、回滚、中断恢复、运行中拒绝、Android /proc 差异 | `test-wine-font-repair.log` |
| Native prefix 准备 | 33 项 | `test-native-prebuilt-prefix.log` |
| 字体构建配方 | 8 项，含五种实际 Native 模板候选 | `test_proton_prefix_fonts.log` |
| 标准 prefix 构建 | 13 项 | `test_standard_wine_prefix.log` |
| 启动 shell 集成 | 通过，包含只读字体检查 | `launch-fixture.log` |
| Java 与 Android 资源 | `:termux-ui:compileDebugJavaWithJavac` 通过 | `compile.log` |
| 最终聚焦 JVM/Robolectric | 34 项，0 失败；包含安装事务、安全/链接、维护、异常诊断、prefix 资源和字体确认/取消 UI | `final-unit-tests.log` |
| 正式 Wine 10 新包 | 当前生产提取器 JVM 全量成功：3861 条、1542665129 字节 | `final-formal-archive-jvm.log` |
| Android 字体脚本 | 小米11隔离目录 10 项通过 | `android-font-tests.log` |
| 真实 prefix 副本 | Wine 9.3 副本修复成功、只读检查通过、再次执行返回 unchanged | `android-real-prefix-font-repair.log`、`android-real-prefix-font-repair-idempotent.log` |
| Android 生产文件操作 | `dalvikvm` + `AndroidArchiveFileOperations` 对设备已有另一旧包成功：3860 条、672517903 字节 | `android-dalvik-extract.log` |

Gradle 聚焦配置复用既有 native 构建产物；这些结果代表受影响 Java、资源和测试通过，不代表全量 native 重编或 APK 已交付。实现经过直接自审，无独立审查者。

## 尚未通过或尚未取得的证据

1. **Wine 10 截图故障尚未关闭。** 正式新包大小为 `267223952`，SHA-256 为 `428b30596f4e962bc172696924eeb8e989233276ea19f79ee49f104bbf507a0b`。设备上用于 Android 验证的旧包摘要为 `b616a3d5690e30137050c563416851aea42d08fb965de1c004620c16f4651f43`，不能冒充同一个包。新包 ADB 传输过慢、设备直连下载超时，未取得截图设备失败的实际异常。因此只能确认诊断缺口已修复，不能确认新包故障原因或安装成功。
2. **原安装器正文仍待视觉复核。** 已证实模板存在失效 PRoot 字体路径及回退缺口，相关逻辑与真实副本维护通过。隔离 Wine GDI 探针在产生图像前因 `free(): invalid pointer` 退出，未得到 Unicode/CP936/拉丁对照图，不能据此确认截图中的缺字已消失。
3. **扩展 PRoot 资源测试存在既有失败。** `test-prebuilt-prefix.py` 为 35/36 通过，`BundledAssetTests.test_standard_templates_match_own_reference_and_matching_profiles` 因既有目录索引摘要 `acf200a1116c7557910afda81d4a853efe679bced5d63f120d46cf98861ed6b9` 与模板摘要 `a62eed7a78adb8b4edc2229e2e5f5c7a22e66eb7fcb13c25b27bd3667a7ffae6` 不同而失败；相关 PRoot 模板、索引和测试未在本变更修改，未弱化校验。
4. **严格门禁不可执行。** 仓库缺少 `.harness/agents/application-owner.md`、工作流/规则引导、`.harness/scripts/verify.sh` 和 OpenSpec CLI，不能记录 strict-run 通过。
5. 主 prefix 的调查初始快照与后续快照并非围绕一次隔离操作取得，其间 registry 有变化。这不是本次修复的归因或保真证据，未恢复旧快照。字体维护的行为证据来自受控测试及独立副本。

## 后续验收与操作边界

故障设备上需使用正式新包复现、读取本次新增诊断，再修复实际原因；需在受控产品验证环境检查组件安装和原安装器正文。当前未安装新主 APK、未发布组件、未提交或推送代码、未归档。产品文档一致性保持 Pending，等待最终用户验收。

## 用户要求的原组件包替换候选

用户后续要求原地更新 Wine 组件包。当前 Wine 激活已使用原来的 `$PREFIX/glibc/<组件ID>`；本次不改变安装事务机制。`glibc_wine_10.0-2.archive` 中的 `-2` 为既有组件版本号，不是新增组件。

原组件下载包已在本地重新制备，字体内容位于既有隐藏环境资源包，Wine 本体及 Vulkan DLL 没有因本次字体更新而更换。五项组件 ID、版本、下载地址和发布文件名全部保留，只更新内容、大小、摘要及匹配 bundle。所有非目标注册表文件均与相应生产输入逐字节对比，保持一致；Wine10 特别使用当前正式 Vulkan 环境包，而不是仓库中的旧版描述。

| 原环境组件 | 保持的组件版本 | 本地替换包字节数 |
| --- | --- | --- |
| `native_prefix_wine_8.18-staging` | 1 | 3884021 |
| `native_prefix_wine_9.0-staging` | 1 | 3884391 |
| `native_prefix_wine_9.3-vanilla` | 1 | 3884205 |
| `native_prefix_wine_10.0` | 2 | 3891770 |
| `native_prefix_proton_11.0` | 2 | 4185832 |

包文件及完整替换清单位于 `build/agent-tmp/wine-component-in-place-update/packages/` 和该目录上层的 `publication-manifest.json`。组件库工作副本为 `build/agent-tmp/wine-vulkan-upgrade/component-library-checkout/`，其 `catalog-v1.json`、`repository/index-v1.json` 与 APK 索引已同步；没有提交或推送。

追加验证：字体配方 8 项、Native prefix 恢复 33 项、JVM prefix 资源 6 项全部通过；受影响 Java/资源编译通过。每个本地替换包都完成了内部摘要、manifest、往返打包和非目标文件保持检查。Gradle 仍复用已有 native 输出，未构建或部署新 APK。

GitHub CLI 的授权状态检查未通过，线上原包替换及匿名下载复核尚未执行，未复用此前聊天中的凭据。旧 APK 不会自动获得新的包大小和 bundle 描述，因此需要与匹配 APK/索引协调发布，不能把本地准备完成表述为旧客户端已经可用。原 Wine10 运行时新包的设备提取故障与原安装器视觉验收仍保留为未完成项。

## 用户授权的验证 APK（2026-12-17）

按用户“立即编译出apk我来验证”完成 arm64 debug APK，未安装设备、未提交/推送/发布组件。当前工作区安装、提取诊断及字体修复代码进入构建；五个尚未线上替换的环境包描述通过 build 目录下 debug assets overlay 使用 HEAD 的已发布匹配版本，保留本地待发布候选与源码不变。Wine10 使用已发布 Vulkan 修复运行时 v2，配套环境 v2 与在线归档 bundle 完全一致；新 prefix 在当前 restorer staging 中完成字体规范化，已有 prefix 可从“修复字体”主动维护。

Gradle assembleDebug 成功，34 项聚焦 JVM/Robolectric 全部通过。APK 内13项关键资产、Wine10 v2/Vulkan摘要、Mesa27可选组件、arm64库、libXlorie.so Build ID、ZIP完整性、签名和对齐通过；证书与先前交付版一致。X11 使用既有 native 产物，不宣称全量原生重编。匿名重新下载正式 Wine10 环境包并校验大小/SHA256/内部bundle与资产摘要通过；Wine10运行时地址HEAD为200且大小匹配。

交付 APK：/home/user/workspace/artifacts/wine10-verification/termux-app_apt-android-7-debug_arm64-v8a.apk；48246508 字节；SHA256 7e0d1c636d0f5073820996ab38b626c805f9f2e690d752654f359c5f43366dd5。本地HTTP完整下载摘要一致。证据与构建参数：build/agent-tmp/wine10-verification-apk/{build-inputs.json,gradle-build.log,apk-verification.json,prefix-download-verification.json}。新APK与正式新包在小米11的安装、游戏菜单/画面/声音仍由本轮用户验证，不写成通过；Harness严格门禁仍不可用。

## 去除 APK testOnly 标志

按用户要求，以 `-Pandroid.injected.testOnly=false` 重新构建，保留文件名 `termux-app_apt-android-7-debug_arm64-v8a.apk`。最终 APK 二进制清单确认未启用 testOnly，签名、证书一致性、对齐和完整 HTTP 下载摘要通过。与上一版对比247项 assets/native/Dex 文件字节相同；只调整构建安装标志，不改业务代码。当前交付大小48376807，SHA256 4c0e43a028169504b3f5461176834dfbcf14f86ba53b3d8b276f284e4dcc4d9b；替代上一版带 testOnly 的同名下载文件。证据仍在 build/agent-tmp/wine10-verification-apk/，前次记录保存在 before-remove-testonly/。

## 小米11正式 Wine10 新包故障确认

用户安装本轮 APK 后，任务029c3397在正式267223952字节、SHA256 428b30596f4e962bc172696924eeb8e989233276ea19f79ee49f104bbf507a0b包下载校验完成后，创建bin/winecpp到winegcc的硬链接时失败。当前屏幕、组件日志与应用正常untrusted_app_27安全域的SELinux审计denied { link }相互印证；本地同摘要包也确认该条目确为硬链接。应用私有目录仍有约157GiB可用。已定位Android硬链接兼容缺口，不再把实际原因标记未知；本轮仅诊断，未实施新的业务修正，任务6.1仍待修复与Android完整提取验证。证据见build/agent-tmp/wine10-install-current/{diagnosis.md,evidence.json}。

## 恢复兼容打包方式的当前状态

用户要求若为新引入则恢复旧方式。旧 Wine10 正式包没有 TAR 硬链接，新 Vulkan 包有四项；新打包脚本的解引用行为触发既有提取器的 Os.link，Android 正常应用域被 SELinux 拒绝。已修正两种构建输出的打包入口，展开硬链接为普通文件；自定义归档保留既有相对符号链接，目录组件沿用符号目录入口解引用。打包回归测试（1项、两种输出子场景）、shell 语法与 diff 检查通过。

本地修正运行时保留原文件名、组件版本和计划 URL，所有3861项的文件内容与权限核对通过，Vulkan winex11.so 字节不变；配套 prefix、APK assets overlay 和组件库索引候选位于 build/agent-tmp/wine10-hardlink-compat，未覆盖既有字体候选或交付 APK。新运行时311828080字节，SHA256 add0620896ebfc39257574a87f8a758ac6bc21173e37396c66786f5938164acf。

Android 完整解压尚未验证通过：ADB 精确候选传输因低速停止；复用设备下载包的隔离验证在读取 shell 临时目录源文件时被拒绝，不能算提取通过。8022 SSH 端口可连接，但当前密钥认证失败。GitHub CLI 未登录，运行时和配套元数据均未发布；当前交付目录的 APK 仍为先前无 testOnly 的版本，不能把它表述为已含本次组件修正。用户改为索要 APK 手动安装，已重新核对原文件大小、摘要与本地 HTTP 200；无自动安装、Git 推送或远端资产替换。


## 最新交付：组件原地发布与匹配 APK（2026-12-17）

本节替代前述候选未发布及旧 APK 的当前状态，前述阶段记录仅作历史证据。用户明确授权发布修正组件并更新 APK；未执行主应用仓库提交、推送、设备 APK 安装或归档。

已在原文件名、原组件 ID/版本及原下载 URL 替换 Wine10 运行时和五个字体修复 prefix 包；六包均完成发布后的匿名完整下载大小及 SHA256 校验。组件库两个线上索引已同步到 `70d31b18ac220edac8b7a7fe68448aa701972a97`，并匿名读取固定提交验证六项引用。本地 APK 索引与 Wine10 配套 bundle 已同步。

Wine10 修正包为 311828080 字节，SHA256 `add0620896ebfc39257574a87f8a758ac6bc21173e37396c66786f5938164acf`；四处硬链接展开为普通文件，3861 项内容与权限保持，Vulkan 模块字节保持。准确的修正 XZ 通过生产 SafeTarXzExtractor 在 JVM 的完整解压：3861 条、1542815227 字节；打包回归测试通过。目标 Android 完整解压尚未通过验证，不能把先前另一旧包的设备结果算作本包通过。

新 APK 已使用匹配的六个发布组件描述重新构建，34 项聚焦 JVM/Robolectric 测试通过；复用已有 X11 native 输出。ZIP 完整性、签名、与前版证书一致性、对齐、arm64 ABI、全部 overlay 资源及 `testOnly=false` 已核对，本地 HTTP 完整下载摘要一致。保留文件名 `termux-app_apt-android-7-debug_arm64-v8a.apk`，大小 48371430 字节，SHA256 `46b986c7b4fbd11433c76b5e47e67b067720f077da0bf1737a225ef04827b6e1`。交付路径：`/home/user/workspace/artifacts/wine10-verification/termux-app_apt-android-7-debug_arm64-v8a.apk`。本次新包替代旧 APK，用户手动安装；小米11正式安装、游戏及原中文安装器视觉结果待用户验证。

证据：`build/agent-tmp/wine10-hardlink-compat/` 下的 `publication-result.json`、`published-catalog-verification.json`、`candidate-verification.json`、`jvm-production-extraction.log`、`gradle-build.log`、`apk-verification.json`。Harness 严格脚本缺失，不能宣称严格门禁通过；产品一致性与最终验收仍待完成。


## 后续真机只读核验（设备时间 2026-12-17 23:41）

修正 Wine10 运行时已在小米11正式应用安装成功：任务 `f7279f3d-5160-44a9-919f-2dccdaa112a4` 状态 INSTALLED，实际摘要 `add0620896ebfc39257574a87f8a758ac6bc21173e37396c66786f5938164acf`，3861项/1542815227字节。23:36:15开始，23:38:37完成；下载62秒、安装阶段79秒，总142秒。激活目录及Vulkan模块摘要匹配，staging为空，本次精确包的Android正式安装结果替代先前探针未通过状态。游戏尚未测试，配套prefix组件仍为既有v1；没有擅自重装环境或修改用户prefix。解压过程无细分进度，INSTALLING显示沿用下载100%，用户容易误判为卡住。证据：`build/agent-tmp/wine10-install-followup/{diagnosis.json,snapshot-1.json,screen-1.png}`。
