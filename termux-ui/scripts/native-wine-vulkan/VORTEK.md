# Vortek GLIBC 客户端构建

仅在组件编译机的 Debian ARM64 交叉编译环境构建组件。APK 在本地构建。

固定源为 `brunodev85/vortek@b1730c5def9b575672e671aee11d79ae7adc63d1`，
与仓库中的 Termux:X11 服务端请求码、序列化、两个 ring buffer 协议一致。
不能替换成 latest：新版本已改变共享内存协议。

```sh
curl -fL --proto '=https' --tlsv1.2 \
 https://codeload.github.com/brunodev85/vortek/tar.gz/b1730c5def9b575672e671aee11d79ae7adc63d1 \
 -o vortek-source.tar.gz
printf '%s  %s\n' eef892505c77fb6f3cc7bc78a151662ffb77bab934e5eeff8ead7270a6734c82 vortek-source.tar.gz | sha256sum -c -
mkdir vortek-source
tar -xzf vortek-source.tar.gz --strip-components=1 -C vortek-source
bash termux-ui/scripts/native-wine-vulkan/build-vortek.sh \
 "$PWD/vortek-source" "$PWD/vortek-build" "$PWD/tools/wine/vortek-probes/probe.c"
```

依赖：cmake、Python3、aarch64-linux-gnu GCC/binutils、ARM64 glibc/Vulkan/X11 开发库。
构建补丁移除 Winlator 固定 socket 和 RUNPATH，保留 LGPL-2.1 许可证。
产物独立包含 ARM64 ICD、设备/显存/提交/呈现探针及完整性清单。
服务端使用 Android 系统 Vulkan；不加载 Turnip 或 Zink。

r2 保持 termux-v1 wire 协议，实现 loader interface 5 的版本协商和物理设备函数查询。
协商及函数查询不连接 broker，实际全局调用才初始化连接。实例版本查询和物理设备
properties/properties2 均取底层版本与桥接上限的交集，不把 Vulkan 1.1 设备抬到 1.3。

Vortek 客户端配套 `mesa-zink-vortek-24.1.7-20261228-r1`，仅在 GLIBC 客户端
子进程设置 `ZINK_DESCRIPTORS=lazy`。Turnip 保留原 Zink 27 组件。`--zink` 探针
使用 `mesa zink` 引擎名，查询 Zink 视图下的扩展和 feature；`--zink-dxvk2` 还
验证 DXVK 2 所需 robustness2。设备缺少需求即失败，探针通过不能代替 GLX 和游戏画面验收。

`shared-vortek-client-r4.tar.xz` 发布前须记录大小、SHA256、最低 glibc、
协议散列、构建环境和真机结果。公开 release 与 APK 索引更新必须使用同一实际文件。
不得在正式索引中填不存在的 URL，或用临时测试地址作为正式组件源。

在真正的 Termux 应用进程上下文执行设备测试，不能用 adb run-as 的 GPU 访问结果代替。
必须验证连续连接、正常退出及后续再次启动；单次成功不能证明服务端生命周期正确。
PRoot 绑定宿主 tmp 到 `/tmp`，客户端 socket 为 `/tmp/.vortek/V0`。
Hangover 使用 ARM64 loader 和 Wine，不额外运行 Box64。

## r3 XCB 候选（已发布，真机验收待完成）

r3 补齐 XCB WSI 并沿用 XID 交换链协议，查询实际 graphics 队列和 TrueColor visual。
broker 必须包含本次 `instance_extensions.h` 修复，消费桌面 XCB 扩展而不转发给 Android ICD。
`--zink` / `--zink-dxvk2` 的 Zink 阶段必须完成一帧真实 XCB 呈现，输出
`VORTEK_XCB_PRESENT_OK frames=1`；`--present-xcb` 提供十二帧测试。
缺扩展或入口立即失败，不能据此跳过后续 GLX 或游戏验收。
r3 已发布至 `wine-vortek-xcb-20261229-r1`，组件库和 APK 正式索引已同步。
必须安装包含本轮 XCB broker 修复的新 APK，再安装/选择 r3 验证；不覆盖已发布的 r2 归档。
