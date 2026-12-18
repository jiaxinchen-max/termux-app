# 共享 Windows DLL，分别适配后端路径

使用受控清单 shared-dxvk-<版本> 和 shared-dxvk-gplasync-<版本> 标识本次 19 个版本。新增条目同时声明 glibc_termux_box 与 rootfs_proot，索引与组件库保持一致；现有 ID、默认值和下载资源不变。

原始上游 tar.gz 由现有安全提取器释放到不可变组件版本目录，允许唯一顶层包装目录。激活前验证 x64/x32 的 d3d9/d3d11/dxgi DLL 完整及对应 PE 架构。glibc 发布至 usr/glibc/components/<id>/x64 与 x32，并沿用已安装元数据；PRoot 冻结原始版本与摘要，分别绑定到 /opt/games-runtime/<id>/system32 和 syswow64。

每次启动先验证两套位数，再清除当前 prefix 管理的旧 D3D DLL并复制所选版本。重装共享组件同时刷新已有 PRoot 绑定；卸载仅清除此 ID 的安装源、glibc 发布目录和元数据，不触及其他版本。

Release 使用 upstream-dxvk-* 命名空间；保留源附件、SHA256SUMS、upstream-mirror.json。上传先为草稿，服务器摘要与大小一致后公开；目录更新后才提供选择。只保留稳定代表版，避免 Linux Native/ZIP 重复。DLL 共用不代表 Turnip/Mesa ELF 驱动通用；具体 Wine/Vulkan 要求取决于上游版本。

风险：新版本对驱动/Wine要求可能更高，不自动替换游戏选择；远端更新前重新核对分支，不覆盖其他提交。回滚可回退索引及适配提交，独立目录不更改已有默认运行时。无签名、权限、Gradle依赖、生产部署变更。
