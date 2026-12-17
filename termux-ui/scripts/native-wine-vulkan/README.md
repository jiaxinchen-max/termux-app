# Native Wine Vulkan 与 Turnip 候选构建

本目录属于 `fix-native-wine-vulkan-and-update-turnip`。固定输入、在指定远端隔离工作区构建；禁止直接重跑会删除共享目录的历史配方。

## Wine 10.0

输入为已准备的 Wine 10.0 Termux 补丁源码；原始 `wine-10.0.tar.xz` SHA256 为 `c5e0b3f5f7efafb30e9cd4d9c624b85c583171d33549d933cd3402f341ac3601`。构建会记录全部准备后源码的摘要，须连同源码/补丁归档保存。仅提供相同 VERSION 不能证明补丁相同。

在 Ubuntu 18.04 x86_64 上使用原 Unix GCC 7.5 ABI 基线，并将 xpack MinGW GCC 12.4 工具链加入 PATH：

```sh
bash build-wine10.sh /absolute/prepared-wine-source /absolute/new-build-work
```

显式 `--with-vulkan` 和 `SONAME_LIBVULKAN` 检查使缺前提时失败。`package-wine10.sh` 检查最终 Unix/PE 模块和真实 X11 Vulkan 实现，保留原 staged debug 文件，只从候选副本中的 Unix ELF 去除调试信息；PE 文件逐字节保留，校验 Wine builtin 标记与架构。完整编译和安装成功后，可以单独运行该脚本继续验证/打包，不能对半成品宣称构建成功。

输出 `wine-10.0-vulkan-r1.tar.xz` 用于既有自定义 Wine 导入；`glibc-wine-10.0-vulkan-r1.tar.xz` 是 `glibc/glibc_wine_10.0` 的待发布目录归档。正式目录发布还需要与该成品摘要绑定的预置 prefix 资源及索引配套验证，不能只替换 Wine 下载地址。`rebind-prefix.py` 使用 Python 3.11+，从摘要锁定的已发布 Native Wine 10.0 skeleton 生成新 revision 的配套 prefix 元数据；输入仅限构建归档，禁止使用用户游戏 prefix。输出使用现有生产 restorer 在隔离路径验证。当前配方没有修改线上索引或用户 prefix，也未证明自定义 Wine 在 UI 中的 prefix 准备链完整可用。

## Android 安装归档兼容

两种 Wine 归档共用 `package-wine-archive.sh`，将硬链接写入独立普通文件；自定义导入归档保留原有相对符号链接，组件目录归档沿用解引用目录入口的方式。GNU tar 的 `-h` 本身仍会输出硬链接；必须同时使用 `--hard-dereference`，避免 Android SELinux 拒绝 `link(2)`。这只改变归档表示，Vulkan/PE 字节与可执行权限不变。回归测试：`PYTHONDONTWRITEBYTECODE=1 python3 termux-ui/scripts/test-wine-archive-packaging.py`。

## Turnip

固定来源 `https://github.com/lfdevs/mesa-for-android-container`，标签 `mesa-27.0.0-devel-20261129-r1`，提交 `406c855703729224ee9eb2cbe9334f687167f99d`，源码归档 SHA256 `00cf67dfb00b2b070322ab515eeef07b1cd1175dbad491304a6ecf1055ac9b61`。此版本是开发版；不能用 VERSION 不同的 main 替换。

在独立 Debian 13 rootfs 中准备 GCC/G++ 14 AArch64 交叉工具链、Meson、Ninja、glslang、7zip，以及 arm64 的 X11/xcb、zstd、expat 等开发依赖；所有 apt 修改仅发生在该副本：

```sh
bash build-turnip.sh /absolute/fixed-mesa-source /absolute/new-build-work
```

目标为 AArch64/Linux/glibc、KGSL、X11；不适用于 Bionic。产物保留许可证、源码身份、实际生成 ICD 的 API 元数据、ELF/依赖和摘要证据。驱动仅依赖已有 glibc 库，不捆绑 libc/loader。自定义 `.tar.xz` 和标准 `.7z` 分别用于文件导入和组件目录。

Mesa 24.1 (`native-turnip-v6.5`) 与 Mesa 27 为独立选择，默认选择保持。没有新增自动回退、备份或恢复机制。ICD 的 API 版本不代表设备实际能力，小米 11 必须按实际枚举记录。

## 验证

```sh
PYTHONDONTWRITEBYTECODE=1 python3 termux-ui/scripts/test-native-turnip.py
```

从仓库根目录执行。测试使用项目 `build/agent-tmp`；构建脚本的 TMPDIR 也在各自工作目录。`vulkan-probe.c` 覆盖 loader、设备枚举、窗口表面和交换链创建，不执行绘制；`d3d9-probe.c` 覆盖纹理绘制、四象限像素读回和 Present，必须配合选定 DXVK 与独立 prefix 在设备执行。两者均不能替代实际游戏同场景画质、输入和声音验收。

2026-12-17小米11验证：从正常应用安全域运行，新Wine10的32/64位Vulkan窗口表面和交换链均通过；DXVK2.3配Mesa27及Mesa24.1的两种架构均完成四象限纹理GPU读回和Present。Mesa27在Adreno660实际枚举API1.3.368。ADB run-as安全域的Wine/glibc异常不能替代正常应用域测试。游戏仅取得Wine9.3加Mesa27的D3D9交换链日志，GDI抓屏无有效场景，黑地板修复尚未验证。

正式资产发布、索引启用、APK 安装和 Git 推送需有各自授权。未取得匿名下载验证的地址不能写入正式索引。
