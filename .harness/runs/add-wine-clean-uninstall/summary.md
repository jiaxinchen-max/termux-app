# Wine彻底卸载交付

用户明确授权“卸载就是彻底卸载，不考虑历史数据”，已完成实施，无保留开关。所选Wine的独占引擎、全部容器C盘和依赖、隐藏模板、精确下载缓存及准备暂存随卸载清除。外部游戏、备份、其他Wine及共享系统保留。内置Hangover清除Wine数据，保留共享RootFS内置引擎。

已完成直接源码自审（非独立）、34项聚焦JVM/Robolectric测试、34项模板恢复测试及arm64 APK编译、签名、对齐、testOnly=false、发布组件引用校验。恢复测试包含32/64位PulseAudio/ALSA四个驱动，不代表实际游戏发声已验证。X11复用既有本地产物，未重新完整编译。

APK保持原文件名：termux-app_apt-android-7-debug_arm64-v8a.apk。SHA256：524cce0a4cc4765fd642461a26ef484c9b3785a2eae1b6c565789b2406dac105。
证据：build/agent-tmp/wine-clean-uninstall/apk-verification.json、focused-tests.log、native-restore-tests.log、apk-build.log。

扩展测试存在既有Box64默认值断言不一致，相关源码与测试未修改；不声明全量测试通过。Harness严格脚本、引导文件、OpenSpecCLI及基线specs缺失，strict gate不可运行。没有模拟器/真机操作验证，未清除小米11数据、未安装APK、未提交推送或归档。删除的C盘不能由代码回滚恢复。

交付等待用户最终验收；docs/product/wine-runtime.md一致性保持Pending，不提前更新产品知识或归档。普通安装模板匹配的独立待办未纳入本次卸载实施。
