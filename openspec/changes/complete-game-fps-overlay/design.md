# 统一游戏输出帧率叠加设计

## 数据与显示
GameSessionActivity 读取不可变 LaunchSpec.environment 的 GAMES_SHOW_FPS，仅值 1 启用。独立 GameSessionFpsOverlay 绑定透明非交互容器和 TextView，置于 X11 内容之上、抽屉之下。容器使用窗口安全边距避让刘海；文字为浅色、半透明深底，不扩大可点击区域，不抢焦点。

复用 PerformanceMetricsRecorder 每秒更新的 PerformanceMetricsSampler，直接读 fps().latest()。不启动第二个采样线程，不设置 DXVK_HUD、VKD3D_HUD 或注入 Vulkan 层。数值与现有性能页保持一致，无数据／非法值显示破折号、真实零显示 0。

## 多订阅和生命周期
采样器当前只有一个 listener，性能页首次创建会覆盖既有观察者。改为显式 addListener/removeListener，固定观察者实例；性能面板与叠加层独立订阅和释放，任何一方退出都不移除另一方。

Activity 已有 resumed && displayConnected 采样条件同时驱动叠加层 active 状态。暂停、断线隐藏，重新启用先显示无样本，不显示上次连接的旧帧率，下一次采样刷新；销毁时取消观察，旧回调不能更新已释放视图。旋转沿用现有 Activity／Configuration 规则，不新增方向申请。

## 启动链路
移除 apply_game_options 与 apply_rootfs_game_options 中由 GAMES_SHOW_FPS 导出的 GALLIUM_HUD。此开关在宿主显示层执行，所有后端无需注入特定图形环境。保留用户独立配置的 HUD 变量和 Termux-box 独立 HUD 模式，不把关闭 FPS 解释为覆盖所有高级环境设置。

## 风险、回滚与验证
主要风险是同时打开性能页后监听覆盖、残留回调、叠加层截获输入、刘海遮挡和启动脚本变更混入既有控制器补丁。用双订阅、释放／暂停／重连、真实触摸分发、设置保存／冻结规格及脚本回归验证。源码修改前保存全工作区差异，本次修改 GameSessionActivity 与 start_rootfs_game.sh 时保留无关既有差异；编译和提交使用基线加本次差异，不混入其他控制器修改。

回滚只撤销本次叠加层、采样订阅与开关映射修改，无数据或组件回滚步骤。仓库未提供 protected-path 策略，实际只触及已授权 FPS UI、公共采样及两条启动链路，不改权限、导出、原生或任务协议。真机不能安装新包时将设备效果标为待用户手动安装验证，不能把 Robolectric 结果当作实机渲染验证。
