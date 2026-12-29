# 技术设计

## 一、构建来源与命名

独立扩展组件使用 `libxserver` 名称，UI、任务、后端类型与新配置值采用同一身份；既有 `Xlorie` 是 Xorg 构建目标/实际可执行文件，不额外创建同名别名或包装服务。App 中的 `libXlorie.so` 是 Android JNI 内置库，本方案不批量改它的 CMake 目标、加载名称或 SONAME。若用户要求两者一起改名，应在确认规划时明确扩展范围。

App 源在当前任务 checkout 中修改，不切换已有工作分支。外部 XServer 以 r9 对应提交为基线，保留 System EGL/Zink/LLVMpipe、glamor、GLX、RandR 的既有实现。编译机 `/workspace/xserver` 当前提交 `1ad7ec77bb6a54e8c000e6dc081522876160b4eb` 不能直接充当 r9 源码。`/workspace/termux-display-client` 当前提交 `9585a5dd90f838f03e965a96c963d888cc010bf2` 为桥接源码，需要和已发布 termux-render 固定输入逐项对照。

`/workspace/termux-packages` 当前提交 `218278272be54973b1eb4a162cfdfca609b3de6d` 带既有 staged/unstaged 配方改动。实施时建立 `/workspace/libxserver-feature-parity/` 独立源码、配方覆盖、build/install/output 目录，记录原输入哈希；不在共享 checkout 覆盖文件、切换分支或清理缓存。构建下载使用编译机代理配置，凭据不写入源码或证据。

## 二、单一协议契约

将事件、共享状态、GPU copy entry 及新增窗口 RPC 的纯 C 数据契约抽到 `termux-render/src/main/cpp/include/xserver_protocol.h`，App 内置头和 termux-render 头引用同一定义。外部桥接库与 XServer 配方从同一固定构建输入导出该头，不再手写维护另一套布局。保留编译时 `sizeof`、`offsetof`、事件编号和队列容量断言，以及不同目标的布局对照测试。

纳入 `sourceEncoding`，明确 Xorg 像素与 Vulkan 颜色语义。不能仅因为整体 struct size 未变就认为 rect 偏移兼容。当前 r9 没有向该队列写入相应 GPU copy，因此现有定义差异不能直接定性为已发生画面损坏。

协议握手携带固定版本、布局标识、角色与能力。布局不匹配时在映射共享内存前拒绝，错误可定位，不兼容旧包、不静默回退。协议结构采用固定宽度字段，IPC 不传递进程内指针。建立 termux-render 消费者清单，审查 KWin、GNOME、Hyprland 使用的字段/握手；受影响者配套重编，不能仅更新一个下载入口。

## 三、事件双向收发

为外部输入 socket 的返回方向建立有所有者的异步读循环，正确拼接流式分段包；剪贴板按显式长度读取，限制为最多 16 MiB，处理 UTF-8、空文本、取消、短读、超长、EOF 与重连。空内容仍须有定义明确的清空行为。写入处理短写和 EINTR，同连接的头/载荷必须串行，不能在 UI 线程等待完整载荷。

提取剪贴板与焦点通知的公共 App 分发逻辑，嵌入式与独立连接共用；不把外部数据盲目交给只认内置 conn_fd 的 xcallback。独立 XServer 增加正确的 DIX 焦点 hook，通过返回通道触发原 resetIme，在 Android 主线程执行 View/Clipboard 操作。连接代次隔离旧回调，切换/断连时移除监听、关闭 FD 并取消挂起操作，不影响新会话。

独立 InitInput 增加 pen/eraser 设备、压力和倾斜轴、按钮/接近状态以及 EVENT_STYLUS_ENABLE；事件和内置定义一致，坐标沿用公共 viewport 变换，不重复缩放。停止/禁用/切换时释放按下和接近状态。普通鼠标两侧都仅有既有按钮语义，本次不把侧键列成已确认的差异。

## 四、Vortek 对接

