# 设计：工程内 Linux GUI 输入闭环与前后台体验

## 补充需求：GUI 默认展示

“最大化”使用现有 `IdeLogDock` 的面板最大化语义，使“程序”占满工作区可用区域，保留现有还原/关闭入口，不等于操作 guest 窗口管理器，也不增加 Agent 会话全屏。仅 Linux 图形运行适用，控制台、普通构建日志、终端、调试面板不获得此默认值。

`IdeLinuxGraphicsView` 当前持有的 `EmbeddedViewport.fit` 默认 false，且 `restore()` 对缺少 fit 键的启动参数仍读取 false。新建图形运行改为默认 true；只有真正保存了 fit 状态才使用保存值，明确保存的 false 必须保留。恢复同一 request、后台返回、旋转和重建不重新应用新建默认值。

在当前工程新 request 的图形目标就绪、首次合法展示时，用幂等“设为最大化”操作代替模拟点击或切换。结合 `IdeRunPresentation` 的 request/job 和一次性 consumed 标识记录，确保轮询、Agent 截图和再次打开面板不反复抢占布局。最大化状态按程序面板与运行实例隔离，不将共享日志最大化标识直接污染到其他底部面板。

用户手动还原、关闭适配、平移或切换页面后，同一运行重入以离开前状态为准。程序在后台才就绪时，回到前台不得无条件盖掉用户最后选择的页面；展示请求需要校验发起时的页面/导航代次，用户主动导航使过期的自动展示失去资格。初次运行的默认展示与手动离开后的恢复必须分别验证。任何真正改变 GUI 视口的最大化/适配操作都使旧输入帧失效，之后重新截图。

## 补充缺陷：普通返回不能清除页面栈

### 复现与代码证据

模拟器上原 IDE Activity 为 `5175137`，首页 Activity 为 `a420c2c`，处于应用任务 `699`。按 Home 后两者仍存在；通过启用的 `.UiLauncher` 重入后，任务只剩新建首页 Activity `51b35fe`。全过程应用主 PID 保持 `13486`。实际结果保存于 `build/agent-tmp/agent-linux-gui-input/resume-investigation/`。

`app/.../localgames/TermuxLauncherActivity.java` 每次启动 `TermuxActivity`；后者 `onCreate()` 的 UI 路由以 `FLAG_ACTIVITY_CLEAR_TOP` 打开 `LocalGamesActivity` 后 finish，`onNewIntent()` 也有相同路由。首页未设 singleTop，该路径会清除上层 IDE 等页面，并可能重建首页。`UiNavigation` 本身已有 `REORDER_TO_FRONT | SINGLE_TOP` 标签页复用逻辑，普通回前台不应绕回冷启动路由。

### 计划修复

普通桌面 MAIN/LAUNCHER 重入优先恢复应用自身已经存在的主任务，使用系统自有任务恢复能力（如经过归属筛选的 `ActivityManager.AppTask.moveToFront()`），保留实际栈顶 Activity。不能仅更换冷启动入口的 flags 后假定已恢复，也不能先创建首页再按“最后 tab”跳转。只读自身任务，无需新增系统权限。

过滤 launcher、restart、exit、filereceiver 等临时任务，不把桌面图标的中转 Activity 当成待恢复页面。多个有效任务时以应用最近的真实前台任务消歧，不假设任务列表的未声明顺序；如需记录，仅在内存记录真实 Activity 的 task ID，不将 Activity 引用持久化。普通热启动不重新发送 ACTION_MAIN 给栈底 singleTask Activity，以免清除其上的页面。

没有可恢复任务时走现有模式的冷启动；Activity 因系统配置重建仍使用已有 savedInstanceState，不承诺恢复被主动清空或没有保存的数据。明确的重启、模式切换冷重启、退出、ACTION_RUN 新会话、通知跳转及文件/项目打开不是普通恢复，继续消费各自明确参数，不被“回到旧页面”吞掉。本次不全局修改 TermuxActivity 的 launchMode 或删除所有 CLEAR_TOP；修改应集中在桌面普通重入的路由判断及必要的兼容分支。

