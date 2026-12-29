# 实施任务

- [x] 1. 用户确认 proposal/design/specs/tasks 及原生/JNI/IPC 高风险范围、libxserver 命名边界；完成条件：记录明确确认，不把仓库名误当共享库文件名。
- [x] 2. 固定 App、r9 XServer、termux-render 来源和所有消费者清单，在编译机 `/workspace` 建隔离构建输入；完成条件：哈希与配方可追溯，原 staged/unstaged 修改及七个本地原生子模块未丢失。
- [x] 3. 抽取公共协议、补 sourceEncoding、增加版本/布局/角色握手和断言；完成条件：各目标布局一致，不匹配在共享内存消费前拒绝，受影响消费者已识别。
- [ ] 4. 完成独立后端双向异步收发与公共剪贴板/焦点分发；完成条件：中文、清空、焦点刷新、分段、短写、超长、EOF/重连聚焦测试通过，无 UI 阻塞和跨代次回调。
- [ ] 5. 补齐独立服务手写笔设备和事件；完成条件：笔/擦、压力、倾斜、按钮、接近、禁用及缩放坐标测试通过，硬件验证能力如实记录。
- [ ] 6. 抽象 Vortek 窗口提供者，新增外部 XServer 主线程窗口/AHB RPC 和会话 broker 生命周期；完成条件：创建、查询、显示、释放的真实集成测试通过，含 resize/destroy、FD所有权、超时、同步和退出回收。
- [x] 7. 将独立组件的 UI、任务和配置身份统一为 libxserver，同步 Java/shell 的真实能力门禁；完成条件：两端校验一致，不增加旧 xlorie 配置别名，不凭枚举值就放行 Vortek。
- [x] 8. 编译机交叉构建新协议组件和受影响消费者，准备所有清单/索引改动；完成条件：源码、配方、ELF、依赖、实际大小和SHA256可复核，各安装入口一致，未授权时不发布。
- [x] 9. 本地真实重编 native 与 APK，跑协议/输入/broker/安装门禁聚焦回归；完成条件：编译、签名、ARM64载荷和无testOnly均验证，不复用失配旧native产物。
- [ ] 10. 经授权使用设备 App UI 验证小米11与模拟器，覆盖两种后端及支持的 glibc/PRoot/Hangover 组合；完成条件：画面、输入、剪贴板、焦点、控制器、截图/帧率、退出重启有实际证据，无法验证项目标明限制。
- [ ] 11. 使用 stellios-code-review 复核实现与本规划，执行可用门禁；完成条件：无未解决 MUST_FIX，缺失的 strict gate 明确记录，提交/推送/发布按实际授权执行。
- [ ] 12. 用户验收后完善产品文档和一致性证据；完成条件：能力条款映射代码与验证，Pending 未被提前写成 Verified；归档另按授权执行。

## 当前验证边界

任务4实现与分帧/中文/空文本/FD队列测试已完成，焦点及View重建待设备复核；任务5笔设备和生命周期已实现，注入/硬件验证未完成；任务6 provider的会话/FD/mock和GPU同步测试完成，真实Xorg窗口/resize/destroy/游戏集成待验证。上述任务按原完成条件继续保留未勾选。

任务11已完成直接自审，见 `.harness/runs/align-libxserver-feature-parity/implementation-review.md`；非独立review，缺失strict gate和设备验收不能写成通过。任务10已获授权并在小米11开始App UI验证：独立组件安装、glibc桌面/glibc游戏/Hangover游戏画面和部分输入通过；桌面响应异常待查，其他组合和能力仍未完成。证据见 `.harness/runs/align-libxserver-feature-parity/mi11-ui-verification.md`。任务12等待用户验收。
