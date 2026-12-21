# 设计

## 组件与安装
维持六个现有 Turnip ID 和哈希，核验 ELF 为 AArch64、GLIBC/动态依赖及 KGSL 后增加 rootfs_proot 范围。安装器复用受限 7z stdout 提取器，将嵌套包提取为私有版本目录 lib/libvulkan_freedreno.so 和 lib/vulkan-api-version；保留原嵌套包供 glibc 发布使用。只允许已核验载荷；手动 Turnip 导入须校验 ELF，guest 依赖检查负责拒绝不兼容库。

## 冻结与启动
新增 TURNIP 绑定角色，严格校验组件 ID、guest 目标和 receipt，Java 与 shell 使用同一契约。挂载到 /opt/games-runtime/<id>/lib，ICD 放在每个 prefix 的 termux-boxmeta，library_path 使用 guest 路径；不得写 guest /usr 或切换全局共享库。准备及启动时用 guest ARM64 loader --list 检查所选驱动依赖；错误终止，不降级或选另一版本。清除 VirGL/软件渲染遗留环境。WineD3D 使用基座 Zink，经选定 Turnip 渲染。

## 架构
Hangover 是 ARM64 Unix Wine，直接调用 guest Vulkan loader，不添加外部 Box64 依赖或覆盖 HODLL。普通 Wine/Proton 是 x86_64 Unix Wine，经独立 Box64 包和原生 Vulkan 包装加载 ARM64 驱动。后续 `complete-hangover-dxvk-readiness` 修正此前混淆 Unix 与 Windows 架构的判断：Hangover 支持 x64/x86 DXVK，也支持 ARM64EC；优先选择同包 ARM64EC，否则使用 x64，syswow64 使用 x86。普通 WineD3D 外来实现仍限制为 Box64，Hangover 保留内置 WineD3D 与原生 Vulkan。VKD3D 新资源接入不在此次 Mesa 任务范围。

## 风险与回退
GPU 是否支持由真实 KGSL/运行验证决定，模拟器不证明 Adreno 兼容。安装器必须保留 glibc 的原嵌套布局和原始签名校验。回退撤销本变更，无历史数据迁移。保护路径清单和 Harness 脚本缺失，记录 Unavailable；授权为本轮明确修复指令。
