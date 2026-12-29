# 小米11原生崩溃栈定位（2026-12-29）

用户授权范围：抓取原生崩溃栈并继续定位。本轮未修改业务实现、未重新发布、未构建 APK、未执行 Git 暂存/提交/推送。

## 已证实的故障

glibc GLX 探针的直接崩溃原因是 Zink Kopper 调用了空的 `vkCreateXcbSurfaceKHR`。Vortek 当前客户端实现了 Xlib WSI，缺少 Zink 在 X11 上使用的 XCB WSI；当前 broker 的实例扩展枚举与过滤也只处理 Xlib。先前的 `have_EXT_custom_border_color` 警告并非本次空地址调用的直接原因；其对后续渲染的影响尚未验证。

固定设备与载荷：小米11 M2102K1C / Android14 / Adreno660，APK SHA256 为 `0acda288dd768e9533bbfbcb1ecdf9f24d75abd3d39d7cdb35b6cd714c7636bc`；Vortek r2 库及 Zink24.1.7 库 SHA256 均与发布产物一致。此次采栈使用 libxserver；上轮已确认两套 XServer 均在相同 GLX 探针阶段失败，本轮未重新采内置后端调用栈。

## 调试证据

使用手机已有 GDB18.1，保留原有 loader、库搜索路径、lazy descriptor 和 Vulkan broker。临时将 `timeout` 包装为仅在 glxinfo 命令处启动 GDB，诊断超时90秒，其他命令仍调用原 coreutils timeout。没有替换业务库或绕过 Vulkan/GLX 检查。准备期间出现的包装器路径/多调用程序参数错误均发生在采集前，已修正，不作为产品失败证据。

成功采集三次：

- `launch-fb50a1b0-784a-4838-836b-a24da880feaf`：SIGSEGV、寄存器、全部六个线程调用栈。因 PC=0 时反汇编负地址，首份记录提前结束；后两份补齐映射与反汇编。
- `launch-3ab9489d-8b16-431b-9232-e6e0b1d3c156`：加载同一构建的符号，补齐共享库映射、ELF区段、反汇编及信号信息。
- `launch-463b5015-9a2a-4184-a7b0-def8e8b4c17e`：补齐 XCB 参数、空函数指针及 ICD 入口直接查询。

Zink 符号来自编译机原始未 strip ELF，Build ID `992bd68ecaed77ee9186464bba0af814a59ae9e9` 与发布库一致。使用仅含符号的分离文件，未替换手机运行库。该 release 构建没有 DWARF 行号，因此源码行定位由同构建符号、指令和原始源码交叉对应，不能宣称取得了逐帧源码行调试信息。

主线程核心调用链：

```text
glxinfo / GLX make current
  -> driBindContext
  -> dri_make_current
  -> st_api_make_current
  -> st_framebuffer_validate
  -> dri_st_framebuffer_validate
  -> kopper_allocate_textures
  -> resource_create.isra
  -> zink_kopper_displaytarget_create
  -> vkCreateXcbSurfaceKHR (NULL)
  -> PC=0 / SIGSEGV / si_addr=0
```

最末一帧归一化返回地址 `zink_dri.so+0x7e3c50`，出错调用指令 `+0x7e3c4c: blr x4`；`x4=0`，其值从 `screen+11424` 读取。入参 `sType=0x3b9add88=1000005000`，即 `VK_STRUCTURE_TYPE_XCB_SURFACE_CREATE_INFO_KHR`，窗口 XID 为 `0x200003`。对应同构建 `zink_kopper.c:94` 的 `VKSCR(CreateXcbSurfaceKHR)(screen->instance, xcb, NULL, &surface)`。

保留原始崩溃状态后直接查询当前 ICD 的函数表：

```text
vk_icdGetInstanceProcAddr(instance, "vkCreateXcbSurfaceKHR") = NULL
vk_icdGetInstanceProcAddr(instance, "vkGetPhysicalDeviceXcbPresentationSupportKHR") = NULL
vk_icdGetInstanceProcAddr(instance, "vkCreateXlibSurfaceKHR") != NULL
```

源码对应：客户端构建快照 `host-client/src/vulkan_calls.c:1961` 实现 Xlib surface，其分发表未注册 XCB 入口；broker 的 `termux-x11/src/main/cpp/third_party/vortek/vortekrenderer/src/request_handler.c` 中，`vt_handle_vkCreateInstance` 的过滤列表、`vt_handle_vkEnumerateInstanceExtensionProperties` 的新增列表均只有 surface/Xlib，没有 XCB。Mesa 的扩展校验仅在 `have_KHR_xcb_surface` 成立时补失败处理函数；本组合未宣告该扩展，Kopper 路径仍最终触发空调用。

原始调用栈最后的主程序帧出现 GDB `previous frame identical` 提示；这是采集的展开边界，不据此额外断言发生了栈损坏。已解析的 Zink 崩溃帧、寄存器、指令及 API 查询相互吻合。

## 建议修复范围（尚未实施）

1. 在 Vortek 客户端真实实现 XCB surface 创建及呈现支持查询，并注册 ICD 分发，沿用现有窗口 XID 到 broker 窗口的路径；不得只增加扩展名或返回虚假支持。
2. broker 同步枚举与消费其已实现的桌面 XCB WSI 扩展，避免把桌面扩展直接传给 Android 原生 ICD。
3. 前置探针覆盖 XCB 扩展、入口、真实 surface/交换链和 acquire/submit/present/清理；保留 GLX 实际上下文探针。缺失入口应明确失败，不能继续解引用空地址。
4. 先验收 glibc 两套 XServer 的 GLX、游戏画面、退出/再次启动，再验证 PRoot/Hangover。其他渲染特性或画面问题只能在越过本阻断后另行判定。

不修改 Android GPU 特性上报，不禁用 Kopper 作为绕行，不增加软件回退或旧数据兼容。后续业务改动需先更新并确认规划；需发布时分别更新客户端组件和包含 broker 的 APK。回滚保留当前已发布 r2/Zink24 产物，诊断本身无需数据迁移。

## 恢复与结论边界

原 glibc profile、last-success、PRoot profile、后端 marker 逐字节恢复；两份 SharedPreferences 键值与采集前相同。原 timeout 符号链接及正常执行已恢复，包装器备份和远端诊断目录已删除，GDB/探针/Xlorie 诊断进程无残留。App 恢复 Proot 页面后返回桌面并执行关闭屏幕，设备报告 Dozing。已安装的新组件保留。

GLX 与游戏验证仍未通过，Wine 游戏尚未执行；本轮仅完成原生崩溃定位。Harness bootstrap 和 strict verify 脚本仍不存在，不声明 strict gate 通过。

完整证据：`/home/user/workspace/task-state/fix-vortek-zink-initialization/native-backtrace-mi11/` 下的 `gdb-{first,second,third}.txt`、`launch-capture{1,2,3}.*`、`cleanup-result.json`、原始源码快照及截图。
