# 修复贪吃蛇示例的完整构建失败

## 背景与目标
用户报告设备中的 verfication 工程执行 Build 和 Rebuild 失败。日志显示 assembleDebug 与 assembleRelease 已完成，随后 lintDebug 因 SnakeActivity.setTypeface(null, 1) 的 WrongConstant 错误失败。仓库 examples/vulkan-snake 包含相同代码。

## 已授权范围
用户明确要求修复后推送。本次仅修正示例字体常量，保留项目与模块 Build 的真实 build 任务、Rebuild 的 Clean 后 Build 语义，以及默认 Lint 失败规则。不得通过跳过 lint、禁用错误或改成 assemble 掩盖失败。

## 文档与兼容性
无 HTTP 契约变化，api_docs 为 N/A。属于示例构建正确性修复，既有用户能力与操作保持不变，product_docs 为 N/A。设备已导入工程是独立副本；仓库更新不会自动覆盖设备项目，交付时说明须同步该一行修改。

## 验证
先使用实际 Android Lint 复现 WrongConstant，再验证修改后的 lintDebug 和 lintRelease；条件允许时运行完整 build 与 Clean 后 build。模拟器无连接时明确记录，不能声称设备验收通过。
