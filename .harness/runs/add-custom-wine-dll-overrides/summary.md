# Function Library 支持自定义 DLL

已实现自定义名称、加载顺序、编辑和移除。列表和编辑回显使用大写模块名并省略后缀。自定义配置随游戏保存，同名策略优先且保留固定组内其他 DLL 的策略。

12 项 Android 聚焦测试和 19 项 Python 启动脚本检查通过，覆盖编辑、保存和重开、删除、逐游戏隔离、启动配置传递、三个后端的合并结果及 Hangover 控制器限制。8055 已用 Termux 自带的 awk 执行合并逻辑并核对环境变量和拒绝场景。新版 APK 的界面和实际 Wine 进程回归待装包。

ARM64 APK 构建成功，已核对启动脚本和自定义 DLL 代码均随包打入，签名与 8055 上一版一致，未设置 testOnly，6 个复用原生库与上一版的哈希一致。APK SHA-256 为 `f9c76ae7a3a19d910fdf7417590650e01cdf15900a9eeb36cbd9901e5b9da7c9`。

用户将入口文案改为「添加函数库」（Add Function Library），并指定为整个页面的最后一行。两项 Android 界面测试再次通过，覆盖空列表、添加后、重开及删除后的位置，确认中英文文案。更新后的 APK 已核对签名和打包资源，原生库与 DLL 启动脚本均与上一版一致。新版 APK SHA-256 为 `c168410c08f6f574e570511619d031462fba75bfd2d1e0b2aa49fdb28eee3817`。

函数库移除 XInput 和 DirectInput 启停设置，保留 DLL 加载顺序。当前格式的配置字段缺失或无效时，「高级」只显示对应的修复项，设置有效值后隐藏。7 项编辑 UI 和 3 项控制器配置测试通过。另有 5 项运行抽屉测试在 `GameSessionActivity.onCreate()` 加载 `local_games_background.xml` 时失败，异常显示 `<item>` 缺少 `drawable`。测试证据位于 `build/agent-tmp/function-library-controller-separation/`。运行抽屉和实际 Wine 进程仍待装包验证。

修订版 ARM64 APK 已编译，签名与上一版一致，清单未设置 `testOnly`，6 个原生库和 4 个 DLL 相关脚本逐文件比对一致。APK SHA-256 为 `b4036ac935963b6a56252d6d29064a15be2b9c585445f253bb93f30420702f8b`。

用户批准在 8055 覆盖安装，安装后的 APK 哈希与交付包一致。函数库保留 DirectInput 和 XInput 的加载顺序，新增、保存后重开及删除测试项后，Add Function Library 始终位于列表末尾。Native Wine 桌面正常出画面，`explorer.exe` 和 `wine-bridge.exe` 的 `WINEDLLOVERRIDES` 均包含测试条目 `idapverify=builtin`。运行抽屉的两个启停开关分别切换并独立保存，测试后已恢复原值、退出测试会话并删除临时 DLL 条目。证据位于 `build/agent-tmp/function-library-controller-separation/emulator-8055/`。PRoot Wine 和 Hangover 的应用端启动验证仍待完成。
