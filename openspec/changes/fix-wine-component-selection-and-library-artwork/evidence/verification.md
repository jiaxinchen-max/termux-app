# 实施与验证证据

- 用户已批准四项规划及实施。新版Turnip只统一格式为 `turnip-v6.6`，保持原有版本号和组件身份。
- VKD3D页面对当前DXVK选择不再误报缺失；同家族真缺失继续显示。Host/自定义元数据和现有后端限制保留。
- `PeIconReader` 只读有界PE32/PE32+资源，支持数字/命名图标组；`PeIconDecoder` 支持PNG与常见DIB、掩码和透明度；`ExeIconCache` 检查canonical边界和SAF读授权，优先seek，非seek副本上限64MiB，串行后台提取，缓存128项/64MiB。
- 手动封面优先；移除后回到EXE图标；不改写手动封面引用或外部EXE。库网格/列表、启动面板、编辑页统一接入并保留generation/生命周期判断。
- 卡片读取保存profile的D3D名称；网格/列表一致。权限问题仍在启动面板、编辑与预检反馈并阻断。

## 自动验证

- 47项Java/Robolectric聚焦回归通过，0失败、0错误、0跳过。覆盖组件作用域/真缺失、真实VKD3D页面、后端限制、显示名称、PE32/64与损坏/越界输入、PNG/DIB、命名图标组、封面优先级、缓存/失效、SAF授权与撤销、暂时读取失败恢复、卡片绑定及启动权限阻断。
- `:app:assembleDebug` 通过。使用已有arm64 X11 native产物；没有修改或重新编译native源码。新旧APK内libXlorie.so逐字节相同。
- `git diff --check` 通过。
- APK签名校验通过，签名与前版一致；只有arm64-v8a，无testOnly，文件名保持原样。打包索引逐字节等于当前源码索引。
- 索引相对基线仅Mesa27项displayName/versionName改为turnip-v6.6；旧名称及所有交付身份字段不变。
- 精确测试分类、APK字节数、SHA-256、签名和索引字段差异见 verification.json。原始Gradle/签名/manifest记录位于 `build/agent-tmp/game-library-component-polish/`。

## 设备证据与限制

小米11仅做只读库存/profile/EXE检查。现有vkd3d.7z非空，当前游戏实际保存的是DXVK GPL Async。使用复制到本机的真实232448字节EXE，通过生产PE读取器提取16个候选，并用生产DIB转换器解码256×256图标。该EXE内嵌的是Steam启动器图标；不能据此声称能自动获得游戏海报。

新APK未安装到小米11或模拟器，新界面实测和真实非seek Provider验证仍待完成；Robolectric和离线实际EXE解析不代替真机验收。Harness引导/verify.sh、OpenSpec CLI、基线specs缺失，strict-run为Unavailable。产品文档一致性保留Pending，等待用户最终验收。本轮自动验证未包含归档、远端组件发布或设备安装；Git提交与推送按后续单独授权执行。
