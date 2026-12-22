# 完善游戏帧率显示

## 问题与批准范围
现有“显示帧率”仅把 GAMES_SHOW_FPS=1 转为 GALLIUM_HUD=fps，DXVK／GPLAsync／VKD3D 的 Vulkan 路径没有可见显示，关闭也未明确移除旧 HUD 设置。用户在获知上述问题后要求“完善支持一下”，批准补齐各渲染路径的帧率显示。

## 目标
游戏运行画面左上角使用统一 Android 叠加层，每秒显示一次 X11 实际输出帧率，复用“性能”页已有采样，不依赖 Wine 位数、glibc／PRoot、Hangover／Box64 或所选 D3D 组件。关闭时不显示该层；进入后台、连接断开、退出时停止显示，不吞鼠标或触摸。无样本显示 FPS —，真实零帧显示 FPS 0。

## 范围与边界
不新增驱动、Vulkan layer、DLL、权限、静态资产或网络依赖；不改 Hangover 架构。显示口径是 X11 输出而非引擎内部渲染，使用设置项 tooltip 明确口径及重启生效。移除 GAMES_SHOW_FPS 对两个启动脚本中 Gallium HUD 的映射，避免同一开关产生双重 HUD；用户显式设置的独立驱动 HUD 环境变量继续属于高级环境配置。

不考虑旧数据，不添加迁移、兼容目录或历史状态兜底。复用冻结启动规格里的当前 GAMES_SHOW_FPS；运行中修改配置只影响下次启动。

## 文档、基线与交付
基线和远端均为 fd16020fe2762c28410664816d86c75eb9e158f7，保持当前检出，保留控制器等无关未提交改动。api_docs=N/A，无 HTTP API 变化；product_docs=Required，能力文档 docs/product/wine-runtime.md，consistency=Pending，最终验收后维护。Harness 引导、verify.sh 和 OpenSpec CLI 缺失，使用本地规划与聚焦验证，不宣称严格门禁通过。完成本地编译和行为回归；APK 保持原文件名、无 testOnly，由用户手动安装。沿用用户以后修复应完整提交的要求，仅提交本次相关修改，本轮不推送、不自动安装或归档。
