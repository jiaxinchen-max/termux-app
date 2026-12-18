# 游戏控制器选项持久化设计

## 根因和边界

GameControllerPanel的两个选项入口只更新活动视图；GameSessionActivity.persistInputSelection仅负责xinput/dinput及控制器profile ID，不负责指针与按键可见性。新TouchpadView默认触屏，关闭控制器将showControls重置为true；运行时释放锁定也会改变当前模式。缺失的是用户意图存储和应用时机。

游戏操作页的X11 touchMode独立设置已有持久化，不将其1/2/3数值映射为控制器枚举，也不改变全局X11偏好。保存范围按游戏而非控制器模板：同一模板可被多个游戏共享，不能互相覆盖。

## 存储和失败语义

在现有X11SessionOverrides的game:<id>命名空间中增加明确区分的controllerPointerMode和controllerShowTouchscreenControls键；使用稳定字符串保存TOUCH_SCREEN、TOUCHPAD、LOCKED_CURSOR语义，不使用枚举ordinal。保留既有touchMode、orientation和桌面键。读取不存在的键时使用现有默认触屏/显示按键；损坏类型或未知值按安全默认恢复，不让设置页崩溃，不主动覆盖其他键。

通过受控设置对象集中读取、校验和写入一组指针/可见性选项；持久写入必须有可判断的结果。以已持久值和上一次实时值构成一次用户更改事务：成功时更新当前状态，失败时保持或回退之前的持久/实时值并显示直接错误。避免写入异步排队后Activity销毁导致丢弃，不能仅修改内存就宣称保存成功。具体IO执行沿用项目模式，在实现审查中核对线程和销毁边界。

## 应用链路

由GameSessionActivity按冻结LaunchSpec的gameId读取选项，在控制器profile成功应用后恢复。GameControllerPanel将用户选项变化交给统一协调路径，渲染仍显示实时状态；保存与恢复不得通过设置开关引发监听器递归写入。恢复入口幂等，并在首次启动、Activity重建、控制器关闭后开启、模板切换/编辑返回、连接重建及回前台可交互时覆盖。

控制器未启用时保持选项禁用；Off不删除保存值，运行时仍执行既有清理。光标锁定仅在宿主可交互、连接有效且控制器启用时应用；onPause、断开和隐藏释放实际锁定，不持久化这些临时降级。若现有X11会话API缺少时机，最小补充宿主/连接状态通知，不改输入注入协议、锁定算法或全局偏好。恢复不得启动游戏进程或更改Wine/prefix。

本修复以游戏控制器页和由其管理的会话为范围；不增加独立桌面或旧式通用对话框的全局保存行为。两后端共用游戏会话UI，因此GLIBC和PRoot采用同一按游戏规则。

## 验证

- 使用真实SharedPreferences/Robolectric重建设置读取器与页面，覆盖模式/可见性、gameId隔离、默认和坏值、写入失败与回滚。
- 覆盖Activity重建/新启动、关闭后重启控制器、切换模板和编辑返回；确认恢复不是只更新开关外观，实际TouchpadView与cursorLocker状态一致。
- 验证后台和断线释放锁定，保存的LOCKED_CURSOR不被清理覆盖，回前台且可交互时恢复；未启用控制器不锁定。
- 回归既有控制器方案、XInput/DInput、X11SessionOverrides及显示比例用例。先跑聚焦单测，再编译arm64 APK；保持原APK文件名及无testOnly。
- 新APK由用户手动安装，安装后经真实App UI验证重启、前后台和双后端恢复。源码调查、Robolectric和实际设备结果分别记录，不把未测内容标为通过。

## 影响和回滚

可能修改GameControllerPanel、GameSessionActivity、X11SessionOverrides、新的协调/存储辅助类，以及必要的X11SessionView/LorieViewRuntimeController恢复入口和测试。仓库保护路径清单不可用，不能声称没有受保护路径；当前提案列明这些路径，若需要额外范围须补充说明。

风险包括锁定抢焦点、模式与实时视图不一致和游戏间串用；使用按游戏键、宿主交互条件、幂等恢复和失败回滚约束。回滚仅撤销本次代码增量，新键可保留未使用，不删除游戏数据和既有偏好。产品文档最终接受后维护；提交、推送、发布、安装和归档分别等明确授权。
