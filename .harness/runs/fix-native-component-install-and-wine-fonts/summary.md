# 实施交付与待验收项

用户已批准具体规划。已完成 Native GLIBC 非交互安装与保留配置策略、受限提取诊断、共享 Native 字体规范化、新 prefix staging 初始化，以及运行参数中的主动字体修复入口。修复包含停止与维护保护、注册表备份、逐文件原子写入、中断恢复、自定义字体和回退保留。

最终聚焦 JVM/Robolectric 34 项通过，五组 Python 测试共 88 项通过，启动 shell 集成与受影响 Java/资源编译通过。小米11独立目录字体测试 10 项通过，真实 Wine9.3 prefix 副本修复和幂等检查通过；主 APK 未部署，主环境软件包未维护。正式新 Wine10 包 JVM 全量提取 3861 条/1542665129 字节通过；Android 成功测试使用设备已有另一旧包，不能代替截图故障的新包。

仍待处理：截图故障设备正式新包的实际 I/O 原因和 Android 安装复现、原安装器正文与 Unicode/CP936 视觉验证。GDI 探针在图像输出前失败；扩展 PRoot 用例 35/36 通过，一项既有资源摘要不一致；Harness 引导、严格门禁和 OpenSpec CLI 缺失。上述均未记作通过，变更保持活动，未宣称三个问题全部关闭。

实现直接自审完成，不宣称独立审查。详细交付见 `openspec/changes/fix-native-component-install-and-wine-fonts/verification.md`；日志和探针保存在项目 `build/agent-tmp/fix-component-install-wine-text/`，运行证据含源码及日志摘要。产品文档一致性仍 Pending，待最终用户验收；未发布组件、未提交/推送、未归档。

## 用户授权的验证 APK（2026-12-17）

按用户“立即编译出apk我来验证”完成 arm64 debug APK，未安装设备、未提交/推送/发布组件。当前工作区安装、提取诊断及字体修复代码进入构建；五个尚未线上替换的环境包描述通过 build 目录下 debug assets overlay 使用 HEAD 的已发布匹配版本，保留本地待发布候选与源码不变。Wine10 使用已发布 Vulkan 修复运行时 v2，配套环境 v2 与在线归档 bundle 完全一致；新 prefix 在当前 restorer staging 中完成字体规范化，已有 prefix 可从“修复字体”主动维护。

Gradle assembleDebug 成功，34 项聚焦 JVM/Robolectric 全部通过。APK 内13项关键资产、Wine10 v2/Vulkan摘要、Mesa27可选组件、arm64库、libXlorie.so Build ID、ZIP完整性、签名和对齐通过；证书与先前交付版一致。X11 使用既有 native 产物，不宣称全量原生重编。匿名重新下载正式 Wine10 环境包并校验大小/SHA256/内部bundle与资产摘要通过；Wine10运行时地址HEAD为200且大小匹配。

交付 APK：/home/user/workspace/artifacts/wine10-verification/termux-app_apt-android-7-debug_arm64-v8a.apk；48246508 字节；SHA256 7e0d1c636d0f5073820996ab38b626c805f9f2e690d752654f359c5f43366dd5。本地HTTP完整下载摘要一致。证据与构建参数：build/agent-tmp/wine10-verification-apk/{build-inputs.json,gradle-build.log,apk-verification.json,prefix-download-verification.json}。新APK与正式新包在小米11的安装、游戏菜单/画面/声音仍由本轮用户验证，不写成通过；Harness严格门禁仍不可用。

## 去除 APK testOnly 标志

按用户要求，以 `-Pandroid.injected.testOnly=false` 重新构建，保留文件名 `termux-app_apt-android-7-debug_arm64-v8a.apk`。最终 APK 二进制清单确认未启用 testOnly，签名、证书一致性、对齐和完整 HTTP 下载摘要通过。与上一版对比247项 assets/native/Dex 文件字节相同；只调整构建安装标志，不改业务代码。当前交付大小48376807，SHA256 4c0e43a028169504b3f5461176834dfbcf14f86ba53b3d8b276f284e4dcc4d9b；替代上一版带 testOnly 的同名下载文件。证据仍在 build/agent-tmp/wine10-verification-apk/，前次记录保存在 before-remove-testonly/。

