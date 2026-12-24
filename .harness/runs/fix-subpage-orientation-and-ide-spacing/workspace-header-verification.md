# 2026-12-24 IDE 工作区顶部空白补修

## 来源与范围

用户截图（Pixel 7 API34，IDE Agent 面板）显示项目工作区顶部整行空白。本轮属于已批准 IDE 空标题行清理的补修，保存所有前序未提交改动；无旧数据兼容、HTTP 契约、组件或原生库修改。基线为 7132c5a789a3b87ca7136d7dcb0fd73b271e45ac，与远端 master-x11-submodule-tmp 的核对由本轮前置调查完成。

## 实现与回归

- 原代码的两项实际布局检查均失败：工作区操作栏顶部为 56dp，期望为安全区内容起点 0；截图问题与空根工具栏的占高对应。
- 保存根工具栏引用；showWorkspace 将整个空工具栏设为 GONE，reset 普通页面时恢复 VISIBLE。系统 Insets、工作区侧栏和面板标题保留。
- 最终 8 项 Robolectric 回归通过：工作区横竖屏、重建、任务面板开关；欢迎页横屏根导航、工具任务往返、大字体窄窗口，以及文件/设置统一工具栏。没有把本地布局回归写成设备实测。
- 扩大检查中的 IdeWorkspaceToolbarTest 四项 SDK26 资源加载失败在修改前 IdeActivity.java 上完全复现，异常相同；未计入通过，未改变既有主题或测试 SDK。
- 最终 Gradle 聚焦回归与 :app:assembleDebug 成功；X11 复用此前相同原生库输出。直接源码自查 APPROVED，无独立代理审查。git diff --check 通过。

## APK 与下载

- 文件：termux-app_apt-android-7-debug_arm64-v8a.apk
- 大小：55443619 字节，SHA256：5244bd5da5920134c99e0638bd4188c31601617a5a8edda5ccde6dd7eed95f3e
- 原签名、arm64-v8a、无 testOnly、ZIP 完整性和对齐校验通过。重新打包前后所有非签名 ZIP 条目解压内容一致。
- 与上一轮 dxvk-verteck-1103 APK 比较，全部 assets 和六项 native 库逐字节一致，继续包含上一轮独立 DXVK 组件和正常参数编辑修复；本轮没有新增静态资产。
- 匿名完整下载 HTTP 200，Content-Type=application/vnd.android.package-archive，ZIP/大小/SHA256 均匹配，下载内容不是 JSON。
- 下载：https://de.shopee.io/api/platform/file/v1/objects/skynet-platform/08b8301284e44b7883d37f8a534755cc.apk

## 限制与待验收

用户手动安装后的设备视觉验收 Pending；本轮未安装 APK、未提交或推送 App 代码、未归档。Harness 引导和严格脚本、OpenSpec CLI 仍缺失，strict gate 为 Unavailable，产品知识一致性仍 Pending。

本轮原始证据：/home/user/workspace/task-state/remove-game-id-header-gap；回归 XML、修改前失败对照、构建日志、APK 检查和匿名下载回执均在该目录。仅 APK 放入 artifacts/。
