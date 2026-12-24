# Native Wine10 模板与音频完整性设计

## 原因与最小恢复证据

现有及现场新建prefix均缺少下列四文件；运行时包含它们。仅补齐四文件已在独立prefix恢复32位DirectSound初始化，既有mmdevapi/winmm无需替换。但单独重建prefix会再次从旧模板漏掉驱动，故实施重点调整到模板身份和新建完整性。

| 运行时来源 | prefix目标 |
| --- | --- |
| lib/wine/i386-windows/winepulse.drv | drive_c/windows/syswow64/winepulse.drv |
| lib/wine/i386-windows/winealsa.drv | drive_c/windows/syswow64/winealsa.drv |
| lib/wine/x86_64-windows/winepulse.drv | drive_c/windows/system32/winepulse.drv |
| lib/wine/x86_64-windows/winealsa.drv | drive_c/windows/system32/winealsa.drv |

## 实施方案

Native Wine10准备入口比较活动模板组件ID、版本和摘要与APK指定目录，任一不匹配即通过现有组件事务安装匹配模板；NativePrefixAssets返回路径前再次复核。不能全局改写RootfsRuntimeComponentPreparer的PRoot冻结绑定行为，应通过Native专用策略或入口实现。

新建在原有锁与暂存事务内执行，预先核对四个来源和清单映射；发布前检查两个架构四个普通文件和对应来源一致。缺项或失败返回明确可重试错误，不写成功标记，不留下永久忙状态，不执行wineboot。匹配模板重复使用无需重复下载。

模板更新不自动授权覆盖已有prefix；本次用户不考虑旧数据，设备操作应在确认后停止游戏、更新模板、隔离当前prefix，再创建新prefix。外部游戏目录保持原样。新C盘原有手动安装的依赖需另行准备，不把这些依赖错误混为音频驱动释放失败。本次不实现旧prefix自动迁移。

## 验证与回滚

覆盖版本1已存在而要求版本2、同版本不同摘要、匹配模板复用、PRoot冻结不变、清单缺驱动、来源缺失及失败不发布成功。沿用组件安装事务保留前一活动版本；新prefix发布前失败不影响旧目录，正式设备重建保留可回退目录。设备核对实际模板身份、四文件摘要、32/64位音频初始化，并单列游戏真实发声人工验收。空输出探针成功不等于游戏已有声音。

HTTP不变，产品文档docs/product/wine-runtime.md在最终验收后同步。缺失Harness工具与直接自审的限制单独记录。
