# Vortek 呈现优化与交付

实现单次尺寸查询、交换链错误反馈、默认关闭的聚合计时、逐帧详细日志开关、独立 Glamor AHB GPU 导入与窗口复制、软件 staging 复用。内置队列拒绝时完整清理；独立 RPC 保持 GPU 消费完成后 ACK。

按用户“发布组件,编译出apk”授权发布 libxserver-21.1.16-r11：xorg-server 21.1.16-11、termux-render 0.2.1，保留 r10。六个 deb 及完整源码/配方/说明/校验和共12个附件，均验证匿名完整下载和 SHA256。App 的独立XServer、共享bridge及桌面载荷哈希已统一。

本地 assembleDebug 成功；ARM64 APK 校验签名、原证书、对齐、无testOnly、安装脚本与原生库一致。清除 Gradle ZIP 增量打包空洞并重新签名，所有载荷内容逐项相同，文件从66066583减至55620321字节。位于 artifacts/apk-download/termux-app-vortek-r11-20261228-arm64.apk，文件对象下载链接已匿名完整下载核验。详细记录见deployment-verification.json。

4组host原生与4项Python聚焦检查、已有X11引用测试、ASan/UBSan适用故障注入、JNI/ARM64编译、远程组件编译通过。本轮索引路由、XServer脚本契约、60项桌面恢复先决条件fixture通过。直接自审无开放MUST_FIX，非独立审查。

用户手动安装后授权真机验证，已核对小米11 APK哈希与交付一致。设备独立组件原为r10，使用交付APK内原始安装脚本升级至xorg-server 21.1.16-11、termux-render 0.2.1，Xlorie哈希匹配，dpkg audit为空。

通过App界面，以glibc Wine10、1366x768、Vortek r1、dxvk_verteck_1.10.3及Zink27启动古剑2；外部r11与内置XServer均在Zink/GLX探测阶段失败，报zink_hardware_renderer_mismatch。Vortek设备内存提交和Vulkan探测通过，外部Adreno660 Glamor初始化通过，但游戏未执行，真实GPU呈现、颜色/原点/遮挡/窗口变化、输入及FPS均未验证。详细诊断还发现ICD声明Vulkan1.3而loader接口为v3（加载器要求至少v5）的警告，尚未证明因果。一次因请求未安装validation layer而改变失败原因的诊断样本已排除，关闭该选项后复现原始失败。见device-verification-mi11.json。

已恢复原始游戏配置、libxserver后端和Proot库视图，移除调试变量及临时安装目录；无测试游戏/XServer进程残留，保留r11升级。本轮未修改业务代码、提交或推送应用及子模块。性能收益不作结论，组件仍为预发行；产品一致性与用户验收Pending，不归档。仓库缺少Harness严格门禁，strict-run未执行。
