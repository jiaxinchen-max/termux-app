# DXVK 2.3.1 / Vortek D3D9 专项构建

本目录为独立实验组件的固定来源、补丁及构建工具。普通构建默认关闭专项开关；
专项构建只输出 PE32/PE64 的 `d3d9.dll`，不能代替完整 DXVK 或提供 D3D11/12 支持。
当前未通过完整游戏验收，不接入正式索引、不覆盖现用组件。

## 实现边界

- 基线：官方 `037d0fa1ad093065b18dad968d5898cbcd143e0e`（2.3.1）。
  已包含古剑二相关的 Exp/ExpP 浮点修复。
- 在独立专项构建且设备名为 `Vortek (` 开头时，按实际能力启用 robustness2。
  不修改 Vulkan 设备支持位。其他设备和普通构建保留原有要求。
- 缺少空描述符时，为空采样纹理、常量及顶点输入绑定真实零资源；纹理维度、
  初始化顺序及 device 生命周期明确。暂未实现的空 storage/texel 描述符明确失败。
- 保留 D3D9 相对常量读取的边界选择。此方案不等于实现通用 robustness2 扩展。
- 动态渲染、synchronization2、timeline semaphore 等其他必需能力仍须真实存在。
  能创建设备也不能代替实际呈现、3D 场景和退出后重启验证。

## 在组件编译机构建

依赖 Python 3、Meson >= 0.58、Ninja、支持 Vulkan 1.2/depfile 的 glslangValidator、
MinGW-w64 >= 10。所有输入的固定版本和 SHA-256 见 `sources.json`。
可将对应归档放进本目录的 `inputs/` 以离线构建；归档仍必须通过散列检查。
`inputs/`、编译产物和中间状态放在工作目录，不提交到仓库。

```sh
bash tools/wine/dxvk-vortek/build.sh /absolute/new/dxvk-vortek-build
```

如现成 glslang 不满足要求，可使用清单中固定的 glslang 源码构建工具；没有自动
安装或更新系统软件的行为。组件在远端构建；若后续需要更新 APK，APK 在本地构建。

## 查询真实必要能力

在包含 Vulkan 1.3 头文件和 ARM64 glibc Vulkan loader 的组件编译环境中：

```sh
aarch64-linux-gnu-gcc -std=c11 -O2 -Wall -Wextra -Werror \
  tools/wine/dxvk-vortek/required-features.c -lvulkan -o required-features
```

通过实际 App 进程上下文启动 Vortek 服务端，客户端使用选中的 Vortek ICD 运行探针。
探针逐项输出 feature，实际尝试用核心必要特性创建设备；存在缺项返回 2，其他错误
返回 1。成功标记明确说明没有测试渲染。禁止把 adb run-as 直接加载 Android GPU 的
权限结果当作实际 App 支持情况；不要给探针结果增加人工“通过”覆盖。

完整验收先固定 glibc Wine10 + Vortek 和同一古剑二存档，验证地面、人物、颜色、
方向/比例、退出与再次启动；通过后再评估 PRoot，最后评估 ARM64 Hangover。

`render-probe.c` 可在组件编译机分别用 `i686-w64-mingw32-gcc` 和
`x86_64-w64-mingw32-gcc` 加 `-std=c11 -O2 -Wall -Wextra -Werror -ld3d9 -luser32`
编译。在隔离目录与对应架构的候选 DLL 并排放置，使用 `d3d9=n` 运行。探针在
独立渲染目标上清屏，读回并逐像素比较 1024 个像素；不依赖可见窗口的 Present。
成功标记明确排除屏幕呈现和采样测试，不能用该结果代替空纹理/常量测试或游戏验收。

## 来源与许可

DXVK 及补丁基于其 zlib 许可；零资源实现参考上游提交
`6482898167d9970250b9d73a7ee83ac615414ae2`，不是复制未知 DLL。
构建载荷包含上游 LICENSE、静态 libdisplay-info 的 MIT 许可和源码/补丁/工具链来源记录。

## 当前实测边界（2026-12-23）

小米11实际 App 终端上下文中，对同一客户端探针分别指定 Vortek r1 和 Turnip v6.6：

| 查询项目 | Vortek / Qualcomm 512.530.0 | Turnip / Mesa 26.99.99 |
| --- | --- | --- |
| vulkanMemoryModel / hostQueryReset / timelineSemaphore | 全部为 1 | 全部为 1 |
| synchronization2 / dynamicRendering | 均为 0 | 均为 1 |
| robustBufferAccess2 / nullDescriptor | 均为 0 | 均为 1 |
| 核心必要项探针退出码 | 2（缺项） | 0（只验证设备创建） |

汇总结构与独立扩展结构的查询结果一致。Vortek 在缺项时仍返回设备创建成功，
不能据此宣称相关命令可用；探针按查询缺项返回失败。小米11原生驱动路径因此
仍不能完整验收本分支；需要真实支持动态渲染和 synchronization2 的设备，或另行
实现对应命令的真实转换。该结果不能代表所有 Mali 驱动，也不是游戏绘制通过。

两种架构均实际加载到 `v2.3.1-vortek-r1`：Vortek 下 `CreateDevice` 返回
`D3DERR_NOTAVAILABLE`，日志明确指出缺少 synchronization2；Turnip 下离屏清屏后
分别读回 1024 个像素，差异均为 0。隔离环境中的可见窗口 Present 检查两种架构
均超时，不能报告为通过；零资源采样分支也尚未执行验证。因此不发布正式替换包。
