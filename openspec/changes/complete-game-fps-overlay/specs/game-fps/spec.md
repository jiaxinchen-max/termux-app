# 游戏输出帧率显示要求

## ADDED Requirements

### Requirement: 所有游戏渲染路径使用一致的 FPS 开关
系统 SHALL 使用冻结启动规格中 GAMES_SHOW_FPS=1 控制游戏画面左上角的 FPS 叠加，对 glibc、PRoot、Hangover、DXVK、GPLAsync、VKD3D 和 WineD3D 无条件采用相同宿主输出采样，不要求额外组件。

#### Scenario: 开启并启动游戏
- GIVEN 当前游戏保存为显示帧率且 X11 已连接、Activity 在前台
- WHEN 产生有效采样
- THEN 左上角显示与性能页同口径的 X11 输出 FPS，每秒更新

#### Scenario: 关闭或没有设置
- WHEN 以关闭或未设置的冻结规格启动
- THEN FPS 叠加不可见，不占焦点，不阻止底层输入

### Requirement: 叠加层与性能页互不干扰
系统 SHALL 独立订阅采样；创建、打开、关闭或释放性能面板不得停止 FPS 叠加刷新，释放叠加层也不得影响其他订阅者。

#### Scenario: 多订阅和释放
- GIVEN 叠加层与性能面板共同观察采样器
- WHEN 其中一方取消观察
- THEN 另一方继续收到后续采样

### Requirement: 生命周期与显示口径明确
系统 SHALL 在暂停、断线及销毁时隐藏叠加；恢复后不展示旧连接数值。无效值显示 FPS —，真实零显示 FPS 0。tooltip 说明输出帧率口径、左上角位置及重启生效。叠加层 SHALL 避让窗口安全区并允许触摸／鼠标穿透。

#### Scenario: 恢复、断线与退出
- WHEN 暂停后恢复或重新建立显示连接
- THEN 等待新采样再显示数值，旧回调不能在退出后更新视图

### Requirement: 不由开关启用第二套驱动 HUD
系统 SHALL 移除两个 Wine 启动链路中 GAMES_SHOW_FPS 到 GALLIUM_HUD 的映射；保留用户独立高级环境配置，不添加旧数据兼容逻辑。
