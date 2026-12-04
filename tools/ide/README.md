# IDE 组件远程构建

组件编译、组件测试和源码复现使用 `builder@120.24.191.156:6013`。SSH 失联时每五分钟重试，JDK、内存或磁盘检查通过后再启动任务。独立组件禁止使用本机 Docker、Colima 或本机编译。7013 用于 termux-packages。

先建立 SSH 认证连接；密码只交给 SSH，不写入脚本或仓库。可使用短时 ControlMaster，示例：

```sh
ssh -M -S /private/tmp/termux-ide-ssh-6013.sock -o ControlPersist=600 -p 6013 builder@120.24.191.156 true
python3 tools/ide/remote-component.py --component xml --control-path /private/tmp/termux-ide-ssh-6013.sock
```

如果使用单独的 known_hosts 文件，同时传入 `--known-hosts`。远程 JDK 默认是 `/home/builder/ide-component-builder/tools/jdk-17.0.10-corretto`，可通过 `--jdk-home` 指定；必须是 JDK17。
仅检测就绪状态时添加 `--probe-only`，不会上传源码或构建。内存检查同时考虑容器 cgroup 限额。

远程脚本先检查 Linux/JDK17、至少3GiB空闲磁盘和3GiB可用内存，再上传经过上游锁校验的最小源码包；使用单次 Gradle 进程、最多2个 worker、1536MiB堆执行组件测试与 serverJar。通过后取回 JAR、日志及测试报告，核对传输摘要。失败时保留远程任务目录，绝不执行本机编译。Java 组件中的 Android SDK 测试需要远程另行准备平台文件；报告会保留跳过数量。

本机只准备源码包、接收/校验已编译产物及执行 APK 宿主工作。`remote-component.py` 不更新宿主 pin，也不发布资产；`package-java-component.py` / `package-xml-component.py` 仅对已编译 JAR 生成交付包和对应源码。

XML 与模板共用宿主 Tooling、Java 和 XML 的组件配置。更新这些配置前，先重编依赖组件并核对 JAR 清单中的依赖摘要。

macOS 宿主测试使用已发布、SHA固定的 JAR：

```sh
python3 tools/ide/fetch-components.py
./gradlew :termux-ui:testDebugUnitTest --tests 'com.termux.ui.ide.*'
```

这些测试不再依赖任何组件 serverJar。普通 APK 仍可在 macOS 构建。根 Gradle 任务图会在执行前阻止未经远程构建标记的原生组件编译/测试；不要在本机设置 `TERMUX_IDE_REMOTE_BUILD` 绕过保护。

## 本地安装与设备回归

后续纯Java语言/代码生成功能的设备用例优先复用 `openspec/changes/port-complete-androidide/evidence/java-validation-fixture.json` 记录的隔离验证项目及其真实模型。先用 `IdeProjectModelStore.readForLanguage` 校验当前配置指纹和工具链，再直接使用；仅在源码草稿追加测试类，不改配置或保存原文件。不要在每轮删除有效验证项目/模型后重新冷同步。若模型失效，重新同步该隔离项目；不得手写/伪造模型或改动原用户工程来绕过检查。验证数据可在剩余Java生成/重构迁移结束后清理。

本地 APK 安装使用 `python3 tools/ide/adb-run.py --serial <已确认设备> --timeout 120 install -r <apk>`。安装前执行 `python3 tools/ide/verify-host-apk.py <apk>`，检查实际 DEX 类定义、宿主必需的 Guava JRE 文件 API、固定组件 pin 及 JVM 服务隔离。设备命令和 instrumentation 使用同一执行器。每次只运行一条命令，shell 禁用 stdin 和 PTY，并在设备端限时。命令完成、超时或取消后，宿主回收该次 ADB 客户端再释放设备锁。

需要确认正在执行的 instrumentation 卡在哪一步时，用 `python3 tools/ide/adb-run.py --serial <已确认设备> --timeout 12 --diagnostic shell logcat -d -t 1000 -v threadtime 'TestRunner:I' 'ViewInteraction:I' '*:S'`。将 Android 测试时间戳与 IDE 作业日志对照，重复验证时优先复用已同步的隔离工程和有效模型。

宿主 Guava 维持原来的24.1-jre；索引适配只使用兼容的ImmutableSet接口。禁止将宿主依赖解析到删除MoreFiles/RecursiveDeleteOption的Android变体。app/src/androidTest中的启动与语言界面测试使用真实TermuxApplication和实际下载的native组件，避免仅用测试Application掩盖启动崩溃。

任务/变体设备回归位于 `app/src/androidTest/java/com/termux/app/IdeGradleUiTest.java`：创建独立模板项目，运行原 tooling 同步、通过菜单切换 release、构建 release APK、筛选执行自定义任务、取消以及确认期间配置变更拒绝。需要设备已有 native JDK/SDK 和 Gradle/AGP 缓存；不使用模拟模型。测试结束删除独立项目，保留作业日志/产物供审查。

## SSH主机密钥与连接

容器重建可能更换SSH主机密钥。仅在指纹通过可信来源核验后更新任务独立known_hosts，不关闭StrictHostKeyChecking。诊断时分别区分TCP超时、主机密钥拒绝和密码认证失败；不能把一次连接失败表述为构建机停机。本机已观察到交互PTY/空会话模式超时而普通远程命令可握手，任务使用系统SSH、IPQoS=none、显式远程命令和已认证ControlMaster连接。remote-component.py/scp统一传入IPQoS=none，密码只通过非回显输入交给SSH，临时认证通道在成功后删除。

LogSender Android客户端在6013使用`third-party/androidide-logsender/build.py`及`tools/ide/linux-subreaper.py`编译，禁止本地组件构建。`package-logsender-component.py`只包装已验证AAR/对应源码ZIP/固定配置，不编译或上传；`fetch-components.py --logsender`可取固定AAR到AndroidTest消费缓存。宿主只包含pin/许可，客户端仅进入启用注入后的调试应用及隔离测试APK。远程Gradle构建/源码复现统一经Linux子收割器监督，避免容器PID1无reaper时积累新的Java僵尸条目；它不会清理先前已被PID1收养的记录。
