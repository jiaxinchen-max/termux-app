# 设计

## 现状
TapGestureDetector在ACTION_UP通知轻点，InputStrategyInterface通过InputEventSender.sendMouseClick同步发送成对事件。多指映射、长按、触控板tap-to-move和硬件鼠标各有路径，不能把所有ACTION_DOWN一律当作左键。

## 时序实现
1. 轻点通知携带eventTime-downTime；鼠标与触控板策略显式传递时长；延迟tap-to-move消息保留本次时长。
2. 引入可注入调度器的Java点击时序类，最小按住60毫秒，连续合成点击之间释放至少40毫秒。点击请求快照保存按钮、绝对坐标/相对模式与时长。
3. 主线程Handler只调度未来事件，不使用sleep。回调按身份校验，使取消后即使迟到执行也不能影响新输入。
4. 手动按下/抬起与硬件按钮接管时清理旧合成序列；重复点击按下/抬起配对，不在按钮仍按住时追加同一按钮点击。
5. 释放使用当前坐标，防止延迟抬起把指针拉回旧位置；排队的绝对点击开始时恢复其请求目标。

## 生命周期与兼容
ACTION_CANCEL、模式替换和releaseInput清理合成队列及延迟轻点。两个鼠标策略在CANCEL释放长按按钮；TapGestureDetector取消后不再接受迟到抬起为轻点。保留双/三指映射、长按拖拽与XI2触控，硬件真实按下/抬起不额外延时。控制器已有30毫秒轻点与物理按键路径不改动；跨独立控制器与普通鼠标同时争用同一按钮不作为本次新输入仲裁系统。

## 验证
先添加并运行正常轻点、实际时长、快速连击、不同坐标、取消/迟到回调、手动接管、长按CANCEL、多指右键及touch模式相关测试，证明旧实现的问题。随后执行聚焦JVM/Robolectric测试、两个相关模块Java编译和源码自审。真机事件与游戏验收单独记录，未安装新版时不得声称已通过。临时文件均写入build/agent-tmp/fix-simulated-mouse-click-timing。

## 环境约束
当前缺少Harness引导/规则、policy、严格verifier与OpenSpec CLI，手工维护同目录产物与台账，不伪造门禁通过。保护范围仅Java输入链路，不触及JNI/构建配置；策略清单缺失如实记录。