## 小米11正式 Wine10 新包故障确认

用户安装本轮 APK 后，任务029c3397在正式267223952字节、SHA256 428b30596f4e962bc172696924eeb8e989233276ea19f79ee49f104bbf507a0b包下载校验完成后，创建bin/winecpp到winegcc的硬链接时失败。当前屏幕、组件日志与应用正常untrusted_app_27安全域的SELinux审计denied { link }相互印证；本地同摘要包也确认该条目确为硬链接。应用私有目录仍有约157GiB可用。已定位Android硬链接兼容缺口，不再把实际原因标记未知；本轮仅诊断，未实施新的业务修正，任务6.1仍待修复与Android完整提取验证。证据见build/agent-tmp/wine10-install-current/{diagnosis.md,evidence.json}。


## 最新交付：组件原地发布与匹配 APK（2026-12-17）

本节替代前述候选未发布及旧 APK 的当前状态，前述阶段记录仅作历史证据。用户明确授权发布修正组件并更新 APK；未执行主应用仓库提交、推送、设备 APK 安装或归档。

已在原文件名、原组件 ID/版本及原下载 URL 替换 Wine10 运行时和五个字体修复 prefix 包；六包均完成发布后的匿名完整下载大小及 SHA256 校验。组件库两个线上索引已同步到 `70d31b18ac220edac8b7a7fe68448aa701972a97`，并匿名读取固定提交验证六项引用。本地 APK 索引与 Wine10 配套 bundle 已同步。

Wine10 修正包为 311828080 字节，SHA256 `add0620896ebfc39257574a87f8a758ac6bc21173e37396c66786f5938164acf`；四处硬链接展开为普通文件，3861 项内容与权限保持，Vulkan 模块字节保持。准确的修正 XZ 通过生产 SafeTarXzExtractor 在 JVM 的完整解压：3861 条、1542815227 字节；打包回归测试通过。目标 Android 完整解压尚未通过验证，不能把先前另一旧包的设备结果算作本包通过。

新 APK 已使用匹配的六个发布组件描述重新构建，34 项聚焦 JVM/Robolectric 测试通过；复用已有 X11 native 输出。ZIP 完整性、签名、与前版证书一致性、对齐、arm64 ABI、全部 overlay 资源及 `testOnly=false` 已核对，本地 HTTP 完整下载摘要一致。保留文件名 `termux-app_apt-android-7-debug_arm64-v8a.apk`，大小 48371430 字节，SHA256 `46b986c7b4fbd11433c76b5e47e67b067720f077da0bf1737a225ef04827b6e1`。交付路径：`/home/user/workspace/artifacts/wine10-verification/termux-app_apt-android-7-debug_arm64-v8a.apk`。本次新包替代旧 APK，用户手动安装；小米11正式安装、游戏及原中文安装器视觉结果待用户验证。

证据：`build/agent-tmp/wine10-hardlink-compat/` 下的 `publication-result.json`、`published-catalog-verification.json`、`candidate-verification.json`、`jvm-production-extraction.log`、`gradle-build.log`、`apk-verification.json`。Harness 严格脚本缺失，不能宣称严格门禁通过；产品一致性与最终验收仍待完成。


## 后续真机只读核验（设备时间 2026-12-17 23:41）

修正 Wine10 运行时已在小米11正式应用安装成功：任务 `f7279f3d-5160-44a9-919f-2dccdaa112a4` 状态 INSTALLED，实际摘要 `add0620896ebfc39257574a87f8a758ac6bc21173e37396c66786f5938164acf`，3861项/1542815227字节。23:36:15开始，23:38:37完成；下载62秒、安装阶段79秒，总142秒。激活目录及Vulkan模块摘要匹配，staging为空，本次精确包的Android正式安装结果替代先前探针未通过状态。游戏尚未测试，配套prefix组件仍为既有v1；没有擅自重装环境或修改用户prefix。解压过程无细分进度，INSTALLING显示沿用下载100%，用户容易误判为卡住。证据：`build/agent-tmp/wine10-install-followup/{diagnosis.json,snapshot-1.json,screen-1.png}`。