保留最后的 Activity/页面层级、IDE 工程和编辑器草稿/选区、Agent 会话、底部面板选择及最大化/适配、终端会话、文件浏览目录和设置子页等已有内存状态。后台运行任务不停止、不重复启动，不为了恢复页面重跑构建。返回程序页时只重新连接呈现，按既有运行 request 绑定。先验证通过最近任务返回，再验证点图标返回，防止只修一种入口。

## 现有链路与复用点

- `termux-ui/src/main/assets/ide/agent/ide-tools.mjs` 定义工具、权限决策和本地 `ide_request` 消息；`bridge.mjs` 将截图转换成模型可见图片，并限制 Plan/子 Agent 工具。
- `IdeAgentClient` 在原生端再次核对工具开关、模式及一次性审批，调用 `IdeAgentIdeTools`。后者核对工程和活动任务，通过绑定的 `IdeActivity` 操作界面。
- `IdeActivity.bindAgentIdeTools()` 当前能打开程序面板、调用 `IdeLinuxRunPanel.screenshot()`。后者通过 `X11SessionView.captureFrame()` 和 PixelCopy 获取实际 GPU 视口，可能再次缩小图片以满足编码大小限制。
- `LorieView.updateViewport()` 掌握真正的绘制矩形与源分辨率，并向渲染器及输入端传递几何。`EmbeddedViewport` 支持适配、居中和原生尺寸滚动，不能用 Android 屏幕坐标或理想工程分辨率代替该矩形。
- `InputEventSender`、`LorieView` 已有鼠标、XI2 触摸、键盘与文本通道，也有输入释放机制。新增窄接口复用这些输入通道；不从 Agent 工具直接调用共享 JNI，不通过 Activity 分发事件触发 IDE 快捷键。

## 工具契约（规划中）

保留 `ide_screenshot(max_edge)`，在现有图片、`job_id`、`request`、`width`、`height`、`captured_at` 基础上增加不透明 `frame_id`、视口版本和可见内容矩形。`width/height` 必须对应最终编码图片，包含压缩阶段二次缩小的结果。坐标以图片左上角为原点，整数像素，右/下边界不包含。

新增 `ide_input`，每次一个完整动作，必须携带最新 `frame_id`。不提供跨调用悬空的按下/抬起接口。

| action | 参数与语义 |
| --- | --- |
| `move` | `x,y`，绝对定位鼠标，用于悬停测试 |
| `click` / `double_click` | `x,y,button`，button 为 left/middle/right，双击仅支持 left |
| `drag` | `x,y,to_x,to_y,duration_ms,button`，连续移动并成对释放 |
| `scroll` | `x,y,delta_x,delta_y`，先定位，滚动量为有符号滚轮刻度，正值向右/下；宿主统一转换为既有 v120 单位 |
| `touch_tap` | `x,y,duration_ms`，单指真实触摸；较长持续时间用于长按 |
| `touch_swipe` | `x,y,to_x,to_y,duration_ms`，单指开始、连续更新与结束 |
| `text` | `text`，向当前 X11 焦点控件输入 UTF-8 文本，不改 Android 剪贴板 |
| `key` | `key,modifiers`，具名按键及 Ctrl/Alt/Shift/Meta，完整按下并逆序释放 |
| `viewport` | `mode=fit/native/pan`；pan 的 `delta_x/delta_y` 为截图像素的视口移动量，正值向右/下揭示内容，不向程序发滚轮 |

参数只接受对应动作需要的字段，拒绝未知动作、未知键、非有限数字、超范围坐标、黑边坐标、超长文本或持续时间。坐标不能静默裁剪到另一个位置。拖拽/滑动路径必须在可见内容内；要操作边界外内容先平移视口重新截图。建议文字最多 4096 个 UTF-16 单位；持续时间默认点击 100ms、双击间隔 100ms、拖拽/滑动 300ms，允许 50–5000ms。它们是协议和单次动作约束，不改任务/推理预算。

支持常用字母数字、Enter、Tab、Escape、Backspace、Delete、方向键、Home/End、PageUp/PageDown、Space、F1–F12，以及明确映射的修饰键。普通文字走文本通道，组合键走受支持的原始按键通道。无法编码的按键在执行前明确拒绝；非 ASCII 文本必须通过真实目标测试，不能以队列写入成功代替显示成功。触摸能力和鼠标能力分别报告，不静默把触摸测试降级为鼠标测试。

