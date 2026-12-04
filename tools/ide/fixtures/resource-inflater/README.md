# 未安装资源 APK 的 SDK 可行性验证

本夹具仅供测试：本地 SDK34 的 AAPT2 生成无 DEX、`hasCode=false` 的未签名资源 APK，作为显式测试资产；不安装它、不进入主 APK。

```sh
python3 tools/ide/build-resource-apk-fixture.py --sdk "$ANDROID_HOME" --output build/ide-components/resource-apk-test-assets
# SDK宿主测试包构建时增加绝对路径：
# -PideResourceApkTestAssets=/absolute/workspace/build/ide-components/resource-apk-test-assets
adb -s emulator-5556 shell am instrument -w -r -e class com.termux.app.IdeResourceArchiveTest com.termux.test/androidx.test.runner.AndroidJUnitRunner
```

`IdeResourceArchiveTest` 用公开 PackageManager API 加载资源，独立 Resources/Theme/BootClassLoader Context 交给系统 LayoutInflater；与测试包独立编译的同源资源比较六组整图像素。覆盖 portrait/landscape/portrait、include、style、项目主题、状态色和环形/径向/扫描渐变，验证宿主 Resources 配置与资源值保持。

目前只在既有 API35 模拟器验证，可信夹具不代表任意项目输入已经安全；项目 XML/反射准入、完整资源收集、设备 AAPT2 编译、生命周期与设计器编辑映射仍需接入验证。原设计器生产渲染未替换。
