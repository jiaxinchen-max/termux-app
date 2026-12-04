# Vulkan 彩虹贪吃蛇验收工程

- Java：Activity、设置、滑动/方向键、暂停/重开、分数、SharedPreferences 存读档与生命周期。
- C：24×24 游戏规则、吃食物/增长、碰撞/穿边界、每节身体颜色及存档校验。
- C++：JNI、Vulkan Android Surface、交换链、render pass、命令缓冲与同步；棋盘、蛇、食物均通过 Vulkan 绘制。

## 设备 IDE 构建

将本目录放入 Termux 的项目目录，在 IDE 中同步，选择 `:app · debug` 构建。当前设备路径为 `~/projects/RainbowVulkanSnake`。

需要已有 Java 17、Gradle 8.7、AGP 8.5.2、Android SDK 34、Android 版 aapt2 与 clang/clang++，仅支持 arm64-v8a。设备由 Gradle `compileTermuxNative` 任务执行 `tools/termux-native.sh`，分别编译 C、C++ 并生成 JNI 库；Vulkan 头文件按固定摘要随源码提供。链接 Android 公共 `libvulkan.so`，不打包 Termux 私有 loader 或 C++ runtime。

此 recipe 针对本项目，不代表通用 externalNativeBuild/NDK/CMake 已移植完成。桌面构建使用 NDK 25.1.8937393 与 CMake 3.22.1，仅供参考，不能替代设备 IDE 构建验收。

调试签名可通过 `-Psnake.signingStore=/私有路径/debug.keystore` 指定，密钥不随源码发布。

## 运行验收

安装本轮设备 IDE 生成的主 APK 及测试 APK 后：

```sh
adb -s emulator-5556 shell am instrument -w -r \
  -e expectedHost Termux -e phase exercise \
  com.termux.examples.vulkansnake.test/com.termux.examples.vulkansnake.SnakeAcceptance
adb -s emulator-5556 shell am force-stop com.termux.examples.vulkansnake
adb -s emulator-5556 shell am instrument -w -r \
  -e expectedHost Termux -e phase resume \
  com.termux.examples.vulkansnake.test/com.termux.examples.vulkansnake.SnakeAcceptance
```

测试核对本机编译标识、真实 Vulkan 帧、截图中每节身体颜色、C 游戏规则、Java 操作和进程重启后的存档/设置；JSON 与截图写入游戏私有 cache。最终是否通过以移植进度中的实测记录为准。
