# Wine 启动恢复

8055 的旧任务 `desktop-e759` 在安装覆盖后首次尝试以 `host_process_lost` 结束。新任务 `desktop-b757` 因 `virgl_socket_busy` 失败，`desktop-5bed` 随后成功。证据在 `build/agent-tmp/common-menu-help-tooltip/launch-diagnostics/`。本地临时目录中的真实 UNIX socket 在监听器退出后仍被当前脚本判定为 `virgl_socket_busy`。

用户确认后，把进程身份核验与日志回放接入启动入口，并与后台恢复共享同一锁。宿主失效时先完成针对原 LaunchSpec 的清理，再为同一次请求创建新任务。Native 和 PRoot 共享 VirGL 属主管理，以私有锁、无监听探测及文件身份复查作为回收条件。

28 项 Android 测试和 19 项 Python 测试通过，另有 1 项既有 VirGL 来源校验因原始上游样本缺失而跳过。Native 和 PRoot 启动脚本均通过语法检查，PRoot Wine 与 Hangover 仅完成脚本与启动参数回归。Harness 严格脚本在当前检出缺失。

8055 覆盖安装中断旧版 Native Wine 测试会话后，已确认旧 VirGL socket 和锁保持同一 inode。新版只点一次，旧任务以 `host_process_lost` 收尾，只增加一个新任务，同时回收旧锁及 socket。X11 首帧耗时 4.746 秒，VirGL 实际探测通过，Wine 桌面出画面。退出测试会话后返回游戏库，VirGL 进程和资源均已清理。设备证据位于 `build/agent-tmp/recover-stale-wine-launch-resources/`。

初次打包生成的 65,599,037 字节 APK 两次上传均返回 HTTP 500。重新运行 Gradle 打包后，57,234,830 字节的 APK 上传成功。已逐项核对 2,764 个应用载荷文件与覆盖安装测试包字节一致，签名证书、ARM64 ABI、对齐、无 `testOnly` 和 6 个复用原生库均通过检查。从下载链接回读的 SHA-256 为 `c085939b9a9c6b28b390199a9ea2a9fc1252fb20157f765083f14dd0f50c1d7e`。

最终交付 APK 已另行覆盖安装到 8055，安装文件哈希与下载包一致。普通启动一次点击进入 Wine 桌面，通过实际 VirGL 探测。退出后再次确认 `.virgl_test` 和 `.games-vtest.lock` 均不存在，模拟器已回到游戏库。
