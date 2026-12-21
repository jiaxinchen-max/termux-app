# glibc Wine预制C盘集成WFM与白色主题

## 问题与目标
用户提供wfm.exe和light.msstyles，要求glibc Wine桌面默认提供文件管理器和白色主题。当前预制包缺少WFM，主题大小写路径和注册表默认颜色存在冲突，启动时仅写AppsUseLightTheme不能实际应用样式。

用户最新明确指示“直接集成到C盘，不用考虑历史数据”。本修订据此取代先前已批准的独立共享组件方案：将资源直接打入五个既有Native预制prefix包，新建或重装时随C盘释放，不增加独立组件、不增加已有prefix迁移或修补流程。

## 可见行为与范围
1. C:\windows\system32\wfm.exe提供文件管理器；实际Windows用户的桌面和开始菜单包含“文件管理器”快捷方式。
2. C:\windows\resources\themes\light\light.msstyles保存用户附件，注册表默认加载Blue/NormalSize白色样式；明确选择深色仍可切换。
3. 支持glibc Wine 8.18、9.0、9.3、10.0和Proton 11的x86-64/WoW64预制环境。不修改PRoot、ARM Hangover、自定义Wine或游戏自绘界面。
4. Wine explorer继续管理桌面；程序独占模式不自动弹出WFM。不修改文件类型关联。
5. 沿用原有组件ID、下载URL和归档文件名，更新版本、大小、摘要及APK内bundle元数据。附件二进制不放进APK。

## 风险、回滚和文档
风险为清单仍指向旧运行时主题、大小写重复、快捷方式用户目录错误、包与APK索引不一致。通过构建时固定附件摘要、单一主题目录、逐包新建恢复、真实Wine加载验证和包索引校验控制。回滚恢复上一版预制包及对应索引；不提供旧环境数据迁移。

api_docs=N/A：无HTTP接口契约变化。product_docs=Required，计划验收后更新docs/product/wine-runtime.md，关联docs/domain/local-game-runtime.md，consistency=Pending。
用户原批准及最新明确修订授权本地实现、测试、包与APK候选；远端组件发布、Git提交推送、设备APK安装及归档按各自授权执行。
