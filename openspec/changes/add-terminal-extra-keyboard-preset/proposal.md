# 增加终端原版附加键盘预设（已批准）

## 目标
在公共附加键盘方案列表中新增“终端键盘”，提供Terminal原有的两行默认按键布局，供Terminal、全局Agent、IDE Agent和IDE编辑器共同选择。

## 行为与边界
新增内置方案，不自动切换当前方案。选择并确认后，各宿主继续共用同一份配置；取消不生效。支持编辑、保存、重置和另存为，不允许删除内置方案。不恢复Terminal历史兼容分支，不自动导入旧properties，不增加各宿主独立布局。

## 原始布局
第一行：ESC、/、-（上滑为|）、HOME、UP、END、PGUP。
第二行：TAB、CTRL、ALT、LEFT、DOWN、RIGHT、PGDN。
使用TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS作为原版默认来源。

## 文档与门禁
无HTTP契约变化，api_docs为N/A。新增用户可见方案，product_docs为Required；验收后统一维护docs/product/extra-keyboard.md，并核对docs/product/android-development.md的相关描述。本增量规划已获用户“批准”，按已确认范围实施。保留现有未提交工作和APK原文件名。