现有生产 broker 在内置 Xorg 的 app_process 中运行，依赖 JNI 回调和本进程的 X 资源。独立 Xorg 为原生可执行文件，没有这套 JVM 环境；不能直接复制初始化调用，也不能在 App 进程对外部 XID 做 dixLookupResourceByType。

抽象窗口提供者：内置后端继续使用本地 Xorg 主线程回调；独立后端由会话持有 Android 侧 Vortek broker/JNI 宿主，经专用 Unix RPC 通道访问拥有 XID 的独立 XServer。复用现有 Vortek 序列化与系统 Vulkan 加载，不另造 Vulkan 实现。

窗口 RPC 覆盖 GetSize、CreateBuffer、Present、Release，具有 requestId、会话代次、错误状态和截止时间。外部 XServer 在自己的主线程查询窗口、分配/管理 AHB、导入到所选渲染路径，更新正确的窗口 pixmap/Damage/合成结果；保持现有窗口位置、裁剪、遮挡和颜色顺序。AHB 通过 Unix FD/句柄传递，返回不透明 bufferId，禁止传递 LorieBuffer 或 AHardwareBuffer 裸指针。

Present/Release 使用清晰的引用所有权；窗口 resize/destroy、客户端断开、broker 停止和超时必须唤醒等待者、关闭 FD、回收映射及缓冲区，迟到响应不能操作下一会话。RPC 读取与主线程调度不能互相等待形成死锁。GPU 完成与缓冲区重用必须有明确定义的同步，不能把 socket 写完当作 GPU 已完成。

只有独立服务明确声明窗口 RPC 能力，且 broker、所选 Vulkan 设备及 AHB 导入/显示探针通过，才允许这一组合。同步更新 VortekRuntime.java 和 vortek_runtime.sh 门禁，保留真实 GPU 扩展及 D3D 组件校验。仍不支持的驱动/渲染组合报明确错误，不切换设备或 XServer。

## 五、Activity、Service、任务与存储边界

Activity 负责既有设置及可见错误；X11 运行时会话负责连接、broker 和 native 资源生命周期，不能随 View 重建重复启动 broker，不引入无关的新 Activity 或全局常驻服务。安装通过原任务系统报告阶段及结果；停止任务取消等待并回收本会话资源。

shell 与 Java 使用同一后端身份、Termux 可执行文件、包清单与安装就绪判定。Native/PRoot/Hangover 复用现有运行路径和命名空间绑定，容器不获得 Android 进程内对象；验证宿主与容器访问同一个会话端点。读取无效配置明确报错，不迁移旧值。

组件仍安装至已有固定 Termux prefix，不新增恢复目录。x-server-packages.txt、XServerTasks、desktop_install.sh 及相应组件索引/离线分组中所有受影响记录统一更新实际版本、大小、SHA256；构建完成前不填写虚构 pin。新协议组件必须成套安装并在启动前校验。

## 六、验证与交付

聚焦测试覆盖协议布局、分帧与长度、返回方向、焦点、手写笔、窗口 RPC、竞态与断连清理；保留内置路径回归。native 真正重编，禁止复用旧 libXlorie 或被改协议的旧 termux-render 产物。组件在指定编译机交叉构建，APK 在本地构建，校验 ELF 依赖/ABI、APK 签名、arm64 载荷与无 testOnly。

通过 App UI 在小米11与模拟器切换后端，检查剪贴板双向/清空、Unicode与键盘焦点、缩放后点击、触控与控制器、旋转重连、截图和帧率；物理压力/倾斜/橡皮擦在没有笔硬件时只记录注入测试，不能宣称真实硬件验收。验证 glibc/PRoot/Hangover 的既有支持组合；Vortek 使用设备实际提供能力，不能把启动探针当作游戏画面正确。

高风险范围：native/JNI/IPC、原生配方、下载 pin。仓库缺少 protected-path policy 清单，无法虚构 policy id；这些路径按高风险列入本次确认。回滚配套恢复源码、协议头、组件及 APK；保留原工作区和源输入以供复核。发布、安装设备、Git 操作在有明确授权后执行。
