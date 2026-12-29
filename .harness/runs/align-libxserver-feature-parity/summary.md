# libxserver 功能对齐：候选完成

已按批准范围实施：独立组件身份统一为libxserver，实际Debian包名xorg-server、可执行文件Xlorie及App内置libXlorie.so保留；没有添加旧数据、旧配置或旧协议迁移/别名/fallback。

公共协议、角色/布局握手、异步双向剪贴板和焦点分发、笔/擦/接近状态、会话隔离、外部窗口/AHB RPC及Vortek fence同步已实现。窗口呈现使用明确的CPU staging路径；真实设备效果和性能尚未验收。

组件在编译机/workspace/libxserver-feature-parity隔离构建，r9正确提交ebf4a76固定，未覆盖共享源码checkout；APK在本地真实增量编译。六个候选deb已准备，安装入口及桌面各组桥接下载地址/哈希一致，协议标记要求为2。release libxserver-21.1.16-r10已按用户授权发布为prerelease；六个deb以及源码、配方、来源和校验附件全部匿名完整下载校验通过。

验证：三组ASan/UBSan原生host测试、25项聚焦Java测试、11项Vortek shell测试、60项恢复先决条件fixture及安装pin路由测试通过。1项依赖既有Vortek客户端产物的Java测试跳过。XServer脚本契约通过。全量Java尝试出现IDE资源加载/断言失败后中止，不能宣称全量通过。APK签名、对齐、ARM64、无testOnly、新脚本及新native载荷核对通过。

候选 APK 由用户手动安装到小米11，设备 APK SHA256 与交付一致。本地构建及聚焦测试结果如上；本次没有提交或推送代码。用户已授权设备 App UI 验证，整体验收及产品文档一致性仍为 Pending。

发布地址：https://github.com/jiaxinchen-max/xserver/releases/tag/libxserver-21.1.16-r10 。release tag指向r9基线，新增代码在源码/补丁附件中；未冒称已提交至tag源码树。APK下载服务本地完整下载及哈希校验通过；外部代理网关需用户登录，当前无用户会话的HEAD返回401，未声称外部匿名下载已通过。

小米11验证：代理地址经用户更正为192.168.1.5:7897后连通，原installer安装成功；xorg-server21.1.16-10、termux-render0.2.0、协议2标记及两个ELF哈希核对通过。设置已实际选择libxserver，glibc桌面、glibc《古剑奇谭二》及Ubuntu26.04/Hangover11.16同一游戏已有画面；游戏方向键/Enter和glibc触控板点击有实际响应证据。三个测试任务均经App菜单退出，当前回到原Proot游戏库，无Xlorie/wineserver残留。

未完成项与异常：桌面文件管理器系统菜单后续响应异常原因未定；虚拟控制器未验证。先前内置后端host_process_lost已由Android exit-info确认同一App PID被LOW_MEMORY终止，仍需内置路径回归。剪贴板、Unicode/焦点、手写笔、Vortek实际游戏、普通PRootWine及模拟器矩阵未验收。详见mi11-ui-verification.md及evidence/mi11-verification-state.json，不提前宣称功能全通过。