返回一次性 `action_id`、动作及 `submitted/completed` 状态、当前运行身份和操作后的新图片。`completed` 仅表示输入序列完成和本次持有状态已释放，不表示界面断言通过。操作成功但后续截图失败时，保留真实动作结果并单独返回截图错误；Agent 可以重新截图，不能自动重放点击、文字或其他有副作用的动作。

## 坐标、帧标识与并发

在 X11 视图内部导出只读几何快照，至少含本地 Surface 尺寸、实际 guest 源尺寸、实际绘制矩形、运行连接代次及几何版本。截图开始和 PixelCopy 完成时均核对运行、Surface 和几何未变化；编码异步完成返回前再次核对，变化则丢弃，不使用重新读取的几何解释旧图片。基于最终图片尺寸建立映射：

`surfaceX = imageX × surfaceWidth / imageWidth`

`guestX = (surfaceX - drawLeft) × sourceWidth / drawWidth`，Y 方向同理。

使用实际整数绘制宽高，避免适配模式的舍入、居中黑边及 contentInsets 引入偏差。只允许落在可见 Surface 与实际内容交集中的点；不根据 IDE 容器宽高推断内部 Surface。

`frame_id` 存储在宿主内存，绑定项目真实路径、job/request、Agent 会话、X11 连接代次、Surface 代次和视口几何；最新帧覆盖旧帧。输入前在主线程、审批完成后再次核对。运行切换、断连重连、Surface 重建、旋转/缩放/滚动、观察到人工输入、停止或离开工程均使旧帧失效。每个已接受动作开始时消费帧标识；失败后不自动重放。后续截图生成新标识。该机制防止已知几何和运行变化，不能消除程序动画、异步任务或不可观测内容变化；模型仍须按新画面纠偏。

每个运行实例仅一个 Agent 输入序列；短时占用输入通道，人工输入优先并中断 Agent 序列，避免将两组按键合并。无需操作 Android 输入框焦点或弹出软键盘；按键/文本直接送往绑定 X11 会话中当前焦点窗口。只有当前会话是实际连接拥有者时才允许注入，不能只依赖全局 `LorieView.connected()`。宿主隐藏或失去可操作前台状态时拒绝输入；需要恢复程序面板则先恢复并重新截图，不沿用旧坐标。

## 生命周期、线程及输入释放

所有输入都在 Android 主线程串行派发；用 Handler 分段调度手势，避免 sleep 阻塞主线程。每段执行前核对取消、任务身份、连接、视口代次和人工输入状态。文字、按键、触摸和鼠标均使用与运行实例绑定的适配器；跟踪本动作实际按下的键、按钮和触点。

正常完成、参数外异常、用户停止、任务结束、视口变化、隐藏、Activity 重建或 Agent 断开时，都清理待执行片段并释放本动作持有的输入；不误释放无关宿主或新连接的输入。终止时已交付程序的部分操作不能回滚，返回已执行信息与取消原因。没有副作用的参数/权限/身份检查应在首个事件之前完成。适配器注册与解绑和现有输入释放机制协同，避免底层计数不一致。

## 权限、配置、打包及提示词

在 `IDE_TOOLS`、`IdeAgentSettings.TOOL_NAMES`、工具选择 UI 和原生分派中完整注册 `ide_input`。已有显式选择列表保持原集合，不自动追加权限；新配置遵循现有默认策略。Plan 在发送给模型的工具定义和 JS/Java 双重执行门均禁止输入；Manual/Accept edits 必须消费对应工具与精确参数的一次性审批；Auto 在工具启用时可执行。只读子 Agent 不注册输入工具。

更新 Agent 引导：先运行、截图，再按图片坐标输入，读取新截图/日志判断；旧帧错误时先截图，不用 bash 绕过输入权限，不声称工具返回成功就覆盖了完整功能。不自动新增 ADB/Accessibility/安装权限。工具结果中的图像通过现有图片持久化与视觉消息链展示，需将 `ide_input` 加入相应图片结果白名单，不只输出 Base64 文本。

新增 JS 资产时必须同时检查组件清单、提取/升级版本和 APK 实际内容，避免重现新增模块未打包的启动错误。尽量修改既有模块，不增加 npm 或原生依赖。兼容既有截图调用和历史图片，无需迁移会话数据。

