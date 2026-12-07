# 修复真机发现的 IDE 交互与发布说明回归

## 目标

根据用户小米11真机反馈与Release截图，修复四项问题：发布说明换行丢失；新建工程名称输入框点击不弹软键盘；欢迎页进入工具链准备时出现无关工程工具栏；安装日志不跟随最新输出。

## 范围与现状

工作流release_notes默认值由带字面量\n的字符串改为实际多行文本后，本地渲染正常，但截图线上说明被压为一行；恢复对手动触发文本输入兼容的转义默认值并保留现有解码，说明内容保持当前中英双语文本，IDE以外原文不改。

Linux工程向导初始没有输入框，AlertDialog据此设置禁止输入法标志，切换步骤动态加入名称输入框后没有解除。修复该窗口输入策略，同时回归Android模板向导。欢迎侧showPreferences/showTask仍显式添加旧横排按钮；独立任务refreshTask只setText，没有滚动跟随。

用户补充截图已确认：showTask每次主动创建Files、Cancel、Export APK、Export build task log、Open cloned project和Clean up clone data六个旧式按钮，工具链安装也复用该通用任务页。根因是旧任务页工具栏未迁移清理，不能仅设为GONE。应移除旧toolbar容器、action按钮工厂、无条件可见性切换及cloneOpen/cloneCleanup按钮状态维护；适用任务操作迁移到单一任务菜单。

修复限于该工作流、IDE两个新建工程向导、IDE欢迎侧工具/任务界面与直接回归测试。取消、日志导出及适用任务操作保留，通过简洁任务菜单提供；安装任务不创建APK/克隆操作。项目构建和克隆场景所需操作继续按任务类型、状态提供；不动工程内IdeWorkspaceToolbar、工具链安装内容或非IDE功能。

## 文档与验证

无HTTP契约，api_docs=N/A；用户交互变化，product_docs=Required，目标docs/product/android-development.md，用户验收后再更新，consistency和acceptance保持Pending。

验证新建向导输入法窗口标志与文本可编辑、欢迎侧不再创建旧横排工具栏且仍可返回、安装菜单无无关APK/克隆项而适用场景保留操作、初始/新增日志跟随与上翻暂停/回到底部恢复、页面切换时旧滚动不串页、工程内构建日志兼容，以及真实工作流默认值经单行输入传输后正确生成Markdown。

仓库缺Harness引导/strict脚本、OpenSpec CLI和基线specs，沿用手工规划与直接审阅，不声称独立审阅或strict通过。本轮不含Git操作、APK安装或修改线上Release。
