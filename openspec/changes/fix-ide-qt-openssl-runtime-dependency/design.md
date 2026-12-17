# 技术设计

## 定向同步

沿用 `prepare_linux_native` 的现有分支：将 `openssl` 明确列入 Qt 配置的安装依赖列表，覆盖全新安装和不可用环境修复；Qt 运行时正常而仅缺 Vulkan 头文件时仍将列表缩减为头文件。运行时不可用时先读取 Qt 版本并保留 `+termuxkwin` 拒绝覆盖保护，之后才将依赖交给 APT。APT 按现有配置源选择版本及兼容包，不写死 ABI 版本、不使用伪兼容软链接、不引入全量升级。

健康环境直接复用，不刷新索引。只在用户主动准备时安装；`check-linux-native` 和构建检查不维护包。继续使用 `--no-remove`、保留配置、严格索引刷新和阶段失败即停止，安装后必须再次真实执行检查。

## 可读诊断

`check_qt_runtime` 对缺少的 Qt Widgets 配置、主题插件、uic 文件输出具体路径；执行 uic 时捕获版本命令输出，成功保持安静，失败输出工具路径和原始诊断。准备分支的第二次内部分类探测静默，避免同一错误连续重复；最终校验仍暴露真实错误。诊断不执行包维护、不读取工程内容。

## 验证与风险

链路为 `IdeActivity.confirmPrepareTools` → `runLinux("prepare-native")` → `IdeBuildService.executeLinux` → 从 APK 复制生产 `ide/toolchain.sh` → `prepare-linux-native qt6`。Agent 的 Linux `prepare` 也映射到该入口。全新安装回归使用原有 OpenSSL 但尚无 Qt 的环境，只有 APT 安装参数包含 OpenSSL 后 Qt 的模拟加载器才可启动；随后检查、重复准备不得再访问包管理器。还需验证先启用 X11 源再安装 Qt/OpenSSL，以及刷新源失败后不能进入后续安装。

真实脚本隔离测试覆盖旧 ABI 故障、定向选择 OpenSSL、重复准备无包操作、仅缺 Vulkan 不升级 OpenSSL、APT 刷新和安装失败传播、虚假安装成功后的真实校验以及定制 Qt 保护。使用聚焦 Java 测试编译和现有 Gradle 测试运行；运行 shell 语法检查。

8055 上先部署脚本到应用的临时验证目录，不替换 APK 或历史任务脚本；运行修复后生产脚本准备，再验证 uic/moc/rcc。独立 Qt Widgets 示例启用 AUTOMOC/AUTOUIC/AUTORCC 并经 CMake/Ninja 编译，触发真实生成器。临时文件均在项目或应用的 build 目录。小米11保持关闭，用户工程不覆盖。

仓库缺少保护路径清单，不能声明策略门禁通过；改动仅本地脚本与测试，没有 JNI、签名或构建配置改动。源码回滚撤销差异；包管理器保持其真实状态，不自动降级共享库。
