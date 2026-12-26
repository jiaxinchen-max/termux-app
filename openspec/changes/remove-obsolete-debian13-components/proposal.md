# 清理已停用的 Debian 13 组件

## 问题与目标

当前 PRoot 配方仅接受 Ubuntu 26.04，组件索引和离线菜单却仍包含 Debian 13 镜像及三个旧前缀。全量恢复包因此多带 329,611,644 字节的组件下载包。

用户在明确四项名称、用途和预计节省量后要求“一起清理掉”，已确认本变更范围。

## 已确认范围

- 从 APK 组件索引、共享菜单、组件库当前目录及恢复包输入中移除 `rootfs_debian13_hangover_pdb2_minimal`、`rootfs_prefix_hangover_pdb2`、`rootfs_prefix_wine10_wow64`、`rootfs_prefix_proton11_wow64`。
- 保留 Ubuntu 26.04 镜像、三个 `_ubuntu2604` 前缀及其余组件的完整元数据和归属关系。
- 清理编译机这四项缓存，使用已缓存的其余 81 项重建并验证恢复包，验证成功后替换现有恢复包。
- 不增加旧数据迁移、旧目录兼容或运行时删除用户已安装容器的逻辑。

静态清单清理不修改 HTTP 契约，`api_docs` 为 N/A。离线组件可选范围改变，`product_docs` 为 Required，最终验收后维护能力文档 `docs/product/runtime-components.md`；当前仅登记 Pending。
