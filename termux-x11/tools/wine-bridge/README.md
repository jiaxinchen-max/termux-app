# wine-bridge

可维护的Wine侧启动和进程／键鼠桥接，Windows x86-64 PE程序。供Native、PRoot、Proton和Hangover启动链加载，不是Linux glibc或Android ELF。游戏手柄DLL直接访问Android，桥接程序不代理手柄接口。

## 构建

依赖MinGW-w64的x86-64 GCC及binutils：

```sh
sh termux-x11/tools/wine-bridge/build.sh /tmp/wine-bridge-build
```

输出`wine-bridge.exe`、完整PE、独立`wine-bridge.debug`及编译器版本。运行PE不包含调试符号，PE时间戳固定为零。验证后的运行PE复制到`termux-x11/src/main/assets/wine-bridge.exe`。APK不打包完整PE或调试符号。

```text
wine-bridge.exe [/dir DIRECTORY] [/affinity HEXMASK] [/borderless WxH] PROGRAM [ARGUMENTS...]
wine-bridge.exe /desktop-service
```

目标先挂起创建，加入Job并设置可选亲和性后恢复。普通模式通过Job完成端口等待目标及派生进程全部退出；EXIT或桥接关闭时清理所属进程，没有运行超时或旧程序回退。返回根目标退出码；参数错误为2，准备失败为3，创建目标失败为4。

纯桌面由 `explorer /desktop=shell,WxH C:\windows\wine-bridge.exe /desktop-service` 启动。服务不创建游戏进程，随桌面owner退出或EXIT结束；允许同一Wine server内、同一Windows桌面的用户启动程序接收文字。普通程序启动仍只允许所属Job内的前台窗口。Hangover继续通过原翻译链运行AMD64桥，不能把它当成ARM64 builtin DLL。

`/borderless` 仅供关闭虚拟桌面的程序直启使用。尺寸必须为 `1..32767` 的两个十进制整数，以小写 `x` 分隔。桥接每250毫秒观察所属Job中的可见主窗口，候选稳定500毫秒后去边框，保留原客户区并将其放在root原点，由Android统一等比居中显示和输入；菜单对象保持原样，将菜单等非客户区移出显示范围。跟踪派生进程与替换窗口，不依赖Linux窗口管理器。排除owner窗口、工具窗口和标准对话框，不调整无法证明归属的窗口。拒绝几何调整时有界重试并恢复装饰，保持原客户区大小。不增加UDP请求、不改写prefix注册表，也不替代游戏自己的独占全屏设置。

无桌面模式下，根目标已退出且所属Job连续1500ms只剩Wine系统目录中的辅助进程时，关闭所属Job，让启动脚本完成清理并发布终态；保留根目标退出码。允许识别的辅助程序为Windows目录下system32/syswow64中的explorer、conhost、services、winedevice、rpcss、plugplay、svchost。查询失败或仍有其他后代进程（包括隐藏、最小化、无窗口、其他目录下同名程序）时继续等待，不依据窗口消失判定退出。普通/纯桌面模式不采用此规则。

窗口位置与样式使用临时所有权属性标记，切换主窗口或关闭策略时只恢复仍有相同PID、Job与属性的窗口，避免句柄复用后修改其他窗口。Hangover仍通过既有翻译路径运行此AMD64启动EXE，不安装或替换ARM64 Wine的builtin DLL。

无桌面时，桥接在所属主窗口首次稳定或替换后有限尝试激活，保证前台输入不依赖第一次点击；不持续抢焦点，不抢占所属模态窗口或无关程序。几何调整本身继续使用不激活标记。

## 协议

仅监听`127.0.0.1:7946`，仅接受Android端口7947的64字节小端报文。编码见`protocol.c`，与Android `WinHandler`相同，不能按统一长度头解释所有命令。支持INIT、EXIT、EXEC、KILL_PROCESS、LIST_PROCESSES／GET_PROCESS、SET_PROCESS_AFFINITY、MOUSE_EVENT／CURSOR_POS_FEEDBACK、KEYBOARD_EVENT、BRING_TO_FRONT。未知、截断及超长请求拒绝执行并保留诊断；后续合法请求仍能处理。UDP EXEC的文件名与参数合计最多51字节；命令行启动不受此UDP限制。7948／7949不属于本程序。

Unicode文字扩展见 `text_protocol.h/.c`，不改变上述命令。版本1命令32..37依次是HELLO、BEGIN、DATA、COMMIT、ACK、CANCEL。64字节头依次为 `uint8 command/version/status/count`、`uint64 bridgeEpoch/clientId`、`uint32 requestId`、`uint16 total/offset`、`uint64 foregroundHwnd`、`uint32 foregroundPid`；40字节起最多12个UTF-16 code unit。一次最多512个unit，先完整收片、验证代理对和前台身份，再以 `KEYEVENTF_UNICODE` 成对注入。2秒未完成的组装清零。结果1表示完整注入、2表示拒绝、3表示不确定；完整注入不等于任意游戏编辑器已经收字。

