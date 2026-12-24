# 实施与验证状态

用户已批准实施与本地 APK 交付。基线与此前核对的远端 master-x11-submodule-tmp 为 `7132c5a789a3b87ca7136d7dcb0fd73b271e45ac`。保持 detached HEAD；已有 native 子模块改动与无关未跟踪文件不变。未暂存、提交、推送、发布组件或安装手机。

## 问题与修复

诊断设备为 Android 16、小米型号 23127PN0CC。北京时间 09:35:40/09:35:57 两次 Vortek 下载及校验成功，激活前维护检查因 `invalid_runtime_profile` 失败，cause 为 `zink_selection_invalid`。根因是组件关联判断前全量构造完整配置。导出没有环境映射，不能确定现场无效值或具体配置标识，尚未进入 GPU 初始化。

现按当前格式读取经过身份、路径、映射结构校验的组件引用，完整枚举后才执行原有占用保护或停机。无关无效启动值不阻断组件安装；必要引用/归属未知，或存在未计数的组件条目时明确失败。完整启动配置继续严格校验，诊断包括配置标识与稳定原因。不迁移、不修补历史数据。

## 验证与边界

最终命令 `final-tests-apk.log` 为本地 Gradle BUILD SUCCESSFUL。共 58 项：57 项通过、1 项条件跳过、0 失败。跳过的是需要外部真实 Vortek 载荷路径的既有测试。覆盖维护引用、活动消费者、默认 Box64 与 ARM64 Hangover、安装提取/激活/失败重试、双后端主应用错误展示与无效配置移除。主应用既有测试夹具按当前桌面卡、PRoot 创建入口、页面存储权限请求和异步维护流程修正，未修改 UI 业务。

安装器测试使用合成 ELF，仅证明真实安装入口与 gate、active 指针和重试契约，不证明 GPU 可运行。受影响手机尚待用户手动安装验证。完整日志、测试 XML、验证脚本与原始诊断在仓库外 `task-state/vortek-invalid-profile/`，不提交用户日志。

APK 由本地 Gradle 构建，复用此前本地构建且已验证的原生库。本次未修改原生源码/驱动载荷/组件索引。按既有交付流程重建 ZIP 去除增量空洞并重新对齐、使用原签名；逐项确认 2753 个非签名条目内容与 Gradle 源 APK 完全相同。6 个 native 库、238 个资产与上一交付版完全相同，无新增静态资源。DEX 已包含新引用方法与配置诊断。

## 候选 APK

- 原文件名：termux-app_apt-android-7-debug_arm64-v8a.apk
- 大小：55431331 字节
- SHA-256：`d18b690b2e15ea091197d6694b5fbfd50f9974fb6e2992168da71a132b38655f`
- 签名 SHA-256：`b6da01480eefd5fbf2cd3771b8d1021ec791304bdd6c4bf41d3faabad48ee5e1`
- ABI：arm64-v8a；testOnly：false；ZIP 完整性与对齐均通过。
- 路径：`/home/user/workspace/artifacts/vortek-profile-isolation/termux-app_apt-android-7-debug_arm64-v8a.apk`
- 下载地址：https://de.shopee.io/api/platform/file/v1/objects/de-agent-task/b0ef232d2d334143862dffb6aabb80ab.apk
- 下载链接已完整回读：HTTP 200，APK MIME 与原文件名正确，55,431,331 字节及 SHA-256 均与交付物一致；证据见 `task-state/vortek-invalid-profile/download-verification.json`。

严格 Harness 引导文件、门禁脚本及 OpenSpec CLI 缺失，严格门禁为 Unavailable；未报告通过。产品知识一致性、设备验收与归档等待用户确认。提交推送、组件发布和手机安装均按本次授权边界未执行。
