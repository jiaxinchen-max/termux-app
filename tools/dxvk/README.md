# DXVK 1.10.3-async 的 D3D9 指数修复

本目录将上游 `e9a0fec5b3f03c460a8945a6599c99374d6ea614` 的 Exp/ExpP 修正
回移到固定的 1.10.3；保留既有 Async 行为，不提高 Vulkan 特性要求，不修改设备声明。
仅在 `d3d9.floatEmulation = true`（Enabled）时限制指数结果为 `FLT_MAX`；
Strict、Disabled 沿用原语义。自动模式是否选择 Enabled 仍由实际设备决定。

`sources.json` 固定源码、补丁和散列。Async 来源为 Sporif 的 `dxvk-async-af418dc.patch`，
其一处上下文适配 1.10.3 中已改为非 const 的 `m_device`；没有修改补丁增删的逻辑。
完整构建增加 MinGW 既有 StateBlock UUID 的编译检测，旧/新对照相同，避免重复声明。
浮点补丁保留上游原始行为差异，以 `--fuzz=0` 应用。`prepare.py` 在解包前校验所有输入，
拒绝覆盖既有目录、路径穿越和链接，记录实际版本与来源，避免继承父仓库 git describe。

在指定组件编译机（MinGW >= 10、Meson、glslangValidator、7z）执行：

```sh
JOBS=4 bash tools/dxvk/build.sh /absolute/new/build-directory
```

输出 `control/` 和 `fixed/`，各含 PE32/PE64 完整 DXVK DLL、原 MIT 许可、
构建工具链及来源/产物散列。测试输出使用 x32/x64。安装包遵循完整的当前 native-* 链路：
外层 tar.xz 内为 `glibc/opt/libs/d3d/dxvk-async-1.10.3.7z`，内层 7z 包含
system32/syswow64；启动器将内层解到该组件的私有目录，再复制进游戏前缀。
`package.sh` 可对已编译的 fixed/ 独立重新打包；拒绝覆盖既有输出。
最终归档保留 `native-dxvk-async-1.10.3.tar.xz` 文件名。
对照日志版本 `v1.10.3-async-control`，修复日志版本 `v1.10.3-async-float-r1`。
该脚本不发布组件、不更新索引、不构建或安装 APK。

`float-probe.c` 通过 Wine 内置 D3DAssemble 生成实际 D3D9 shader，以运行期常量
覆盖 Exp、VS1.1 ExpP 的 scalar/vector/掩码、有限/负值/溢出后零乘，
比较每例 900 个 GPU 像素。使用旧/新 DLL 分别运行并比较，不将清屏、编译或
设备创建代替算术测试。Strict/Disabled 采用旧/新结果一致性对照；Disabled 的
溢出数值不承诺与 Enabled 相同。该探针不验证 Present 或游戏纹理效果。

当前构建、真机测试和游戏验收状态见
`.harness/runs/extend-vortek-bionic-wrapper/`；未通过实际游戏验收前不得宣称修复黑地板，
也不得将 glibc 结果推广为 PRoot、ARM64 Hangover 或 Mali 已通过。

2026-12-23 小米11的最终算术对照已完成：两种架构各执行旧/新 DLL × 三种浮点模式
× 11 例；旧 Enabled 各有 5 例溢出错误，新 Enabled 全部正确，Strict 和 Disabled
的逐例读回结果均与旧版一致。Disabled 的溢出用例仍不保证数学期望值；此项结论是
语义保持一致。游戏画面验收另见运行台账，不由这些算术结果推断。


## 跨环境独立候选 dxvk_verteck_1.10.3

`package-shared.py` 复用固定散列的已发布 native Async 修复包，核验内部清单、
32/64 位 PE 架构与补丁来源，重新封装为 `dxvk_verteck_1.10.3/x32`、`x64`。
两个独立封装产生相同字节；保留许可、来源和每文件散列。调用：

```sh
python3 tools/dxvk/package-shared.py /absolute/native-dxvk-async-1.10.3.tar.xz /absolute/dxvk_verteck_1.10.3.tar.gz
```

共享 ID 为 `shared-dxvk-verteck-1.10.3`，显示名称为 `dxvk_verteck_1.10.3`，
在 glibc、普通 PRoot Wine 与 ARM64 Hangover 中可选。
原 `dxvk_1.10.3` / `rootfs_dxvk_1.10.3` 保持官方未打补丁状态，已有 native 包也不覆盖。
新包是 Windows DLL，不是 Unix GPU 驱动；不会改变 Hangover 的 ARM64 Wine 架构。
实际前缀复制与双架构解析验证不代表所有后端或其他 GPU 的游戏画面已通过。
