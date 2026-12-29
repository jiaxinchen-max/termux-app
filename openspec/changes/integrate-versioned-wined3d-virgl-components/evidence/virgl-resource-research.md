# VirGL 网络资源核验（2026-12-18）

## 结论与验证等级
本次对官方 Winlator、多个衍生项目、Mesa VirGL 专用项目及 Termux 官方包索引做定向调查。找到较新客户端源码及不匹配架构的发布包，也找到新版宿主服务端现成二进制；没有在本次核验范围内发现可直接替换现有 AArch64 GLIBC GLX/vtest 客户端的更新完整发布包。此结论是有范围的搜索结果，不是断言全网不存在。

已验证：公开下载、大小与摘要、归档成员、实际 ELF 架构/依赖及协议源代码。未验证：设备加载、GL 上下文、性能和游戏兼容性。未经设备实测的组合保持待测。

## 新发现的客户端及源码
| 项目/资源 | 核实内容 | 接入判断 |
| --- | --- | --- |
| alexvorxx/Mesa-VirGL v0.0.3，Mesa-VirGL_20.10.24.zip | 完整下载 5,527,479 字节；libGL 内版本 Mesa 24.3.0-devel；ELFCLASS32 / EM_386；需 i386 libglapi、libLLVM-10、libsensors.so.4 等 | 比已有 24.0.0-devel 新，但不能直接替换 AArch64 原生桥接客户端 |
| WesleyVanNeck/mesa24.2.6-virgl-test | VERSION 为 24.2.6；Release 空；查询时 Actions 构件列表空；工作流构建 Android libOSMesa_8.so | 源码/构建线索，缺少可直接采用的 GLIBC GLX 发布包 |
| Grima04/mesa-virgl-xlib | 公开 Release 为 2021 年 v0.0.1/v0.0.2 | 没有核实到新版发布客户端 |
| Winlator 及已查衍生树 | 当前资源线索仍指向 virgl-23.1.9.tzst 或服务端源码；部分仅为 Git LFS 指针 | 未获得更新且符合当前加载链路的客户端包 |
| Mesa 通用发行包及 Turnip 新版源码 | 包含或可构建 VirGL 驱动不等于包含 Android 无 DRM 环境所需 GLX/vtest 客户端 | 不按 Mesa 总版本号宣称可替换 |

alexvorxx 发布包 SHA256：
ef0dde6e31d2025baffceb52f95ac5cc511a727532de112321eb3e5aa44741c0。
其中 libGL.so.1 的 SHA256：
e933c552804efff2e3796db88c360e04bb6d57682edec0c8c63a202ed6090387。
文件未执行，也未上传为本项目可安装组件。

来源：
- https://github.com/alexvorxx/Mesa-VirGL/releases/tag/v0.0.3
- https://github.com/alexvorxx/Mesa-VirGL/tree/79b71f0fd905cc220e84b492694d4feaa34ecea7
- https://github.com/WesleyVanNeck/mesa24.2.6-virgl-test/tree/6ceccd9f02253f31744cea8c2f1f7b1196356e2a
- https://api.github.com/repos/WesleyVanNeck/mesa24.2.6-virgl-test/actions/artifacts?per_page=10
- https://github.com/Grima04/mesa-virgl-xlib/releases

## 已核验的新版服务端：官方 1.3.0-3
官方 APT 索引：
https://packages.termux.dev/apt/termux-main/dists/stable/main/binary-aarch64/Packages.gz

| 原始包 | 大小 | APT 索引及完整下载匹配的 SHA256 |
| --- | ---: | --- |
| virglrenderer_1.3.0-3_aarch64.deb | 872 | 8daed367c7e485d8067cffb211389983454a4441b740e58f8aa4fe7449c088de |
| virglrenderer-bin_1.3.0-3_aarch64.deb | 555136 | d181b1f318fa23fa7826b476a6a11ca7892f345643f4de1df9b66f1f55face5b |

主包只有 usr/bin/virgl_test_server 指向 ../libexec/virglrenderer/virgl_test_server 的链接，依赖 libdrm、libglvnd、mesa、virglrenderer-bin。实际程序及库在二进制包的：
- data/data/com.termux/files/usr/libexec/virglrenderer/virgl_test_server
- data/data/com.termux/files/usr/libexec/virglrenderer/virgl_render_server
- data/data/com.termux/files/usr/libexec/virglrenderer/libvirglrenderer.so

