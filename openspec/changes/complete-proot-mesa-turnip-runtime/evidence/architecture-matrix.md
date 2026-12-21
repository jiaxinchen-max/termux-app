> 历史记录：此前整体禁止 Hangover 使用 x64 DXVK 的判断已由 `complete-hangover-dxvk-readiness` 修正；此文件其余内容保留原轮次证据，不代表本轮验证。

# 架构与载荷核验

| 组件/链路 | Unix 架构 | 加载方式 | Windows D3D 载荷 |
|---|---|---|---|
| Ubuntu Hangover 11.16 | ARM64 | guest 原生 libvulkan.so.1 → ARM64 Turnip | 保留内置 WineD3D；本索引普通 x64 包不可选 |
| proot Wine 10 / Proton 11 | x86_64 经独立 Box64 | Box64 原生 Vulkan 包装 → guest libvulkan.so.1 → ARM64 Turnip | 维持现有 x64/x86 DXVK 与 WineD3D 安装 |
| 6 个既有 Turnip | ARM64 glibc / KGSL | 私有版本目录绑定到 /opt/games-runtime/<id>/lib | 不含 Windows D3D DLL |

原始归档 SHA256 均与索引一致；保留嵌套 7z 供 glibc 旧发布逻辑使用，无资产字节变化、无新下载链接。Vulkan API 元数据：旧包保守声明 1.3.255，新包保留 1.4.368；实际 GPU API 由驱动查询返回。

小米 11 的 6 个版本均在 Ubuntu PRoot 内成功 DEVICE_ENUMERATION_SUCCEEDED，vendor 5143，device 6060001，GPU 为 Turnip Adreno (TM) 660。两台设备 guest loader 对所有版本 --list 成功。此验证不代表游戏画面、X11 surface 或 APK 新菜单已人工验收。

未修改现有用户容器配置、游戏 prefix；探针仅写独立 .proot-turnip-audit 目录。
