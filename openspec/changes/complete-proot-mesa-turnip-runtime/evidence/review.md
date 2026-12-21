> 历史记录：此前整体禁止 Hangover 使用 x64 DXVK 的判断已由 `complete-hangover-dxvk-readiness` 修正；此文件其余内容保留原轮次证据，不代表本轮验证。

# 自审

确认菜单/索引/安装/冻结/准备/启动使用相同选择 ID，私有驱动绑定不修改 guest /usr。生产提取器保留 native 安装原格式，API 元数据与 ELF 均在准备前验证；依赖检查失败终止，不选择其他版本。Java 与 shell 角色白名单和 receipt 哈希匹配。

Hangover 走 ARM64 原生 Wine，修复设置命令误用空 GUEST_WINE；外部 Box64 仅在普通 Wine/Proton 依赖中出现。索引现有普通 PE D3D 包不对 Hangover 显示或放行。

工具缺失时只安装宿主 7zip，不为 proot 引入完整 Termux GLIBC 核心。包管理器使用 noninteractive/conffile 参数，成功失败输出均有回归。

未发现仍开放的 MUST_FIX；实际 APK 界面与游戏运行待验收，不能当作已完成设备 UI 验证。
