# 实施直接自审

本次为直接源码自审，无独立审查，无未解决的本变更MUST_FIX。只审阅本次卸载改动，不将工作区已有安装/字体修复归入本次新增成果。

## 删除边界

WineComponentCleanup以固定引擎ID及NativePrebuiltPrefixes映射定位模板；枚举所有容器精确Native prefix，PRoot使用磁盘标记和绑定/配置归属。关联绑定最后删除，保证中断后的重试仍有归属证据。孤立容器绑定也可清理。ComponentMaintenance只删除精确下载ID的archive/part，递归删除不跟随符号链接；外部游戏、用户备份和共享系统不在删除清单内。C盘依赖、注册表和存档删除不可由代码回退恢复。

## 并发与失败

ComponentTaskForegroundService提前取消目标引擎和隐藏模板任务，检查安装/重置/备份互斥、停止消费者；在RuntimeEditingStop.LOCK内持久化pending标记，后台串行线程在锁外执行大文件删除。启动、自定义安装、组件安装、RootFS/重置入口检查标记。失败不移除标记，恢复优先重试；删除幂等。ComponentMutationStop补充未被配置引用的prefix进程范围。内部安装替换使用removePayload，避免意外清空用户C盘。

## 界面

卸载确认明确说明C盘/依赖/注册表/存档删除，不提供保留开关；取消不发送命令。已卸载版本仍可清理残留。内置Hangover仅能清除独占Wine数据，不假称卸载RootFS共享引擎。自定义组件保留注册条目以便手动重新选择原包。

## 证据

- 34项聚焦JVM测试通过（含3项Robolectric界面用例），日志：build/agent-tmp/wine-clean-uninstall/focused-tests.log。
- 34项NativeRestoreTests通过，包含新模板恢复system32/syswow64的winepulse.drv及winealsa.drv；日志：build/agent-tmp/wine-clean-uninstall/native-restore-tests.log。
- APK assembleDebug、ZIP完整性、签名/对齐、同签名与testOnly=false通过；arm64-v8a，复用既有X11本地产物。证据：build/agent-tmp/wine-clean-uninstall/apk-verification.json及apk-build.log。
- APK的Wine10引擎和模板引用与已发布组件目录70d31b18ac220edac8b7a7fe68448aa701972a97一致。保留原APK文件名，未安装到手机。
- 扩展测试遇到既有RuntimeComponentVersionsTest默认Box64断言冲突，相关实现/测试未修改；记录于build/agent-tmp/wine-clean-uninstall/baseline-test-limitation.md，不声明全量测试通过。

## 限制与交付状态

严格Harness基础设施缺失；界面未做模拟器/真机操作验证；未删除小米11数据，未安装APK。文件恢复测试不能证明游戏已发声。通用模板版本匹配仍属fix-native-wine-prefix-audio-drivers的未实施范围。产品文档一致性保持Pending，等待用户最终验收；本轮不stage/commit/push、部署或归档。
