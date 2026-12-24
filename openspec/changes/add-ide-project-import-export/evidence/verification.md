# 验证记录

## 来源与实际执行

- HEAD：`9374dda4757ac70a8770fcde37bdcbb6d9fb0531`。当前工作树增加 IDE 项目传输功能，12 个实现、资源与测试文件的 SHA-256 与最终编译前固定的清单全部一致。
- 测试及构建在本地执行，退出码 **0**，`BUILD SUCCESSFUL`。完整命令、日志 SHA-256、各测试套件计数/时间/散列及来源散列见同目录 `verification.json`。
- 原始日志：`/home/user/workspace/task-state/ide-project-unified-row/tests-build.log`。最终 XML 已单独留存于该目录的 `verified-test-results/`，避免后续 Gradle 测试覆盖证据。

| 测试类 | 数量 | 结果 |
| --- | ---: | --- |
| IdeProjectArchiveTest | 10 | 通过 |
| IdeProjectTransferTaskTest | 8 | 通过 |
| IdeProjectTransferUiTest | 9 | 通过 |
| IdeWelcomeViewTest | 2 | 通过 |
| IdeWorkspaceTest | 6 | 通过 |
| IdeLinuxProjectTest | 10 | 通过 |
| IdeWorkspaceActivityTest | 2 | 通过 |
| IdeWorkspaceCloseServiceTest | 6 | 通过 |

共 **53 项，0 失败、0 错误、0 跳过**。覆盖三类源码项目往返、路径/链接/CRC/配额、同名保护、目录提供器错误、写失败及清理重试、草稿成功与冲突、任务互斥、导入子菜单、三个导出入口、重建与一次性保存选择器。SAF 目录/ZIP 用例实际在 API26 Robolectric 运行；传输 UI 用例在 API30 横屏运行，欢迎页补充窄屏和夜间主题检查。

## 安装包

- 交付：`/home/user/workspace/artifacts/ide-project-unified-row/termux-app_apt-android-7-debug_arm64-v8a.apk`
- 大小：**55,476,387 字节（约 52.9 MiB）**。
- SHA-256：`584d0a6e7dd52f4dde6fc4372cbb7c79e34cc7d21827a18235e20eb3d5134a5c`。
- 包名 `com.termux`，ABI 仅 `arm64-v8a`，无 `android:testOnly`，ZIP 内容完整、对齐及签名校验通过。
- 签名证书 SHA-256 保持 `b6da01480eefd5fbf2cd3771b8d1021ec791304bdd6c4bf41d3faabad48ee5e1`。
- 本地构建原包去除冗余 ZIP extra 后对齐、使用原签名重签；全部 2,753 个非签名条目解压字节保持一致，未删功能或资产。证明见工作目录 `apk-packaging-proof.json`。
- 与既有 `ide-workspace-spacing` 交付包比较，238 个 assets 文件和 6 个原生库文件的路径及字节全部一致；DEX 检出归档引擎、传输工作类与新导出路由。没有新增静态资产或依赖。

## 限制与待验收

- 扩展检查另有未改动的 `IdeWorkspaceToolbarTest` 4 项发生 API26 Robolectric 主题资源加载错误，工具栏及相关主题/颜色/测试文件与 HEAD 一致；未在干净基线重跑，不能据此声称基线也必定失败。这 4 项未包含在上面 53 项通过结果中。记录见工作目录 `additional-toolbar-test-limitations.json`。
- 指定 Harness 引导、规则、verify.sh 和 OpenSpec CLI 缺失，strict gate 为 **Unavailable**，不是 Passed。
- **设备验证 Pending**：未自动安装，也未用设备旧 APK 冒充新功能验证。用户手动安装后应测试真实目录/ZIP 选择器、导入后打开和构建、导出后重导入、取消、横竖屏菜单及长项目名布局。
- 产品文档一致性保持 Pending，等待用户验收。未 stage、commit、push、外部发布或归档。

## 本轮界面调整验证

按用户明确要求修改最近项目和全部项目，二者复用 `IdeWelcomeView.projectRow`：外层容器绘制唯一连续的圆角背景和边框，文字无独立背景，三点按钮无边框和外部间隙。点击条目打开项目，点击三点仅展开菜单；保留至少 48dp 菜单触区、单行省略及独立无障碍描述。

修改既有欢迎页回归，检查共同容器与背景、无菜单外边距、长名称布局和打开/菜单动作隔离；继续运行全部项目入口与导入导出原聚焦回归。本轮 53 项重新执行全部通过，APK 在本地重新编译，全部新来源散列匹配。此前 4 项工具栏主题夹具限制仍保留记录，本轮未再次运行该额外测试类。

## 提交推送授权

用户本轮明确要求推送全部代码；之前未推送的状态为历史验证时点记录。当前圆角调整及最终 APK 验证参见 `../../halve-termux-ui-corner-radii/evidence/verification.json`。设备安装验收和产品一致性仍 Pending。