Android异步等待确认，不在UI线程阻塞、不自动重投；确认丢失后保留内容让用户核对。桥保留16项结果和32个客户端的单调请求号高水位，缓存淘汰后仍拒绝重放；客户端身份表满则拒绝新身份。每次WinHandler生命周期复用同一客户端身份，关闭键盘不会消耗新身份。输入文字不写生产日志或持久化缓存。HELLO只用于版本/会话/前台协商，连接标识不是认证凭据。

## 验证

协议内存检查：

```sh
cc -std=c11 -O1 -g -Wall -Wextra -Werror -fsanitize=address,undefined \
  -fno-omit-frame-pointer termux-x11/tools/wine-bridge/protocol.c \
  termux-x11/tools/wine-bridge/tests/protocol_test.c -o /tmp/wine-bridge-protocol-test
/tmp/wine-bridge-protocol-test
```

同样使用ASan/UBSan编译 `text_protocol.c` 与 `tests/text_protocol_test.c`，检查文字协议的边界、失焦、代理对、去重、过期和取消。真实收字测试先编译 `tests/text_probe.c`（参数同下文probe），再运行 `tests/text_integration.py`（参数同下文integration，probe换为text-probe.exe）。它断言真实Win32 EDIT控件的UTF-16内容，覆盖纯桌面、桌面内程序、无桌面直启，包含中文、英文、标点、跨分片代理对和重复提交。不以SendInput返回值代替收字断言。当前主机验证为x86-64 Wine；设备Wine10的32位AkelPad、PRoot和Hangover仍需用户手动安装后验证。

真实Wine测试需要独立的已初始化64位Wine prefix和1024×768的Xvfb显示，端口7946／7947必须空闲。测试创建真实Windows进程及窗口；探针和结果不打进APK：

```sh
x86_64-w64-mingw32-gcc -std=c11 -O2 -g -Wall -Wextra -Werror \
  -municode -mwindows -static-libgcc -Wl,--no-insert-timestamp \
  -o /tmp/wine-bridge-build/probe.exe termux-x11/tools/wine-bridge/tests/probe.c -luser32
DISPLAY=:92 WINEARCH=win64 WINEPREFIX=/absolute/path/to/isolated-prefix WINEDEBUG=-all \
  python3 termux-x11/tools/wine-bridge/tests/integration.py \
  --wine /usr/lib/wine/wine64 --bridge /tmp/wine-bridge-build/wine-bridge.exe \
  --probe /tmp/wine-bridge-build/probe.exe --output /tmp/wine-bridge-results.json
```

集成覆盖参数／Unicode／目录、进程字段、亲和性设置及继承、窗口／真实输入、异常报文、端口冲突、UDP执行及终止、自然退出、快速启动器派生链、无关进程隔离、EXIT及失败退出。主机Wine通过不等于设备上所有运行时已经验收，Native Wine／Proton／PRoot Wine／Hangover仍需手动验证。

同一隔离环境下运行无边框回归（需先结束上述测试，避免7946/7947端口冲突）：

```sh
DISPLAY=:92 WINEARCH=win64 WINEPREFIX=/absolute/path/to/isolated-prefix WINEDEBUG=-all \
  python3 termux-x11/tools/wine-bridge/tests/borderless_integration.py \
  --wine /usr/lib/wine/wine64 --bridge /tmp/wine-bridge-build/wine-bridge.exe \
  --probe /tmp/wine-bridge-build/probe.exe --output /tmp/wine-borderless-results.json
```

无边框回归检查真实客户区与装饰、完整参数、边缘点击与键盘、对话框保留、无关进程隔离、尺寸变化和窗口重建、启动器派生、拒绝resize时的有界重试与非法尺寸拒绝。测试探针和调试资产不打进APK。

同一环境运行 `tests/x11_pointer_integration.py`（参数同无边框回归）可验证无桌面窗口的启动激活，以及通过 XTest 从 X11 侧发送的点击和键盘；它需要 libX11/libXtst，不能用 Wine SendInput 测试替代。主机通过仍不代表 Android 游戏实机验收通过。

`tests/program_exit_integration.py`（参数同上）使用真实Wine explorer残留复现等待问题，并验证无桌面自动结束/退出码47/所属辅助进程清理、普通桌面继续等待、派生游戏、最小化与无窗口进程、非系统目录下伪装辅助进程的保留。探针使用1024×768桌面，与隔离Xvfb一致；测试不使用设备prefix。

无桌面适应面板保留程序原始客户区（包括固定D3D后备缓冲），移除装饰并把客户区放在root原点，通过响应14报告 `x/y/width/height/rootWidth/rootHeight` 六个little-endian int32（总包长64字节；全零恢复完整root）。每秒重报供宿主恢复状态，窗口确认、替换、模态/外部前台和桥停止时重新计算。Android只接受本机7946端口、固定长度、合法且匹配当前root的范围，再以同一个root视口映射渲染、光标和点击；不强改游戏分辨率或prefix DPI。