二进制为 ELFCLASS64 / EM_AARCH64，链接 Bionic libc.so，不是 GLIBC libc.so.6。libvirglrenderer 使用 libdl；实际 EGL/GLES 等动态依赖仍需启动探测，不能把较少 NEEDED 当作完全自包含。
包内另有受控的 ../libexec 相对链接。检查时仅在内存归一化链接并确认仍在归档根内，未释放到系统目录。
这是服务端升级，不是 Mesa 客户端升级，也未在手机运行。

公开二进制：
https://packages.termux.dev/apt/termux-main/pool/main/v/virglrenderer-bin/virglrenderer-bin_1.3.0-3_aarch64.deb
构建配方：
https://github.com/termux/termux-packages/blob/master/packages/virglrenderer/build.sh

## 现有资源的协议限制
本轮重新读取原始客户端实际字符串：
- 18、19、22 包含固定 /data/data/com.termux/files/usr/tmp/.virgl_test。
- 24 还包含 VTEST_SOCKET_NAME，可作为配置 socket 的线索，是否按预期工作仍需实测。
- Winlator 23.1.9 包含 /tmp/.virgl_server 与 VIRGL_SERVER_PATH，GLIBC 符号到 2.38。
- 同一 Winlator 固定提交中的 VirGLRendererComponent 使用 Java XServer / Drawable / framebuffer 回调，不能用 socket 改名代替该显示及协议适配。

对应源码：
https://github.com/brunodev85/winlator-app/blob/dce5d3f6486ad36981ec0d74e780f99e5a0a4530/app/src/main/java/com/winlator/xenvironment/components/VirGLRendererComponent.java
https://github.com/brunodev85/winlator-app/blob/dce5d3f6486ad36981ec0d74e780f99e5a0a4530/app/src/main/cpp/virglrenderer/server/virgl_server_protocol.h

此前镜像资源和摘要：
https://github.com/jiaxinchen-max/termux-app-packages/releases/tag/wine-opengl-resources-20261218-r1
组件库 repository/wine-opengl/resources.json。

## 检索边界与复查方式
本次检查了官方 Winlator、coffincolors、Pipetto-crypto、longjunyu2 相关树，alexvorxx、Grima04、WesleyVanNeck、AOF-Dev、mittorn 的相关资源入口和若干 GitHub 定向查询。仓库存在代码不代表存在发布构件，搜索空结果也不证明没有其他资源。
Ubuntu/部分 Termux 镜像索引请求失败，不纳入已核实可用资源。最终成功使用 Termux 官方 Packages.gz；APT 索引摘要与下载匹配，不宣称本轮另外验证了仓库签名。
如需更新的 AArch64 客户端，可另行从明确提交构建 GLX/vtest 版本并验证依赖、协议和设备；本轮网络资源调查不把这项源代码构建算作已完成。


## 实施阶段补充
- 官方 mesa-demos-glibc_9.0.0_aarch64.deb（SHA256 c2c5dcf8fea396b6d693bd545aac77cad91b247f4ba5458905fd4d6aa9307465）实际包含 usr/glibc/bin/glxinfo，已加入GLIBC准备依赖。
- PRoot 最小镜像没有 apt/dpkg，不能用安装 mesa-utils 的方式准备诊断。核验同一原始包中的 glxinfo（526544 字节，SHA256 72141f1fad646f15e65612ff9362ff50bab4368a6ce924d0bbd85e524b633960），随 APK 原字节携带及保留许可证，通过私有绑定运行。2026-12-18 从官方 packages-cf.termux.dev 的 termux-glibc 地址重新下载，原始包摘要一致；工具无绝对 RPATH，NEEDED 为 libGL、libX11、libc 和 AArch64 loader。
- GLIBC APT当前无libsensors包。采用Debian原始libsensors5_3.6.0-7_arm64.deb，仅从固定路径提取一个库；51228字节，SHA256 fd5533c6293d881d67e488ad0549c0b0351e1b770037a08018e5e88996cb95dc。readelf确认AArch64、SONAME libsensors.so.5、GLIBC最高2.29，NEEDED仅libc/loader/libm。未运行Debian脚本。
- 模拟器120.24.191.156:8055验证三个Bionic服务端可加载并打印含--no-fork、--use-egl-surfaceless、--socket-path的usage；--help未受支持而退出1是参数检查结果，不能视为GL或游戏成功。
- 原始包生产提取器验证、42项Java和8项shell检查、APK构建结果见运行台账verification-evidence.json。