## 变更边界、保护与回滚

预计涉及 `ide-tools.mjs`、`bridge.mjs`、Agent 资产说明/版本、设置工具列表、`IdeAgentIdeTools`、`IdeAgentClient`、`IdeActivity`、`IdeLinuxRunPanel`、`IdeLinuxGraphicsView`、`IdeLogDock`、`IdeRunPresentation`、X11 会话输入/几何窄接口、`app/.../localgames/TermuxLauncherActivity`、必要的入口路由适配和聚焦测试。共享 X11 Java 输入层需要默认隔离，其他桌面/Wine/终端宿主保持原路径。Service、运行任务状态、私有 DISPLAY 生命周期、shell、项目存储与组件下载地址不变；无需新增进程、常驻守护程序、Manifest 权限、服务导出或原生库。

仓库缺失保护路径规则，`policy_id: Unavailable_MissingRepositoryRules`，不虚构保护定义，也不额外推定审批。已把共享 X11 层列为明确风险；若实施需要改到未列入范围的系统权限、JNI 协议或共享显示生命周期，先缩小实现或补充影响说明，不自行扩展本提案。

回滚禁用/移除新工具与专用适配，恢复原截图通道、GUI 默认值及原 launcher 路由，保留人工输入、项目、模型配置和聊天数据。页面恢复修复不迁移持久化数据；回滚前释放本次正在执行的 Agent 输入。移除工具时安全忽略持久选择中的废弃工具名，避免旧配置无法加载。

## 验证计划与环境限制

1. JS 契约及权限测试：各模式、工具禁用、子 Agent、精确审批、图片白名单和模型可见元数据。
2. Java 几何/生命周期测试：适配、黑边、原生滚动、二次缩图、旋转、连接/任务切换、过期帧、人工抢占及中途取消；确认按下/抬起成对、不会向新连接发送旧动作。
3. 原生事件接收与设备功能测试：用当前工程的 GTK 与 Qt 可观测测试程序，真实执行按钮/右键菜单/双击、计数器、拖拽、滚动、输入框、Unicode/快捷键、单指触摸和弹窗；程序记录输入事件和业务状态，截图与日志共同断言。覆盖至少两种视口尺寸、适配/原生滚动和中途停止。X11 GUI 测试不能由 Android 宿主按钮点击替代。
4. 使用模拟器已配置的视觉模型跑“构建/启动 → 截图 → 点击/输入 → 新截图 → 报告”闭环，记录真实工具调用和程序状态；连接或视觉模型不可用则如实标记 Pending，不能拿 mock 冒充模型端到端测试。
5. 聚焦单测及 Java/资源编译，核对 APK 全部 Agent 模块和组件更新；检查其他 X11 宿主人工输入不受影响。
6. GUI 展示验证：新 request 自动最大化且适配；控制台/构建/终端不受影响；同一 request 用户手动还原、关闭适配及平移后，反复切页、后台返回和重建仍保留选择；后台就绪不抢最后页面；视口变化后旧帧失效。
7. 前后台恢复验证：分别从 IDE/Agent/程序面板、终端、文件子目录、设置子页按 Home 退后台，用实际桌面图标和最近任务两种入口返回；比较 PID、任务/Activity 身份、页面及已有编辑/滚动状态。覆盖连续重复重入、无存活任务冷启动、明确新会话/通知/文件打开、重启/模式切换及临时权限页面，不将进程存活误当页面恢复成功。入口路由单测覆盖最低 Android 21 和较新 API 的任务识别差异，不为本次修复提高应用最低系统版本。

工作和验证中间文件仅放项目 `build/agent-tmp/agent-linux-gui-input/`，不使用 `/tmp`。主 APK 由用户手动安装；独立测试包遵循已有授权，不能等同主包验收。已有 X11 `present_screen_info.after_flip` 原生构建故障不属于本次；如 Java 层改动可复用既有原生库，必须披露并校验一致性，不能宣称原生全量构建通过。

Harness 引导、严格脚本、OpenSpec CLI、基线规格及产品索引均缺失。规划和评审采用手工材料与直接源码证据；严格门禁保持 Unavailable。最终用户验收前产品知识一致性保持 Pending，不归档。
