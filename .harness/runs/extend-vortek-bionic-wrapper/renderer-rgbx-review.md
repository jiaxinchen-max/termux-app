# RGBX能力检测修复自查

本次为直接源码自查，不冒充独立评审。修改仅在已批准的rendererTestCapabilities和直接测试内；此前解码／shader源码及测试散列未变。检查RGBX RGB字节和不透明alpha、实际AHB stride、两坐标、失败闭合、GL/EGL/AHB资源清理、共享EGL配置不变和旧current context恢复。自查补充了显式-legacy-drawing保留和对应测试。

小米11直接链接生产对象的32项实际EGL/GLES/AHB及失败注入测试通过；旧对象在正常RGBX用例错误启用legacy，新对象正确通过。正常本地构建的APK保持原名和签名、无testOnly，分配ELF节与新库一致，206项资产与当前源码相同，下载已完整匿名回读核对。被testOnly断言拦截的中间包没有作为交付产物保留。

没有开放MUST_FIX。独立能力测试不替代游戏显示、颜色／方向、退出和再次启动；新APK仍由用户手动安装。先完成glibc验收才推进PRoot／Hangover；Mali、PE64和严格Harness门禁不作通过结论。未暂存、提交、推送或自动安装。
