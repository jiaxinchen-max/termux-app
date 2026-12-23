# 实施验证

基线：`ff6785e8be286cefb852b34a2beb8c489d290996`。用户明确批准移除“仅 Vulkan”，无组件发布或本变更推送授权。按既有修复提交授权提交本变更，工作区其他修改保持不变。

## 已完成

- 删除 Zink 候选中的 disabled 行、配置摘要分支、中英文专属资源及 tooltip 的关闭说明。
- Turnip 只接受具体 Zink 版本；保存／准备拒绝缺失值，构造及读取拒绝关闭值和未知身份，不迁移、不自动补值。
- native／PRoot 在解包、ICD 写入之前拒绝非法选择。依赖、冻结绑定、载荷校验和真实硬件探测继续保留。
- VirGL 不引入 Zink；Hangover 保持 ARM64 原生调用，无额外 Box64。DXVK／VKD3D 继续直接使用 Vulkan。

## 本地验证结果

| 验证 | 结果 |
|---|---|
| ZinkComponentsTest / GlibcTermuxBoxBackendTest / ProotDependencyResolverTest / ProotPreparedRuntimeTest / ProotTurnipTest | 29 项通过，0 跳过 |
| test_zink_runtime.py | 8 项通过 |
| test_proot_turnip_runtime.py | 11 项通过 |
| test-native-turnip.py | 12 项通过 |
| test-native-prebuilt-prefix.py | 34 项通过 |
| test_opengl_runtime.py | 10 项通过 |
| 本地 assembleDebug | 通过 |
| APK 签名、无 testOnly、资源、脚本与索引一致性 | 通过 |
| 已有 15 个修改文件 SHA256 | 全部保持不变 |

首次 Java 执行有一条测试错误地要求空字符串必须产生特定 Zink 错误；现有通用参数校验更早拒绝空字符串。修正测试断言后上述 29 项全部通过。旧 Turnip 测试夹具补齐合法 Zink 选择和冻结绑定，没有放松生产校验。

测试使用隔离的 Java／assets 输入排除已有未完成修改；复用已验证的基线 libXlorie.so，SHA256 `99951e096974d753be4a34a5cbbe995436b61a0d28f8fe074be509b445a753ae`。没有重编或混入已修改的 X11 原生库。shell 测试只模拟 ARM64 loader 的依赖列表调用，不声称在主机执行了 ARM64 图形代码。

## APK

- 文件名：`termux-app_apt-android-7-debug_arm64-v8a.apk`
- 大小：54476481 字节
- SHA256：`5698c6f597642cb8b671822365695ba435a95a1d3c4f999bf16a972f48e18d02`
- 签名证书 SHA256：`b6da01480eefd5fbf2cd3771b8d1021ec791304bdd6c4bf41d3faabad48ee5e1`
- `testOnly`：不存在。
- 83 项组件索引与基线逐字节一致，Zink 组件包未更新。
- 移除增量 ZIP 空洞后重新打包，比上一交付 APK 减少 596 字节；没有新增静态资产。
- 本地完整 HTTP GET 验证二进制、长度、SHA256 和 APK MIME。外部代理需用户登录，未伪称匿名代理验证成功。

## 未执行和待验收

未唤醒小米11、未自动安装、新 APK 未做真机 UI／游戏验证。安装后在游戏配置的 Turnip / Zink 中选择具体 Zink 版本，保存并准备后启动。关闭值已不属于当前配置契约，不做旧数据修复或迁移。

Harness 引导文件、严格 verify 脚本和 OpenSpec CLI 缺失，严格门禁为 Unavailable。能力文档 Required，产品一致性及最终验收 Pending，未归档。原始日志与工作快照在工作区 task-state/simplify-turnip-zink-selection，运行台账在 .harness/runs/simplify-turnip-zink-selection。
