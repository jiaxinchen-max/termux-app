# 设计

## 一、DXVK 家族菜单

在 `GameRuntimeOptionsView.renderDxFamily()` 将现有 DXVK 行拆为 `DXVK` 与 `DXVK GPL Async`。版本页继续使用 `CustomRuntimeComponent.Kind.DXVK` 作为安装和持久化类型，在 Intent/页面状态增加家族筛选维度，避免改动已有 receipt、组件 ID 和游戏配置 schema。

公共策略 `RuntimeComponentVersions` 对在线索引、内置候选、Host 已安装变体和手动导入记录使用一致的家族判断；列表、标题、当前摘要和选中勾保持一致。已知 `shared-dxvk-gplasync-*`、`native-dxvk-gplasync-*` 分到 GPL Async，其余现有普通 DXVK 与旧 async 构建保留在 DXVK。不能只靠包含 dxvk 判断而混入另一家族。

自定义组件没有可靠家族字段：新导入需记录所选入口家族，旧记录可明确识别 GPL Async 时归该分支，其余保留在 DXVK；升级期间所有旧组件仍能找到并选用。新导入通过 custom-dxvk-family-standard-/custom-dxvk-family-gplasync- 前缀记录明确家族，不新增持久化schema。旧记录只按可识别的GPL Async标识归组，其余缺省归DXVK。家族是菜单分类，不声称从显示名验证DLL能力。

两个入口修改同一个 `dxWrapper`；进入未选中的家族时不显示另一家族为“缺失”。下载、重试、安装及手动导入沿用既有流程。保留后端/转译器约束及 VirGL 不可配 Vulkan wrapper 的提示，不新增互斥类型。

## 二、无桌面结束检测与 Activity 生命周期

事实源为当前 task-id 的冻结 LaunchSpec、Wine 进程/Job 归属和持久化 LaunchTask；不读取启动后修改的 RuntimeProfile。无桌面由冻结环境 `GAMES_WINE_VIRTUAL_DESKTOP=0` 且 `desktopOnly=false` 判断。

当前 `GameSessionActivity.render()` 已对终态调用 `returnToGameLibrary()`，桥接 `main.c` 则等待 `JOB_OBJECT_MSG_ACTIVE_PROCESS_ZERO`；GLIBC 脚本 wait Wine，PRoot 脚本监控宿主 PRoot 进程。实施首先复现并记录游戏关闭、桥接/辅助进程、脚本清理、终态通知和 Activity 的顺序，定位实际滞留处。

若活动游戏进程已结束而辅助进程阻止 Job 归零，在桥接/执行层区分游戏主体及有效游戏子进程和已证实的辅助进程，经过有界稳定确认再按任务归属结束残留并沿原链路发布终态。不可使用“没有可见窗口”或固定游戏名作为唯一依据；启动器退出而派生游戏仍在、游戏暂时隐藏窗口均继续运行。身份不明的活跃子进程不能仅因父进程退出而杀掉。

若终态已到但 UI 被退出确认或后台恢复竞态阻塞，收敛成幂等的 Activity 结束策略：关闭当前任务的退出确认，释放订阅、显示输入与监控；前台沿既有返回游戏库路径，后台仅结束已完成的 Activity，不突然拉起游戏库抢占前台。Activity 销毁不得反向取消其他任务。

正常退出、非零崩溃和用户取消均保留原结果/日志；必要时在游戏库展示错误或清理失败，不伪报成功，不吞日志。运行中短暂 X11 断连或切后台不能触发结束。桌面开启及纯桌面任务保持既有语义。

## 三、Turnip 命名

唯一资源映射为 `native-turnip-mesa-27.0.0-20261129-r1` → `Turnip v6.6`。统一 `NativeTurnipVersions.displayName()` 与 `termux-app-packages/index-v1.json` 的相关名称字段，并核对选中摘要/Host 变体是否有旧名覆盖。按用户最新修正，Mesa 27dev 在旧 v6.5 基础上递增显示为 Turnip v6.6；这是产品展示别名，元数据中的 Mesa 27.0.0-devel、构建日期和旧组件标识保留。原 native-turnip-v6.5 索引名称保持 turnip-v6.5，Host 映射保持 Mesa 24.1-devel (Turnip v6.5)，旧版展示优先级保持原样；新增名称覆盖只作用于 Mesa 27dev。仅改显示元数据，不重打驱动包、不发布远端组件。

## 四、风险、保护范围与回滚

共享版本页面影响组件管理及每游戏选择；Wine 桥接/脚本影响 GLIBC 和 PRoot 进程生命周期，应在用户确认本设计后才修改。若修改内置 PE，必须由同步源码重编并核对 APK 内容。回滚恢复本次菜单、筛选、命名和结束判断增量；不删除 prefix、游戏文件、存档、已安装组件或已有配置，新增可选字段允许旧版忽略。

## 五、验证

- 家族判断覆盖普通/GPL Async、原生/共享/自定义/已安装变体、旧记录缺省；两个入口候选不交叉且合起来不丢现有有效项；切换、保存与重进选中正确。
- 生命周期覆盖正常退出、崩溃、残留辅助进程、启动器派生、窗口重建/最小化、X11 短暂断连、后台结束、重复终态、确认框并发、清理失败及桌面模式回归。
- 对可用 GLIBC/PRoot 实际运行链路验证；Hangover 按 ARM Wine 支持范围验证，不以 Box64 成功代替。
- 驱动 ID/URL/hash 不变，显示名称一致；聚焦 Java、主机 Wine/脚本回归和 APK 编译。没有新 APK 的设备安装验证记为待验收。
