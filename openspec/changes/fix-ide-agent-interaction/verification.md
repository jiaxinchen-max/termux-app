# 验证结果（2026-12-13）

- 本地 SDK：`:app:assembleDebug :app:assembleDebugAndroidTest` 构建通过；最终仅调整测试同步后再次构建测试包通过。
- `node --check bridge.mjs`、`git diff --check` 通过。APK 内 bridge.mjs 与工作区源码逐字节一致；重打包前后全部非签名载荷一致，签名与前版相同。
- emulator-5554：`IdeAgentInteractionDeviceTest` 最终 `OK (2 tests)`，62.877 秒。使用本机 loopback SSE 模型和设备已安装的 pi 0.73.1，不连接用户模型服务。
- 引擎启动前追加 EARLY、持续响应时追加 LATE，均进入实际模型请求，对话各记录一次；响应未结束前 Listener 收到增量文本。
- 实际 IDE 发送 FIRST，在持续增量期间发送 CHANGE；草稿不进入队列，发送后不停止本轮，下一模型请求收到 CHANGE。
- 输出自动跟随且保留输入焦点；触摸上滑后暂停跟随，回到底部恢复。
- 实际打开软键盘，工作区测量宽高不变、translationY 为负，整个输入区位于 IME 上方；隐藏键盘恢复零位移。保留 SOFT_INPUT_ADJUST_NOTHING。
- 用例临时模型配置按原始加密字节恢复，IDE 偏好和实体键盘模式恢复，测试工程/会话被回收。未改用户工程、会话和模型配置。

中间复测曾有两处失败：启动增量观察窗口 25 秒未满足（旧断言提前截取了输出，不能据此判断引擎停在哪个阶段）；滚动断言在边缘回弹时读取到 -13，随后正常恢复为 0。测试改用与现有模型用例一致的 45 秒观察上限、保留失败时实际状态，并在回弹结束后比较位置。最终同一宿主 APK 两项通过；此后没有修改运行时代码。

交付：`build/ide-delivery/termux-app-androidide-arm64-debug.apk`，已安装 emulator-5554。
大小：46,768,221 字节，较前版增加 4,096 字节。
SHA256：`0ccf33767e696cb8265d9c6df5c4fd119ef789db98325c078a8c8ca67ec29cdb`。

依赖引擎未更新，无新增内置组件，无需发布组件资产。未提交或推送代码。
