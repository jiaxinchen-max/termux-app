# 小米11Wine10无声与新建复现

独立32位对照已证实缺少winepulse.drv、winealsa.drv会阻断音频，仅补齐两个架构共四文件即可恢复初始化。

用户要求真机核验后，任务prefix-ffefd469-42bc-41e9-961e-a4cfe1e89057创建全新prefix并报告成功，但四文件仍缺失。APK要求模板版本2/b3d84baa7a7f，已安装模板为版本1/65e106e34eaf，其清单没有四文件；准备逻辑仅判断目录存在，错误复用旧模板。此前“只移走prefix再初始化即可完整释放”的建议已撤回。

runtime_installation_busy发生在组件重装完成前；组件00:21:17完成后通过现有重新启动入口重建成功，但仍无音频流，游戏实际声音未解决。正式prefix由应用重建，无手工替换模板或驱动，无业务源码修改/部署/发布/提交推送。

新增证据build/agent-tmp/gujian-audio-recheck/：component-current.json、retry-progress.json、rebuilt-prefix-audio.json、installed-prefix-template.json、device-apk-catalog.json。修订规划待确认，重点为Native模板匹配和新建完整性，不新增旧prefix自动迁移。严格Harness基础设施缺失，直接自审不能视为独立审查或严格门禁通过。
