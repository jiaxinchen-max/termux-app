# 设计

## ABI 与冻结
新增共享的 proot DXVK 载荷解析器，使用 PE 头与 DLL 标志检查每个实际载荷，拒绝符号链接、目录逃逸、含糊布局和混用架构。普通 Wine 的 64 位目录只允许 AMD64；Hangover 在同一冻结组件内优先选择 arm64ec（ARM64EC 或 ARM64X），否则选择有效 x64。低位目录为 x32 或唯一 x86，归一为 syswow64。不能把普通 ARM64 DLL 当作 ARM64EC。
冻结时传入容器 translator，重装刷新绑定时也使用原 snapshot 的 translator；启动重新核验实际 DLL 和 64/32 位组合后再复制。保留 native 覆盖与 WineD3D 切回流程，不覆盖 Hangover HODLL/HODLL64，也不启动独立 Box64。现有组件不额外新增网络资产；ARM64EC 可通过包含对应架构的 proot 自定义 DXVK 包使用。

## 准备与安装
Turnip 就绪判定调用生产载荷校验，安装记录不等于所需驱动库存在。缺失时进入既有依赖下载/提取链路；安装器发现目标 immutable 目录无效时采用本任务的新目录，成功校验后才发布 active。已安装的正确版本可直接复用。终态 INSTALLED 但文件仍无效须立刻失败，不能等待超时或无限重试。保持原归档、ID、URL、SHA 与 glibc 发布契约，不迁移旧目录、不改游戏 prefix。

## 验证与风险
回归 Hangover 无额外 Box64、普通 Wine 禁止 ARM64EC、x86/x64/ARM64EC 配对、菜单和手动导入策略、畸形 PE/符号链接、缺失规范化库的重新提取以及正确安装复用。使用真实已核验 Turnip 和 DXVK 档案；设备探针只在自建临时目录执行。完整游戏/UI 未安装验收则明确列为待验证。
仓库 Harness 工具和规则文件缺失，严格门禁标记 Unavailable。回退只撤销本轮代码与脚本，新 immutable 目录不影响原版本；不修改原生子模块、服务器配置或用户游戏数据。
