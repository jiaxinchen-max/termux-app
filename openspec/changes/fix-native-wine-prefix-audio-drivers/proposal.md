# Native Wine10 模板匹配与音频驱动释放修复提案

## 故障与现场证据

小米11古剑奇谭2启动后无声。运行时具有32/64位音频模块，GLIBC依赖完整，系统和PulseAudio未静音；游戏prefix缺少两个架构的winepulse.drv、winealsa.drv。独立正常应用域的32位对照证明：缺驱动时加载126、DirectSoundCreate8返回0x88780078，仅补齐四文件即返回0。该实验未验证真实游戏发声。

用户进一步明确不考虑旧数据并要求真机核验。新任务prefix-ffefd469-42bc-41e9-961e-a4cfe1e89057成功重建，但四驱动仍然缺失，反证了此前“只移走旧prefix再初始化即可完整释放”的建议。

手机APK要求native_prefix_wine_10.0版本2，摘要b3d84baa7a7f8c578758b8aa16e2bd573f2d83491f4949f4c6c30e9190978732；活动模板仍为版本1、摘要前缀65e106e34eaf，其清单没有四个音频驱动。RootfsRuntimeComponentPreparer.isInstalled仅判断活动目录存在，NativePrefixAssets.requireInstalled也未复核匹配版本/摘要，所以全新prefix仍使用旧清单。新prefix的mmdevapi/winmm已来自新版运行时，但未列入旧清单的驱动不会自动释放。

此外，用户之前几次启动发生于00:20:50–00:21:04，Wine10重装直到00:21:17才完成，其runtime_installation_busy是实际安装占用，不是永久锁死。安装完成后由原界面重新启动，重建耗时约4.6秒且报告成功，但仍缺驱动。

## 拟实施范围

1. Native Wine10准备时按所选目录核对模板组件ID、版本和摘要，旧模板存在不等于匹配；通过现有事务准备当前模板，恢复入口再次复核。
2. 新建prefix发布前验证两个架构的四个驱动完整并与所选运行时一致，缺失不得报告成功。
3. 按用户不保留旧数据的选择，在游戏停止后更新模板并重新生成prefix，真机验证释放和声音。本次不新增存量prefix自动迁移功能；保留PRoot既有冻结绑定语义。

HTTP契约无变化，api_docs为N/A。product_docs为Required，最终验收后维护docs/product/wine-runtime.md。

## 当前边界

本轮仅诊断、规划和通过已有“重新启动”入口复现。正式prefix由应用自动新建，游戏现处运行状态；没有手工替换模板或驱动，没有修改业务实现、发布组件、安装APK或提交推送。修订方案与下一步设备修复待确认。保持组件ID、版本、文件名，不执行wineboot。仓库缺少Harness引导/严格脚本和OpenSpec CLI，不声称严格门禁通过。
