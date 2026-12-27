# 验证与交付

## 已执行结果

| 验证 | 结果 | 证据（工作区 task-state/add-agent-message-session-fork/） |
| --- | --- | --- |
| Java 聚焦回归（10 个套件，最终源码） | 91 通过，0 失败/跳过 | java-tests-final.log、java-results-final.json |
| Node 全部 Agent 回归（最终测试） | 144 通过，0 失败/跳过 | node-all-final.log |
| 固定 SDK + 本地 mock HTTP | 创建零请求；新发送一次实际请求，只含截点内历史，不执行历史 write | test-session-fork.mjs 真实 SDK 场景、node-all-final.log |
| 模拟器 ARM64/Bionic Node | 17 通过，0 失败/跳过；使用设备既有固定 SDK | emulator-node.log、emulator-fixture.json |
| 存储最后调整后的单独复测 | 8 通过；随后含新增超限场景的全部 91 项再次通过 | java-store-final.log、java-tests-final.log |
| 本地 ARM64 主 APK 与隔离 instrumentation 构建 | 通过 | apk-build-focused.log |
| 主 APK 对齐、内容一致、原签名、无 testOnly | 通过 | apk-packaging-proof.json |
| 匿名完整下载 | HTTP 200、APK MIME、ZIP 完整、字节数与 SHA256 相同 | apk-delivery.json |
| git diff --check | 通过 | 最后交付检查 |

核心范围包括：首条 user、assistant 逻辑消息、多条并行工具交换、截点内计划/未来标签排除、真实历史工具不重放、源日志不变、附件及预览在源删除后可读、图片摘要/符号链接拒绝、源锁冲突/活动会话变化/取消/写入失败清理、附件超限和多字节元数据超过读取合同不发布、本轮完成即可分支及历史刷新锚点。

## 未完成和环境边界

模拟器独立界面测试已编写并成功编译，但 `adb install -r -g` 超过五分钟无返回，随后 `pm path` 与 40 秒只读健康检查均超时。已仅停止本任务传包客户端，没有重启设备、ADB server 或 force-stop 主应用。两个 instrumentation 用例未运行，不记为通过。清理本任务 Node 临时夹具的有界 ADB 命令亦超时，清理结果未确认；路径与结果记录在 `emulator-cleanup.json`，未操作其他目录。主应用完整成功分支、实际旋转提交边界和手工长会话交互仍待安装后验收；Java 视图与事务测试不能代替该验收。

最初完整库 instrumentation 编译另有已有阻碍：`IdeEditorRestoreTest.java:107,135` 引用不存在的 `R.string.ide_tools`，测试依赖含重复 `META-INF/versions/9/OSGI-INF/MANIFEST.MF`。本次通过仓库外 `device-test.gradle` 仅构建本功能及既有 runner/application，排除测试打包重复资源；未修改无关测试或依赖。

仓库缺少 Harness 引导、规则、strict verifier、OpenSpec CLI 和基线 specs；严格门禁不可用。实现审查为直接自审，非独立审查。产品文档及一致性保留 Pending，未归档。

## 交付与授权

主 APK 仅交给用户手工安装，未安装到用户设备；没有 stage、commit、push 或子模块改动。

- 文件：`artifacts/apk-download/termux-app_apt-android-7-debug_arm64-v8a.apk`
- 字节数：55591561（约 53.02 MiB）
- SHA256：`9009dd1ed89d1324ffd44efabfe9a914a6419bffc27da7abf41e39da5ab07c5f`
- 下载：https://de.shopee.io/api/platform/file/v1/objects/skynet-platform/95207c142a9046b8a0a58476d2990782.apk
