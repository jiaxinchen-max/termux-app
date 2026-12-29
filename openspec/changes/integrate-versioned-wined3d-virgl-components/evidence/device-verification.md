# 已安装 APK 的模拟器验证（含后续复验）

## 设备及构件身份

- 模拟器：`120.24.191.156:8055`，Android ARM64，包名 `com.termux`。
- 用户已安装的 APK 实际 SHA256：`fa91e0e7e3f8c19714e417f3edb9fe051703884725238b588819f82b17498fed`，与上一轮交付一致。这是早期构件；后续手动覆盖安装及其核验见下节。
- 小米 11 的包更新时间仍为 `2026-12-18 01:09:01`，未安装此次 APK，本轮仅查询状态，没有更改游戏或驱动。
- 新增的界面修正构建 SHA256：`c80a67613324968e21a813a9e70ab391655fd86d5fa0481fa49fd2093f89b9ea`。这是当时的验证边界；后续准确构件身份见下节。

## 实际 UI / 安装结果

用独立临时游戏 `opengl-verification` 进入真实运行参数页面，未启动游戏、Wine 或创建 prefix。

- WineD3D 版本页显示 8 个独立候选及内置选项。
- VirGL 页面包含 Mesa client / Renderer server 两级版本入口。
- Mesa 版本页显示 4 个候选；服务端显示 3 个候选及自动选择项。
- WineD3D 10.0 经真实 UI 完成下载、摘要校验、zstd 提取及激活；发布目录含 system32/syswow64 各 9 个 DLL。
- VirGLRenderer 1.3.0-3 经真实 UI 完成官方 deb 下载、摘要校验、提取及私有激活。
- Mesa 24.0.0-devel 首次安装因缺 7zip 明确失败，未伪报已安装。通过官方 APT 仅补 7zip 后，从 UI 重试成功，发布私有 libGL/libglapi。
- 使用所交付的生产 `opengl_runtime.sh` 启动实际安装的 1.3.0-3 服务端，观察到进程存活与 vtest socket；退出清理自有 PID/socket/锁。
- UI 安装日志及 UIAutomator 记录保存在同目录 `device/`。

## 设备检查发现及修正

- 旧 VirGL 客户端选项无条件显示“已安装”：改为按对应后端实际客户端文件判断；缺失时不放入已安装组。
- 进入另一图形家族版本页时，Turnip/DXVK 被误报为缺失的 VirGL/WineD3D 版本：版本页只保留属于本家族的当前选择，仍保留同家族缺失版本诊断。
- 聚焦 Java 回归 47 项通过（termux-ui 44，app 3），含本家族/跨家族显示策略及两后端精确配置文件保存读取检查；无失败、错误、跳过。此前 8 项 shell 检查仍适用，当时未改shell；后续10项回归见下节。
- 修正后 assembleDebug、v1/v2 签名、无 testOnly 及无 Python 字节码资产检查通过，文件名保留不变。

## 真实 GL 与边界

核心环境经真实 UI 完成从网络安装，任务 `0986ab15-f909-43cc-955b-0fb00a51d9e3` 成功，固定摘要 libsensors 与 UTF-8/GBK locale 均准备成功。

GLIBC / Mesa 24.0.0-devel / VirGLRenderer 1.3.0-3 实际创建 OpenGL 4.3 上下文，renderer 为 `virgl (LLVMPIPE (LLVM 21.1.8, 128 bits))`。宿主是软件渲染，不能外推小米 Adreno 的性能或游戏兼容性。

第一次真实加载发现绝对 DT_RPATH 抢先加载全局 libglapi。已在生产 Java 提取链加入有界动态表规范化，只把 RPATH 标签改为 RUNPATH；4 个真实客户端经原始摘要、生产提取和 readelf 检查通过。新增越界动态表不写文件、重复执行幂等及旧不可变目录保留回归。安装路径后缀 runpath1 避免复用旧缓存，旧 RPATH 载荷明确要求重新安装。

第二次实际 GL 探测使用生产 Java 类生成的规范化载荷，放在隔离 cache 下，loader 的真实输出指向同包私有 `normalized/libglapi.so.0`，GL 上下文仍成功。详见 `device/real-gl.log`（修正前）和 `device/relocated-real-gl.log`（修正后）。没有把该临时目录伪装为 APK 已完成安装的新收据。当时原客户端尚未重装；后续已通过实际UI重装runpath1布局。

临时测试游戏记录、cache 载荷、传输文件和本测试拥有的 display 77 / vtest 进程、socket、锁均已清理；保留已安装核心与 3 个组件。
此前尚未运行PRoot，后续GL验证见下节；游戏矩阵未通过。配置精确保存目前由实际 Java 文件仓储回归验证，未以设备 UI 的草稿选择冒充持久化成功。


## 后续用户手动安装与PRoot复验（2026-12-18）

用户手动安装后，通过`pm path`和设备`sha256sum`核实实际APK为`1d7cacaf3f15a98eda4b37046551fd656dffc238c05f833b94c7ca4cdd37c1e2`，与上一轮交付一致。本轮未执行APK安装命令。实际UI进入PRoot测试配置并选择“Save and prepare”。

