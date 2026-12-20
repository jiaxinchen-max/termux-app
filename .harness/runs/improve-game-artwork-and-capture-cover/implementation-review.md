# 实施直接自审

评审方式：按 stellios-code-review 直接自审，不声明独立评审。无开放 MUST_FIX，设备端真实 X11 截帧验收保持待确认。

## 已核对

- GameArtworkPresentation 统一四处图片展示为 FIT_CENTER；自动图标及占位保留留白，手动封面不二次裁切。实际 XML 膨胀与四角颜色断言覆盖边缘完整性。
- GameSessionCoverController 复用 X11SessionView.captureFrame(1600)，入口随连接和游戏记录启用；截图仅来自 Surface。编辑覆盖层独立接收触摸和按键，返回键先经过重复事件保护再取消编辑。
- 裁剪几何与 Android 渲染解耦，整图、指定比例、自由四角拖动、缩放锚点及源像素取整有界；测试校验预览区域实际导出的 PNG 像素。
- 跨重建只保存私有文件名、任务／游戏身份、比例与归一化裁剪，不在 Bundle 放 Bitmap；任务身份不匹配不能恢复。取消、任务结束、重建、保存完成及失败均有清理路径。
- GameArtworkEditor 使用现有 GameAssetMutationLock 串行化封面替换／移除和卸载；FileGameRepository 的原子封面更新重新读取最新记录，仅修改 artworkUri。游戏结束更新最近游玩时间也原子合并，避免反向覆盖封面；不修改任务终态或进程所有权。
- 游戏已删除时拒绝保存，不重新创建记录；编码／存储／仓库失败保留旧封面。手动封面仍使用旧引用格式和优先级，移除后恢复 EXE 图标。
- 未修改运行脚本、组件索引、Wine 控制器归档、native 源码、安装权限、清单或新增第三方库；中英文文案对应。对未修改的 X11 native 输出明确复用，而非宣称重新编译 native。

## 验证证据

57 项聚焦测试通过，含原有 EXE 提取、封面引用、游戏结束和返回策略、仓库回归。横竖屏编辑层已由真实 View 树渲染并目视检查；发现的工具栏背景透字问题已修复并重新测试。原始命令日志、JUnit XML 及 PNG 位于 `build/agent-tmp/game-cover-planning/` 和模块测试结果目录。

APK 已编译并检查新类真实入包、原文件名、原签名、无 testOnly、仅 arm64、ZIP 完整性和 16 KiB／4 字节对齐。最终交付哈希与路径见 verification.json。

## 验证限制

模拟器运行中的用户 Agent 任务未被打断。本次没有安装新 APK，因此不能宣称真实 GPU Surface 截帧、GLIBC／PRoot 与桌面开关的设备闭环已通过，需用户手动安装后验收。

OpenSpec CLI、基线 specs、Harness 引导、保护策略清单及严格验证脚本缺失，严格门禁为 Unavailable。用户最终验收前，产品文档一致性保持 Pending，不归档、不提交推送。
