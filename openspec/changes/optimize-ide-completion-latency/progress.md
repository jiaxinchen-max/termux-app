# 自动补全优化进度与待办

更新时间：2026-12-08。用户已授权本次源码提交和推送，目标为 `master-x11-submodule-tmp`。本次交接保存源码和验证证据，完整优化仍待组件构建与设备验证；不归档本变更。

## 已完成

- 定位补全延迟来源：全类库静态成员索引同步构建、普通输入导致索引失效、默认等待 2 秒、完成结果依赖轮询、语言进程频繁冷启动及重复完整性校验。
- 恢复当前已发布 Java v33 对应源码，避免在过时源码上优化；751 个上游固定文件的清单与摘要校验通过。
- 将静态成员索引移到独立后台线程；普通输入复用索引，类库变化重新建立，关闭会话时取消并回收。索引未就绪先返回快速候选，就绪后刷新当前输入的候选。
- 默认补全等待改为 300 ms，保留开关及已保存的自定义值；后台结果完成即通知界面，过期响应不展示。
- 增加受控预热和热进程复用，淘汰排队中的过期请求；暂停、关闭工程及停用补全时仍执行取消与资源回收。
- 缓存已成功完成的组件校验；文件身份、状态或固定版本改变时重新校验。
- 113 项宿主 Java/资源单元测试通过，0 失败、0 跳过；覆盖调度、候选刷新、预热、取消、进程回收、校验缓存失效及工程关闭。108 个已自审文件的摘要在交接前复核一致；排除逐字保留的上游源码及原始日志后，暂存区空白检查通过。
- 完整远程 Java 构建源码包已检查，包含格式化适配文件及依赖源码。源码包生成不代表已编译。

## 当前限制

编译机 `120.24.191.156:6013` 在 FRP 客户端重启后的 SSH 及 TCP 检查中仍超时；同主机 `8057` 端口可连。只能确认本环境到 SSH 端口不通，尚无证据确定是否被封禁、认证失败或构建机停机。

项目要求独立组件在远程构建，未使用本机编译绕过。新后台索引组件尚未编译或执行组件测试，因此现有 Java pin 保持 v33，不能将本次源码优化描述为已经在 APK 中完整生效。

宿主测试跳过 CMake/NDK 任务，不等同完整 APK 构建、真机验收或新 Java 组件测试。仓库缺少 Harness 基础脚本及 OpenSpec CLI，未通过 Harness strict gate。源码评审为直接自审；最终产品文档、一致性验收和归档保留待办。

恢复的上游源码保留原有 CRLF 行尾，原始构建日志保留 Gradle 的行尾空格；默认暂存区空白检查会报告这些原始格式。它们未被重新格式化，以保持上游锁摘要及原始证据一致，检查范围和结果见 `evidence/whitespace-check.json`。

## 后续待办

1. SSH 恢复后，按 `tools/ide/README.md` 核验可信主机密钥、认证及 JDK17/内存/磁盘，再执行：

   ```sh
   python3 tools/ide/remote-component.py --component java --probe-only
   python3 tools/ide/remote-component.py --component java
   ```

   必须执行新增 `JavaBackgroundIndexTest` 和既有组件回归，保留测试数量、跳过项目及构件摘要；构建失败时修复并重跑，不能把宿主测试当作组件测试。

2. 取回并打包新 Java JAR 与对应源码，预留下一版本 v34；确定新构件摘要后，配套重建模板组件及其依赖身份。模板校验要求 Java/XML/Tooling 摘要与宿主一致，不能只更新 Java pin。匹配的模板 v2 对应源码下载地址：

   `https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/androidide-templates-source-d84e7968502bdef2b8129c2341f89bb1715bfdc75b99a075f0b6289631c24f64.zip`

   该模板源码 ZIP 的 SHA256 为 `499056c745bd0c441e3bc5dfbbd904cfc029eedded19ab2867eb9e926ece4f93`；其中包含独立构建脚本、依赖锁与打包脚本。重建时需要同步依赖锁、manifest 和交付源码，验证实际新建工程。外部发布组件资产仍需用户明确授权。

