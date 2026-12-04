# 合并 IDE 构建入口

用户明确要求仅保留 Build 入口，移除原 Build 内的 Gradle 目标条目，改为现有 Build Actions 的项目与模块操作，沿用原 Build 条目格式并去掉顶部大段说明。此明确 UI 范围已经授权实施。

移除独立 Build Actions 工具、菜单与面板身份；Build 展示 Project 与所选 Module 的 Clean、Make、Build、Rebuild。每项沿用左文字、右执行图标的紧凑格式，不再显示整块文字按钮、任务路径或长说明。独立 Gradle 任务和变体工具仍用于原有用途。原 Build 的选中 APK 变体列表按本需求移除；产物快照与导出的后台规则不变，Gradle 任务工具仍保留原有产物处理。

将旧固定项 BUILD_ACTIONS 和旧恢复面板身份兼容到 BUILD，并去重，避免升级后丢失入口。不改变构建任务规划、先保存再执行、取消、日志或增量构建行为。

api_docs 为 N/A，无 HTTP 契约变化。product_docs 为 Required，验收后更新 docs/product/android-development.md，consistency 为 Pending。本轮不包含 Git 提交、推送、APK 安装或部署授权。
