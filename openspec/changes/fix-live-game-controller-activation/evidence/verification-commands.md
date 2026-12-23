# 本地验证命令与结果

- `build/agent-tmp/controller-live-enable/java-tests.log`：7个测试类共39项，0失败、0跳过。
- `build/agent-tmp/controller-live-enable/final-build.log`：最终审查后重跑实际布局到报文集成8项并编译APK，通过。
- `python3 -m unittest -v test_controller_readiness test_proot_dxvk_runtime test_proot_turnip_runtime test_opengl_runtime`：38项，通过。
- `sh termux-ui/scripts/test-start-local-game.sh`：GLIBC完整启动集成，通过。
- `TEST_WINE_VIRTUAL_DESKTOP=0 TEST_DISPLAY_ONLY=1 sh termux-ui/scripts/test-start-local-game.sh`：GLIBC无桌面模式，通过。
- PRoot完整启动脚本回归：跟踪重跑全程通过，包含Hangover/Box64/FEX、桌面/无桌面、冻结绑定、取消、孤儿进程、超时与隔离检查；首次取消后失败未确诊，保留不稳定性记录。
- 小米11独立ART探针：首轮打包DEX通过（对应a5cbe117包）；最终包a2794d30复测因ADB传输120秒超时未执行。最终改动仅补足WinHandler进程信息回调的并发读取，控制器状态源码未改；仍不宣称最终包已在游戏中通过。没有安装APK、启动应用或修改应用数据。
- Gradle构建启用`-Pandroid.injected.testOnly=false`，复用已有X11原生输出；签名、16KiB对齐、testOnly和资产字节一致性检查通过。

严格Harness门禁脚本/引导、OpenSpec CLI及基线产品规格缺失，未运行严格门禁。游戏运行中切换的实际按键响应尚待用户安装后验收，不能用宿主测试或独立ART代替。
