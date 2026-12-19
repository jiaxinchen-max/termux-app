# 独立手柄接口开关的配套 DLL

APK 的 `wine.tar.gz` 与 `GamepadApiPolicy` 必须一起更新。保留单手柄 64 字节协议，GET_GAMEPAD 回包偏移 5 使用映射 Standard=0x01、XInput=0x02、启用 XInput=0x04、启用 DirectInput=0x08。默认同时启用两个接口；这与 DirectInput 轴键映射及 DLL 加载顺序分别保存。

## 固定源码与构建

- 普通 Wine：wine-mirror/wine 的 wine-9.15，GitHub 源码归档 SHA256 为 `735c34c446fe00439d22f42eca9dec91acc0aed3b5164260fc726e03ad8bc60e`。`gamepad-wine-9.15.patch` 来自原载荷的 jiaxinchen-max/Wine-Builds 手柄补丁，保留其版权声明。
- Hangover：Wine 11.16，提交 `3ea3a14941b6a122b892c84141ce9662c008081e`，基础补丁是相邻 `../hangover-controller-dlls/gamepad-wine-11.16.patch`。
- 编译工具：已有 buildroot 内的 llvm-mingw 20260826 ucrt，目标都是 Windows PE DLL，不是 glibc/bionic ELF。构建不修改既有源码和运行时目录。

在编译机的 Hangover buildroot 中创建新的 `/work/controller-api-switches`（重复构建可通过 TASK_DIR 指定另一个目录），将两个基础补丁、`apply-api-flags.py`、`apply-input-lifecycle.py`、`build-dlls.sh` 放到 `inputs/`，并将上述源码归档放到任务目录的 `wine-9.15.tar.gz`。代理建议在 buildroot 外使用 `socks5h://172.17.0.1:7897`，本次比直接 SSH 大文件上传快。

```sh
sudo chroot /home/builder/hangover-11.16-idap/buildroot \
  /bin/sh /work/controller-api-switches/inputs/build-dlls.sh
```

`apply-api-flags.py` 在基础补丁上加入两个接口判断、映射位解析，以及 DirectInput 创建设备时必须处理枚举失败的检查。脚本校验待替换语句数量，源码不匹配就失败，不套用旧 DLL。产出 `out/9.15/{x86_64,i386}-windows/` 和 `out/11.16/{aarch64,i386}-windows/`，每种架构八个 DLL。

随后 `apply-input-lifecycle.py` 将 DirectInput 枚举切到临时 UDP 连接，查询结束显式 RELEASE 并关闭，保留活动 7948 连接和设备身份。Acquire 必须创建连接并成功订阅，失败返回 DIERR_INPUTLOST 并清理；Unacquire 复位读取事件、退订并关闭，下一次 Acquire 重新建立连接。Android 的 GamepadApiPolicy 对 notify=false 仅更新查询身份，只有 RELEASE 或桥接停止才删除已有订阅。关闭 API 仍阻断有效输入，重新开启保留订阅。

活动socket握手完成后以 `WSAEventSelect(FD_READ)` 关联设备读取事件并进入非阻塞模式，移除长期置位的人工事件。读取回调用 `WSAEnumNetworkEvents` 原子确认通知，每次只接收一个完整报文，`WSAEWOULDBLOCK` 立即返回；Winsock在 `recvfrom` 后重新启用电平触发通知，队列未空时自动再次唤醒，避免丢失后续输入。持续推送也会在每个报文后把执行权交还共用线程，鼠标/键盘原始消息不再等待2秒接收超时。短包和过长报文被丢弃，其余socket错误返回输入丢失；取消获取先解除通知、关闭socket，再复位事件，基类在销毁事件前已取消获取。

只重建此次 DirectInput 时，将 `DLL_NAMES='dinput dinput8'` 传入构建环境，产生四种架构共 8 个 DLL，其余 24 个 XInput DLL 保持原内容。

## 验证与打包

`test-api-clients.py <patched-source> <output>` 提取真实的 DirectInput 请求函数、XInput 接收分支和 DirectInput 创建函数，以可控响应覆盖 16 种响应组合和 3 种创建场景。Windows/socket 入口使用桩；这不替代 Android/Wine 设备验收。启用 ASan/UBSan，接收函数因原线格式的偏移 1 整数读法单独关闭 alignment 检查。

`test-input-lifecycle.py <patched-source> <output>` 另外提取真实的连接、查询、Acquire、Unacquire 和状态读取函数，覆盖获取后重复枚举仍能接收按下/松开、临时查询失败不影响活动连接、释放后重新获取、Winsock/socket/option/bind/send/recv 失败、截断和越界响应、接口禁用、排队通知与有界握手，以及空闲立即返回、通知前积压、持续推送公平性、事件关联/读取失败、销毁句柄前解除通知。模拟 peer 的登记只由 RELEASE 清理，用来检验临时查询和失败路径是否泄漏客户端；仍不替代设备验收。

`test-shared-input.py --dll <普通Wine-x86_64-dinput8.dll> --output <scratch-output> --prefix <仓库build/agent-tmp内专用prefix>` 在独立Xvfb/Wine10中编译并运行 `shared-input-probe.c`。假Android peer不发送空闲心跳，真实XTest送入60/120/148毫秒轻点和键盘按键，覆盖鼠标/键盘单独、手柄空闲、持续推送、取消后重新获取，以及手柄按下/松开。`--expect-blocked` 用旧DLL确认反例：窗口收到点击，但同时获取手柄时DirectInput漏读按下。测试校验载荷哈希和实际导出RVA；为防宿主builtin静默替换，仅隔离测试副本DOS标记偏移69..75改成native，其他字节一致。交付DLL保持builtin标记。此测试只覆盖宿主x86_64 Wine10，不能代替Android/WoW64、Hangover或小米11游戏验收。

`test-packaged-policy.py <apk> <output> --serial <adb-serial> [--adb-host <host> --adb-port <port>]` 从实际 APK 按 class_def 提取策略及脱糖运行库所在的原始 DEX，在 Android ART 进程中运行初始化、订阅、查询、接口开关、释放和重新获取验证。仅推送并清理 shell 临时文件，不安装 APK、不启动应用、不修改应用数据。`--expect-newkeyset-failure` 用于对旧包复现缺少 `ConcurrentHashMap.newKeySet` 的 NoSuchMethodError；策略集合应使用兼容的 CopyOnWriteArraySet。该检查补足 JVM 单测无法覆盖的脱糖方法链接问题，完整游戏页和手柄输入仍需安装后验收。

打包需同时核对全部 32 个 DLL 的 PE machine、builtin 标记、接收缓冲区标志检查；Hangover aarch64 保留 64 KiB 节对齐与 `.hexpthk`、`.a64xrm`。八个库分别为 dinput、dinput8、xinput1_1、xinput1_2、xinput1_3、xinput1_4、xinput9_1_0、xinputuap。保留原归档成员清单、四种架构目录以及已有运行时的 builtin/native 部署方式。

普通 DLL 放入 `wine/`，Hangover DLL 放入 `wine-hangover/`；保存旧归档作为配套回滚备份，生成确定性 tar/gzip 后原子替换 APK 内资产。运行 `test-controller-runtime.sh`、Native/PRoot 启动集成测试、Java 测试及正常 APK 构建。APK 名称保持 `termux-app_apt-android-7-debug_arm64-v8a.apk`，不得带 testOnly。

仅更改 DLL 和开关不需要重建 prefix、更新组件版本或重新发布 Wine/RootFS 包。回滚应同时恢复应用协议和 DLL 载荷，保留其他改动；不回滚 joy.cpl 的 AUTOCENTER 修复。
