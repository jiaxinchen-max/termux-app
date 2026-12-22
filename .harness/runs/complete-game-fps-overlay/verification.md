# 实施与验证记录

## 实现与源码审查
“显示帧率”读取冻结启动规格的 GAMES_SHOW_FPS，仅 1 启用；GameSessionActivity 用 GameSessionFpsOverlay 在 X11 内容之上、控制抽屉之下显示左上角 FPS，复用既有每秒采样。glibc／PRoot、Hangover／Box64 和各 D3D 渲染组件无需增加驱动或 DLL。tooltip 说明 X11 输出口径、位置及重启生效。

采样器由单监听改为独立 addListener/removeListener，性能面板使用固定实例订阅，不覆盖浮层；浮层关闭不干扰面板。暂停、断线时隐藏并停止既有采样，重连先显示无样本，销毁移除监听；零帧显示 0，无效样本显示破折号。真实非交互布局可将标签位置的点击传给游戏内容，安全区沿用 WindowInsetsPadding。

已删除两条 Wine 启动链路中开关到 GALLIUM_HUD 的映射，避免 OpenGL 出现重复显示；显式配置的驱动 HUD 环境变量不被覆盖。不新增原生依赖、组件、网络资源或旧数据兼容。直接审查了修改、公共采样的全部调用方及相关生命周期，未发现本次未修复问题；review-findings.yaml 为本地直接审查记录，没有独立审查代理。

## 聚焦回归
最终 Gradle 命令使用 JDK17、离线模式、max-workers=2，以及任务状态目录中的 isolated-inputs.gradle 和上一轮已核验的 reuse-installed-x11.gradle：

```sh
./gradlew --offline --console=plain --max-workers=2 \
  -I /home/user/workspace/task-state/game-fps-overlay/isolated-inputs.gradle \
  -I /home/user/workspace/task-state/game-menu-and-agent-keyboard/reuse-installed-x11.gradle \
  :termux-ui:testDebugUnitTest \
  --tests com.termux.ui.wine.activity.GameSessionFpsOverlayTest \
  --tests com.termux.ui.wine.activity.DxvkMenuViewTest \
  --tests com.termux.ui.wine.data.LaunchSpecCodecTest \
  :termux-x11:testDebugUnitTest --tests 'com.termux.x11.session.metrics.*'
```

共 **64 项通过，0 失败、错误或跳过**：8 项叠加层（含真实 TaskManagerPanel 重绑／释放及布局触摸分发）、5 项运行设置（含 glibc／PRoot 的实际菜单开关保存和 tooltip）、13 项冻结协议，以及 38 项 FPS 差分、采样器、序列、图表几何和温度逻辑。原始测试 XML 和日志保存在任务状态目录；各套件及哈希见 verification-evidence.json。

shell 检查通过：`sh termux-ui/scripts/test-game-fps-options.sh` 执行两个真实启动脚本中的选项函数，覆盖未设置／关闭／开启，验证不由开关注入 HUD 且保留独立显式 HUD 环境；`sh termux-ui/scripts/test-launcher-env-precedence.sh` 验证高级环境优先级；两个修改脚本的 sh -n 与 git diff --check 通过。

初次扩大到 FileRuntimeProfileRepositoryTest 时，既有 persistsCurrentAndIndependentLastSuccess 仍期待 glibc_wine_9.3-vanilla，实际基线默认 glibc_wine_10.0，失败一项。测试、预设和仓库实现均逐字节与 fd16020f 一致，未修改该断言，不计入上述64项通过，也不声称全仓测试通过。新增设置测试最初因直接调用私有渲染函数、未进入实际父菜单而失败，已改为真实菜单点击后通过，没有以业务补丁迁就测试。

## 构建输入与 APK
assembleDebug 成功，`-Pandroid.injected.testOnly=false`。工作区已有控制器补丁，隔离输入只采用 fd16020f 加本次差异；GameSessionActivity 和 start_rootfs_game.sh 的既有部分已从隔离副本反向移除，工作区原文件未回退。其他无关控制器 Java／脚本固定为基线，未跟踪控制器类与缓存不参与编译。APK DEX 确认包含 GameSessionFpsOverlay、不包含无关 GameControllerReadiness 和 GamepadSession。

未重编 X11 原生，复用已核验的小米11工作包 libXlorie.so，APK 内容逐字节匹配。临时替换仅作用生成目录，构建结束恢复原生成文件，不改原生子模块。

- 文件名：termux-app_apt-android-7-debug_arm64-v8a.apk
- 大小：57918356 字节
- SHA256：aca225ccc7a21795451a34581bd622734b4f3dd1fbda836205d000cbe9c44385
- testOnly：false；签名校验通过且证书与已检查手机包一致；16KiB ZIP 对齐通过。
- 相比上一轮交付无新增静态资产；仅两条 FPS 选项启动脚本资产内容变化。

## 授权、交付与验证边界
用户“完善支持一下”授权本次完善；沿用以后修复需完整提交的要求，提交本次源码与规划／验证材料，不推送、不自动安装、不归档。APK 保存到 artifacts/game-fps-overlay，保持原文件名并由用户手动安装。

新 APK 尚未手动安装，实际小米11游戏中不同图形路径的数值、刘海避让与真实鼠标操作保持待验证。Robolectric 结果只说明 Android 逻辑和布局行为，不能视为真机 Vulkan 渲染验证。仓库缺失 Harness 引导、verify.sh 和 OpenSpec CLI，严格门禁不可执行；产品文档及一致性仍 Pending，验收后维护。
