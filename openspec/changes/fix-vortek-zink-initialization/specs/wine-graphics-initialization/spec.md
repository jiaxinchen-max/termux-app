# Wine 共用图形初始化规格

## 新增需求

### Requirement：按图形后端提供可实际执行的 Zink 组合
系统必须为 Vortek 使用固定源码的专用 Zink 候选，为 Turnip 保留现有 Zink 27；菜单、默认、保存校验、依赖与运行时必须一致。不能以虚报设备能力绕过组件的实际要求。

#### Scenario：Vortek 设备缺少 maintenance5 与 nullDescriptor
- 当设备不提供这些能力且 Vortek 没有其完整实现
- 则选用具有真实传统 descriptor 路径的已验证候选；不放行 Zink 27、不静默禁用 Zink、不切换软件渲染。

#### Scenario：编辑及保存
- 当用户在正常参数菜单切换图形后端
- 则草稿选择该后端的对应组件并在保存时校验；不需要移除并重新导入游戏，不写入历史数据迁移。

### Requirement：ICD 和设备能力上报真实一致
系统必须实现与协商版本相符的 ICD 接口，版本不得高于底层与当前桥接已实现能力的交集。实例版本、设备 properties/properties2 及有效 feature 查询保持一致。

#### Scenario：loader 协商及低版本设备
- 当 loader 给出较低接口上限或实际设备版本低于桥接版本上限
- 则返回不超过相应上限的真实结果；物理设备版本不得被固定提升至 1.3。

#### Scenario：Zink 专属视图
- 当应用以 mesa zink 引擎名创建实例
- 则探测使用实际过滤后的扩展及 feature；不以普通探针成功代替 Zink 需求已满足。

### Requirement：GLX 失败分类与实际结果一致
系统必须验证探针实际创建了 OpenGL 上下文，区分创建失败、有效 renderer 不符和版本不符。

#### Scenario：glxinfo 失败但退出码为零
- 当输出只有显示名称或包含创建失败，且缺少有效 OpenGL renderer/version 字段
- 则报告 zink_context_probe_failed，保留探针原文，不误报硬件 renderer 不符。

#### Scenario：已有上下文使用错误 renderer 或版本
- 当上下文有效但 renderer 为软件渲染或非所选后端，或 Mesa 版本不属于所选组件
- 则分别报告 zink_hardware_renderer_mismatch 或 zink_client_version_mismatch，不进入游戏。

### Requirement：三种 Wine 共用且不污染宿主服务
glibc Wine、PRoot Wine 与 ARM64 Hangover 必须使用相同组件匹配规则及隔离的客户端环境，Hangover 不增加外部 Box64。内置与外部 XServer 不各自复制初始化策略。

#### Scenario：客户端私有库
- 当启动 XServer、音频服务及 Wine 客户端
- 则 GLIBC 私有库仅进入探针和 Wine 客户端；失败、超时及取消后清理本次临时资源。

### Requirement：真实验证与声明对应
系统必须先验收 glibc 游戏实际画面后再推广其他环境，已有 Turnip 路径不得回归。

#### Scenario：候选尚未安装或只有静态源码分析
- 当未观察到实际 GLX 和游戏画面
- 则候选和游戏支持均为待验证；不宣称修复完成、Mali 通过或性能提升。

### Requirement：XCB WSI 必须可真实执行
客户端与 broker 必须协同实现并枚举 XCB surface 扩展；桌面扩展不得转发 Android ICD。实例扩展枚举遵循数量查询、容量截断、VK_INCOMPLETE 与底层错误规则。

#### Scenario：Zink 通过 XCB 创建窗口表面
- 当启动前探针以 mesa zink 引擎运行
- 则必须检查 XCB 扩展和入口，验证连接、visual、队列并完成实际 surface/交换链 acquire/submit/present，随后释放资源；缺入口明确失败，不调用空指针。

#### Scenario：无效连接或队列与不足的输出容量
- 当连接失效、visual 不支持、队列不具备 graphics 能力或扩展输出容量不足
- 则返回真实不支持或明确错误，扩展仅写入容量内并返回 VK_INCOMPLETE，不虚报、不越界。

### Requirement：呈现确认和共享内存校验必须遵循实际系统契约
系统必须显式向glibc图形探针提供目标DISPLAY。Android共享状态及共享缓冲区必须使用实际共享内存长度进行边界验证，不能因ashmem的fstat长度为零拒绝有效对象。GPU目标是否可绘制应由FBO状态决定，不能只接受一种纹理类型。

#### Scenario：小米11共享内存与DRM根窗口
- 当Android共享内存长度正确但fstat报告零，或根窗口为有FBO的DRM纹理
- 则接受有效对象并继续当前硬件路径；长度不足、无FBO或导入失败仍明确失败，不转软件路径。

#### Scenario：后台拒绝最后一帧或未呈现
- 当Vortek客户端已返回Present成功但后台拒绝或没有更新窗口内容
- 则最终同步与真实像素核对必须使探针失败，不输出VORTEK_XCB_PRESENT_OK或VORTEK_PROBE_OK。
