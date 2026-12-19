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
```

目标先挂起创建，加入Job并设置可选亲和性后恢复。Job完成端口自然等待目标及派生进程全部退出；EXIT或桥接关闭时清理所属进程，没有运行超时或旧程序回退。返回根目标退出码；参数错误为2，准备失败为3，创建目标失败为4。

`/borderless` 仅供关闭虚拟桌面的程序直启使用。尺寸必须为 `1..32767` 的两个十进制整数，以小写 `x` 分隔。桥接每250毫秒观察所属Job中的可见主窗口，候选稳定500毫秒后去边框并设置客户区为容器尺寸；菜单对象保持原样，将菜单等非客户区移出容器显示范围，避免跨进程摘除菜单后无法恢复。跟踪派生进程与替换窗口，不依赖Linux窗口管理器。排除owner窗口、工具窗口和标准对话框，不调整无法证明归属的窗口。每个被选中的窗口最多尝试三次调整，拒绝尺寸变化时记录实际几何并停止重试；客户区小于容器时按原尺寸居中，保留游戏和退出能力。不增加UDP命令、不改写prefix注册表，也不替代游戏自己的独占全屏设置。

窗口位置与样式使用临时所有权属性标记，切换主窗口或关闭策略时只恢复仍有相同PID、Job与属性的窗口，避免句柄复用后修改其他窗口。Hangover仍通过既有翻译路径运行此AMD64启动EXE，不安装或替换ARM64 Wine的builtin DLL。

无桌面时，桥接在所属主窗口首次稳定或替换后有限尝试激活，保证前台输入不依赖第一次点击；不持续抢焦点，不抢占所属模态窗口或无关程序。几何调整本身继续使用不激活标记。

## 协议

仅监听`127.0.0.1:7946`，仅接受Android端口7947的64字节小端报文。编码见`protocol.c`，与Android `WinHandler`相同，不能按统一长度头解释所有命令。支持INIT、EXIT、EXEC、KILL_PROCESS、LIST_PROCESSES／GET_PROCESS、SET_PROCESS_AFFINITY、MOUSE_EVENT／CURSOR_POS_FEEDBACK、KEYBOARD_EVENT、BRING_TO_FRONT。未知、截断及超长请求拒绝执行并保留诊断；后续合法请求仍能处理。UDP EXEC的文件名与参数合计最多51字节；命令行启动不受此UDP限制。7948／7949不属于本程序。

## 验证

协议内存检查：

```sh
cc -std=c11 -O1 -g -Wall -Wextra -Werror -fsanitize=address,undefined \
  -fno-omit-frame-pointer termux-x11/tools/wine-bridge/protocol.c \
  termux-x11/tools/wine-bridge/tests/protocol_test.c -o /tmp/wine-bridge-protocol-test
/tmp/wine-bridge-protocol-test
```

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

无桌面适应面板保留程序原始客户区（包括固定D3D后备缓冲），移除装饰并把客户区放在root原点，通过响应14报告 `x/y/width/height/rootWidth/rootHeight` 六个little-endian int32（总包长64字节；全零恢复完整root）。每秒重报供宿主恢复状态，窗口确认、替换、模态/外部前台和桥停止时重新计算。Android只接受本机7946端口、固定长度、合法且匹配当前root的范围，再以同一个root视口映射渲染、光标和点击；不强改游戏分辨率或prefix DPI。