- PRoot核心网络安装成功，组件任务`34f9515c-36f7-49da-b7b6-4ec263b8ee4d`；保留原始任务证据。
- Mesa24通过实际APK UI重装后，新目录为`v1-0a337e66d33d-runpath1-c4749d27-4d19-43f6-9f78-179e47714939`。
- 旧准备任务`setup-9dfa2947-24b6-44cd-bf40-9bd69ad047ea`因最小guest没有apt失败。v13镜像合同禁止设备端guest安装包，因此修正为随APK携带已核验原始glxinfo，绑定诊断目录并使用guest loader检查闭包。
- 本轮实际配置准备`setup-cea74ca4-ef82-4540-b5e6-e3194bbfbb6b`达到SUCCEEDED；配方摘要`c68a344ee3408e905d5ad00f4b87499dc099fb65fe7fb9de75722f9dfbe267a8`，恢复1948个独立文件（约867517062字节）。私有libGL/libglapi均来自所选guest绑定，未调用guest apt/dpkg。

随后实际APK启动在GL探测失败：原始glxinfo的PT_INTERP为Termux专用路径，guest直接执行返回No such file。通过显式`/lib/ld-linux-aarch64.so.1`执行保留原字节的工具可创建真实上下文，故修正启动脚本；没有额外绑定整套宿主GLIBC。

使用从最终源码提取的真实生产callback，以及字节一致的完整生产启动器（SHA256 `00e9833b7ad43974ffa133cb441a953372bbebbca4e63dcc39538758cbddc860`），在自有测试spec下各自验证成功：Mesa24 + VirGLRenderer1.3.0-3，OpenGL4.3，renderer `virgl (LLVMPIPE (LLVM 21.1.8, 128 bits))`。PRoot的真实GL通过；该结论不扩展为所有Wine/游戏通过。完整日志为`device/proot-real-gl.log`、`device/proot-e2e.log`及事件文件。

完整启动器继续运行真实Wine记事本后，在ntdll.dll的.text/.hexpthk设置执行映射时失败，并触发virtual_setup_exception栈溢出，最终wine_exit_nonzero/1。没有已核实的首帧。仅调整自有测试prefix的ntdll执行位后复测同样失败，已恢复0600；日志的noexec疑问尚不足以确认挂载根因。该阶段未改Wine业务代码，未启动用户游戏；后续真实App复验已成功，见下节，旧失败不能作为APK缺陷结论。

本轮保留隔离`opengl-proot-verification`记录及准备好的prefix供复现；原占位exe已替换成该prefix的真实记事本。测试自有display77/display0、vtest/socket/锁和临时启动器清理完成；保留已装核心/组件。早期fixture清理结论仅指早期GLIBC测试。

最终修正APK：`408156cd616ae15e681ebb0c0f7a51debd712046c483d6c8f1a1cf7f963aa520`，50708568字节，文件名不变；v1/v2签名、无testOnly、无pyc/pyo、打包资产与源码一致均通过。47项Java和10项脚本回归通过，这是当时的边界；后续用户安装最终408版并通过首帧/输入/退出测试，见下节。独立Box64 WineD3D及小米游戏矩阵仍未验证。


## 最终408版真实App启动复验与先前结论更正

用户再次明确手动安装完成，并提醒Hangover是ARM架构Wine。设备base.apk实际SHA256为`408156cd616ae15e681ebb0c0f7a51debd712046c483d6c8f1a1cf7f963aa520`，与最终构件一致。本轮没有新建APK或修改业务代码。

模块头检查：Wine Unix ntdll为ELF AArch64（183）；system32/ntdll.dll、记事本及Hangover控制器DLL为PE AArch64（0xaa64）。前缀和运行时ntdll摘要同为`415693140959321a1ac119ab64ab9653efb0637692cdc00525f66d9d0ab67a57`。桥接exe为AMD64（0x8664），这本身不能认定为混装：真实日志记录Hangover启动ARM64EC FEX，且桥接后记事本实际运行成功。没有把独立AMD64 WineD3D注入Hangover。

通过真实APK UI：打开Termux，PRoot测试项 -> Edit -> Launch program。任务`launch-ecf4c704-1815-4099-934a-7128da990fed`达到RUNNING，displayConnected=true，firstFrameAt=1797608056256；生产日志记录所选Mesa24/服务端1.3及OpenGL4.3，renderer为virgl(LLVMPIPE)。截图清晰显示中文记事本；键盘输入`PRoot_ARM64_OK`在编辑区可见。通过会话菜单Exit -> Exit program退出（仅丢弃自有测试文字），任务达到CANCELLED/COMPLETE，相关Wine/PRoot/VirGL/X11进程及vtest/socket/锁均清理。保留隔离fixture，无用户游戏/文档被更改。

更正：早期通过`run-as`启动完整脚本的失败不等价于真实App链路失败。实际App和其Wine进程的SELinux域为`untrusted_app_27`，run-as为`runas_app`；差异已观察，但尚未单独跟踪内核errno，不把具体机制写成已证实。最新真实App的Hangover显示、输入及安全退出已经通过，无需因早期调试域失败去更换为x86 Wine、修改ntdll或放宽SELinux。

证据：`device/hangover-architecture.json`、`device/launch-ecf4c704-1815-4099-934a-7128da990fed.*`、`device/hangover-installed-ui.png`、`device/hangover-input.png`。任务12的有界模拟器验证完成；独立Box64 WineD3D、其他客户端/服务端版本、小米硬件和游戏仍未测试。产品验收/文档一致性仍Pending，未提交、推送或归档。
