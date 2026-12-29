# Agent X11根画面工具配套候选发布

## 当前状态

2026-12-29：组件在`120.24.191.156:7013`完整编译、链接和打包成功，本地仅构建配套APK。组件与APK已按用户授权发布为GitHub prerelease，14个公开资产均匿名完整下载并核对SHA256通过。未安装或推送Git代码；完整App验收仍待完成。

## 发布目标

- 仓库：`jiaxinchen-max/xserver`。
- 新发布标识：`libxserver-21.1.16-r13`，共享协议v3。
- 产物目录：编译机`/workspace/stabilize-agent-x11-root-coordinates-20261229/output/`。
- 上传下列6个deb及对应SHA256清单；不覆盖其他发布，不修改组件库历史发布。

| 文件 | 字节数 | SHA256 |
| --- | ---: | --- |
| xorg-server_21.1.16-13_aarch64.deb | 1464700 | 8734c4f1747d337dba6c7450bd104f4ab59494848639b9b2821ba56c158671d0 |
| termux-render_0.3.0_aarch64.deb | 3584616 | 38d12a1e2e53a4c4cae6c83e402d9052dbe93cba6141cbfd3c19899e98b722d6 |
| gl4es_1.1.7.20260927_aarch64.deb | 389112 | eb0ba70d084c87b84b144ef2ce6ad415ca3810dcb356d77e4e8cefe962157913 |
| libandroid-stub_30-3_aarch64.deb | 27348 | 88c7f4ba78a5eb57eafc2f1102ceea562a156fe7346528ca35c771eb0927fefc |
| libepoxy_1.5.10-6_aarch64.deb | 299448 | c78f1674337e4a90a9c933d6301d058bf2be85bc926baae6202320e803582d83 |
| libxshmfence_1.3.3-2_aarch64.deb | 5396 | be95caf500b002fed8b5c0142ad360efbdec4ff1334be5565e9b9628f8663dc2 |

APK的`x-server-packages.txt`、`XServerTasks`和desktop安装组/路由/负载哈希已同步这些真实候选产物；实际公开URL及下载内容均已核对通过，无需重新编译组件。变动源码或索引时才重新构建APK。

## 配套APK

- 路径：`/home/user/workspace/artifacts/apk-download/termux-app-agent-x11-root-r13-candidate-arm64.apk`。
- 大小：63,419,279字节，SHA256 `3105811118b542485bff3cb36bf81994ef3be188ad734e9bf686bde90a2e6e02`。
- ARM64 debug签名验证通过、无testOnly；包内资产与源码一致，下载基址为r13。
- r13已发布，网络安装依赖与此APK匹配；完整App设备验证未完成。
- 公开APK：https://github.com/jiaxinchen-max/xserver/releases/download/libxserver-21.1.16-r13/termux-app-agent-x11-root-r13-arm64.apk
- 组件发布：https://github.com/jiaxinchen-max/xserver/releases/tag/libxserver-21.1.16-r13

## 验证与边界

真实deb/负载哈希、v3 marker、协议头、ARM64 ELF、运行库路径、已有组件未变、索引路由及包内资产核对通过。构建证据和既有Java/Node/原生验证见`verification.md`。

完整App隐藏后的CPU/GPU画面更新、目标程序接收坐标/时序、两后端与人工Wine/桌面回归待设备验证；缺失Harness严格门禁仍未执行。发布授权不包含Git提交/推送、设备安装或产品文档验收归档。需要回退时成套撤回匹配的APK与原生组件，不添加旧数据或旧协议兼容分支。
