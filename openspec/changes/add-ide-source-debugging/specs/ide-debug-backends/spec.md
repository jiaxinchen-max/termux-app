# IDE 调试后端与环境

## ADDED Requirements

### Requirement: Linux Java 源码调试
系统 SHALL 为固定 Java CMD 工程提供真实 JDI/JDWP 源码调试：本次 installDist 成功后将等待调试参数仅传给目标 JVM，先绑定断点再恢复执行，保留 PTY 的输入、输出及退出结果。调试不能依赖 Android SDK、GDB 或 X11。

#### Scenario: Java 读取输入与调用步进
- **WHEN** Java 程序命中 main 中的断点、进入辅助方法并读取一行输入
- **THEN** 用户能够单步进入／跳出方法、查看参数和局部变量，并通过程序 PTY 输入得到实际输出

### Requirement: Linux 本机及图形源码调试
系统 SHALL 为 C、C++、GTK3 和 Qt6 的固定工程提供基于 GDB/MI 的断点、步进和变量能力，使用独立调试产物目录及本次成功构建的目标。MI 控制通道和 inferior PTY 必须分离；图形类型继续使用有所有者的无桌面浮窗。

#### Scenario: C 与 C++ 控制台
- **WHEN** 用户调试 C 或 C++ 控制台程序并输入数据
- **THEN** 输入交给目标而不是 GDB，断点、三种步进和变量／栈帧检查有效

#### Scenario: GTK 和 Qt 回调
- **WHEN** 用户点击图形浮窗中的控件触发已设置断点的回调
- **THEN** 后端真实暂停，IDE 能显示回调栈、参数和局部变量，继续后图形交互恢复，无需进入桌面

### Requirement: 工具和能力预检准确
系统 SHALL 独立检查所需 JDI 模块、GDB/MI、ptrace及本机 JVM 协议能力。缺失时给出准确条件和对应配置入口；通过固定来源、版本、摘要及许可证的工具才能进入按需交付。未实证支持的组合不得标记为可用调试。

#### Scenario: 设备限制调试
- **WHEN** 当前设备拒绝 ptrace 或本机 JVM 缺少必需协议能力
- **THEN** 对应后端显示具体不支持原因，普通 Build／Run 仍可用，该组合的真实调试验收保持未完成

#### Scenario: GDB 启动输出包含 GNU ESC 转义
- **WHEN** GDB/MI 的流记录包含 `\e` 表达的 ESC 字节
- **THEN** 解析器正确解码并继续接收后续有效记录，未知转义仍被拒绝，启动关闭 banner 及样式而保留初始化脚本与自动加载防护
