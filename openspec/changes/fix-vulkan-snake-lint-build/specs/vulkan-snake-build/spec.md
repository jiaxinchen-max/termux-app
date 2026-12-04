# 贪吃蛇示例构建

## MODIFIED Requirements

### Requirement: 示例必须使用合法的字体样式常量
贪吃蛇标题应使用 Typeface.BOLD，使现有加粗样式通过 Android Lint 的 WrongConstant 校验。

#### Scenario: 完整构建检查字体样式
- 当执行 app 模块 build 或 Clean 后 build
- 则 SnakeActivity 的字体样式不能导致 WrongConstant 错误
- 并且 Build 和 Rebuild 继续执行原有完整检查，不跳过 Lint

#### Scenario: 设备已经导入旧版示例
- 当仓库示例修复并推送
- 则已有设备项目保持独立，不自动覆盖用户工作区
- 并且交付应说明需在原工程同步字体常量修复或重新导入更新的示例
