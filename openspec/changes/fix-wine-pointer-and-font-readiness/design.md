# 设计

## 一、输入事件保持单一职责

`InputDeviceManager.onPointerMove` 始终发送 BUTTON_UNDEFINED 的绝对移动，保留 Pointer 对视口缩放、居中偏移的映射。按键桥仍分别发送 press/release；不以移动事件代替按钮状态变化。回归必须经过真实 Pointer/InputDeviceManager 并检查发送给 native 接口的完整事件，不能只测伪造的控制器。

控制器 TouchpadView 合成点击采用与普通鼠标一致的最小按住 60ms、点击间隔 40ms，保留手指实际持续时间作为已有手势识别成功后的时序输入；使用单调时钟。优先复用现有 MouseClickScheduler 能力，若其接口不适配，抽取最小共享机制，避免两套时序常量继续漂移。真实鼠标和持续拖拽保持实际 down/up，不套合成点击延迟。

释放回调必须带所属手势/代次，不能释放虚拟按键或新拖拽。取消、切模式、隐藏控制器、失焦、暂停、断连和销毁时，先取消本通道未执行任务，再释放本通道持有的状态；清理不得重写游戏偏好。梳理已有 releaseEmbeddedInput 和 X11InputController.releaseInput，避免漏清理或重复触发新点击。

外部鼠标保持独立事件分发。按钮事件使用 actionButton/buttonState 的转换检测，处理 Android 可能同时发送 DOWN/UP 和 BUTTON_PRESS/RELEASE 的情况，确保每次真实按键只生成一对。悬停、离开、滚轮不得走手指轻点识别；控制器按键命中与触屏透传继续按已有指针分流。

## 二、字体就绪状态按有效值判断

在 `wine_font_registry.py` 中提供受限的有效字体键解析和多字符串解码，供只读检查与必要的规范化共用。Wine 注册表不是可执行代码，不使用 eval、shell source 或通用系统路径解析。

WOW FontLink 如果具有合法 `SymbolicLinkValue`，只接受指向当前 hive 内已知原生字体配置范围的目标，解析剩余子键；设定深度和访问集合，拒绝循环、悬空、越界及格式错误。合法链接下不要求重复物理 WOW 子键；无链接时仍要求相应独立视图的有效回退。链接值按 REG_LINK 的 UTF-16LE `hex(6)` 严格解码，不因出现该字段就放行。

FontLink 的 `str(7)` 和 `hex(7)` 按语义解析，验证必需字体对应的实际回退项，不能仅在原文查找 Noto 字样。继续校验 marker、pending、prefix 目录和实际非空可读字体文件；保留已支持的 basename、C:\\windows\\Fonts 和可读 NT Unix 路径。不接受只存在名称却无实际字体的情况。

`glibc_prefix_extras.sh` 保留共享字体资源检查，字体注册表统一交给 Python helper，去除与当前修复产物不一致的 Tahoma 字面量/awk 附加条件。检查不得改写 hives、复制字体、更新 marker 或调用 Wine。必要的显式字体修复继续要求 prefix 停止并持锁、备份和原子回滚。

比较 `PrefixSetupForegroundService`、`GameEditorReadiness` 与最终启动校验的职责：marker 只能用作准备提示，不能被描述为完整语义验证；修复的核心是不让正常 Wine 注册表规范化形成反复“未就绪”。仅在证据表明准备路径仍需调整时做最小接入，不扩大为每次启动自动修复。

## 三、兼容与回滚

不迁移偏好，不删除存档、prefix、字体、自定义字体链或组件。GLIBC Wine 10 是已观察到的失败路径；Proton/Hangover 及 PRoot 共用输入桥的行为需要回归，不能将 GLIBC 专用文件校验施加到 PRoot。Hangover 按 ARM Wine 区分，不假设所有 Wine 都是 x86。

回滚为撤销本次 Java/脚本增量；没有必须反向迁移的数据格式。发布 APK 保持既有文件名和签名，不标记 testOnly。提交、推送和安装均遵守用户各自授权；当前没有这些操作的授权。

## 四、证据边界

小米 11 当前 helper 的只读 ready 结果为 False；四个必需字体注册在原生/WOW 视图均指向可读文件，WOW FontLink 存在规范链接。备份显示同样结构，对应失败记录。尚未切换设备组件或启动游戏做行为验证；输入根因目前以源码和 native 消费语义为依据。

严格 Harness 及 CLI 缺失，不能声称 strict-run 通过。规划自审只表明内容可供用户确认，不代表独立审核或实现验证通过。

## 用户补充后的窗口链路验证

对比program-only的wine-bridge /borderless与explorer虚拟桌面；核对主窗口样式变更后的激活、焦点和前台DInput，使用XTest从X11侧发送真实鼠标事件而非只调用Wine SendInput。若需修复窗口策略，仅在Job所属可交互窗口首次就绪/替换时受限激活，不持续抢夺模态窗口或其他程序焦点；重编内置wine-bridge.exe并核对安装链路按内容更新。保持无桌面、无边框、居中等比要求。

## 2026-12-19 实机验收重开

用户反馈上一版未修复：缩放后视觉光标与实际命中不一致，命中在光标左上。继续原批准的坐标映射修复范围，不将焦点测试等同坐标命中验收。小米11当前X11为1366×768，显示视口[319,0,2880,1440]；原生XWarpPointer三点与截图光标符合比例。日志显示游戏D3D窗口缓冲1164×655、实际swapchain1366×768，prefix DPI108；目前只作为进一步假设。新一轮必须在运行中的游戏菜单验证。

## 坐标反例与修复收敛

实机菜单反例：窗口/D3D 原尺寸 1164×655 被外部调整为 1366×768 后，光标在 guest(580,480) 可打开显示于约(683,560)的“游戏设置”；原生点击事件未丢失。Wine DPI108同时产生1214×683的逻辑桌面，不能在Android端硬编码比例补偿。

无桌面路径改为保留目标原始客户区尺寸，移除边框并将客户区定位于X11原点，避免改变固定后备缓冲游戏的命中空间。wine-bridge通过受限本机UDP报告实际客户区及root尺寸；Android根据实际客户区等比适应面板并居中，完整root视口可超出Surface，图像与原生光标、普通触摸和控制器继续共用同一个guest到view变换。无需修改游戏文件、prefix DPI或Android native代码。模态窗口/外部前台恢复完整root视口，桥停止、视图切换及无效/旧尺寸报文清除或拒绝程序视口。仅borderless启动启用此链路，桌面模式保持原有视口。

验证增加：保持原客户区的Win32与XTest回归；1366×768 root /1164×655 client /3200×1440 Surface的光标、点击映射；异常报文和生命周期；最后在小米11关闭桌面且控制器关闭时，直接点击可见菜单，不使用偏移补偿。