3. 使用新构件在同一设备、相同 JVM 参数和输入序列下复测首次与连续输入；验证索引未就绪时快速返回、就绪后静态候选保留、切换工程及后台返回资源回收。调查对照只是关闭静态搜索的旧组件数据，不能作为优化后性能数据。后续 APK 安装或部署仍需明确授权。

4. 确认全部组件与宿主配套后更新 pin，完成 APK 构建、新建工程回归和 UI 端到端验收。用户接受后再更新 `docs/product/android-development.md`、完成一致性复核及归档。

## 交接证据

`evidence/` 保存宿主测试摘要、JUnit XML、最终宿主测试日志、上游锁校验、源码恢复清单、静态索引优化相对 v33 的差异、原始设备调查记录和 SSH 超时日志。`evidence/hashes.json` 为本次源码及证据快照的 SHA256 清单，不包含该清单本身。

调查记录均为优化前数据：`System.out.pr` 首次约 7.45 秒；`ArrayL` 首次约 40.03 秒，继续输入 `ArrayLi` 约 24.20 秒。它们来自模拟器组件 RPC，未包含 IDE 界面展示时间，也不代表小米 11 的精确耗时。

宿主测试可按摘要中的 13 个测试套件重跑：

```sh
./gradlew --no-daemon --offline --max-workers=2 \
  -I openspec/changes/optimize-ide-completion-latency/evidence/host-java-resource-only.gradle \
  :termux-ui:testDebugUnitTest --tests '<测试套件完整名称>' --console=plain
```

运行环境须准备 JDK17、Android SDK 及本地 Gradle 依赖缓存；此 init 脚本仅用于宿主单元验证，不能用于声称完整原生构建通过。本地详细调查附件位于工作区 `artifacts/ide-completion-latency-20261208/`，不作为其他机器恢复工作时的必需输入。

## 本机接续验证（2026-12-08）

6013 恢复认证后，Java v34 的 225 项测试和模板 v3 的 5 项测试通过。两组 JAR、源码 ZIP 和配置从干净源码离线复现一致。JDI v1 使用相同远程 JDK17 打包，启动握手及源码复现通过。九份新资产已公开发布并匿名核对摘要，宿主配置已同步。宿主 APK 保留 JDI 协议类，JDI 实现由基础工具链或首次 Java 调试按需准备。

在切换设备前，同一台 5556 用本机 ADB 测得 v34 索引未就绪时仍返回成员候选，就绪后返回 `Objects.requireNonNull` 静态导入，两个版本的进程和临时目录均已回收。由于 5556 的 qemu 子进程异常，该数据仅作初测。后续统一使用本机 5554。

最终 ARM64 APK 首轮组装时，macOS 无法创建 `ndk-build` 进程。经用户授权关停 5556 后，其 2,348 个僵尸子进程全部回收。ARM64 主包和测试包组装、16 项定向宿主测试、签名及按需组件边界检查通过。主包已直接安装到本机 5554。

5554 的同 JVM、同 API 34 SDK、同输入序列 RPC 对照中，`System.out.pr` 首次请求 7.74 → 5.27 秒，`ArrayL` 955 → 97 ms，继续输入 `ArrayLi` 906 → 121 ms。JVM 冷启动和元数据读取另计，单轮数据中该阶段 v34 更慢。v34 在索引未就绪时返回普通候选，索引就绪后保留预期静态导入。补全界面经隔离工程及受控模型验证点选、Tab、单步撤销和磁盘源码保留。[接续验收记录](evidence/resume-verification.json)

5554 另外通过宿主启动、JDI 按需下载与 native JDK 握手、八套模板缩略图、Java 和 Compose 工程生成。模板测试已接入当前的 Android/Linux 类型选择和项目关闭确认。主包和测试包安装 SHA256 对照一致，临时工程和基准文件已清理。交付包为 `build/ide-delivery/termux-app-androidide-arm64-debug.apk`。
