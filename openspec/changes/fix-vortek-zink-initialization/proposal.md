# 修复共用 Vortek/Zink 初始化链路

## 问题
小米 11 上，glibc Wine 10、Vortek r1、DXVK verteck 1.10.3、Zink 27 在内置和外部 libxserver r11 均于 GLX 初始化阶段失败，游戏未执行。普通 Vortek 设备、内存、提交探测成功不代表 Zink 的需求已满足。

精确发布源码表明：当前 Zink 27 强制要求 maintenance5、dynamic_rendering 等扩展及 robustness2.nullDescriptor；真机普通 Vortek 探测未枚举 maintenance5、dynamic_rendering、robustness2。Zink 实例还会触发服务端专属扩展过滤。客户端仅声明 ICD interface 3，却对外报告 Vulkan 1.3；服务端将物理设备版本直接覆盖成固定值。GLX 失败且 glxinfo 返回零时，脚本又误报硬件渲染器不匹配。证据和因果边界见运行目录 diagnosis.json。

## 计划变更
1. 为 Vortek 配套固定源码的 Zink 24.1.7 候选组件，使用上游已实现的传统 descriptor 路径；Turnip 保持 Zink 27。按图形后端统一默认值、候选菜单、保存校验、安装依赖和启动绑定。
2. 补齐 Vortek ICD interface 5 的真实接口契约，修正实例与物理设备版本上报，能力以设备原生支持和已有完整实现的交集为准。
3. 修复共用探测：区分上下文创建失败、渲染器不符、组件版本不符，日志列明所选组件和缺失需求。
4. 先在 glibc Wine 10 验证两个 XServer 的 GLX 和游戏画面，再验证普通 PRoot Wine、ARM64 Hangover；同时回归 Turnip。

## 范围与交付
本次涉及原生 Vortek、客户端构建配方、Zink 组件契约、配置菜单及三种 Wine 共用脚本。当前只完成规划，候选尚未构建或真机验证。修复授权已明确；上述新增组件及原生实现方案待确认。组件在编译机构建，APK 本地构建。发布、提交和推送不纳入本次授权。

无 HTTP 接口变更，api_docs 为 N/A。影响运行能力和用户配置流程，product_docs 为 Required；验收后更新规划目标 docs/product/xserver-rendering.md，当前一致性 Pending。不添加旧数据迁移、旧组件别名、历史目录兼容或静默更换用户组件。

## 已批准的 XCB 崩溃修复补充（2026-12-29）
用户“批准修复方案”确认：补齐客户端 XCB surface 创建、真实队列与 visual 呈现查询及 ICD 派发；broker 枚举并消费已实现的 XCB 扩展，同时修复相邻扩展枚举的容量处理；探针必须实际执行 XCB 交换链 acquire/submit/present，并保留 GLX 验收。以新候选 r3 构建，不覆盖已发布 r2，不虚报特性、不改变 wire、不添加历史兼容。先 glibc 验证后再推广其他环境。本轮未授权新发布及 Git 操作。

## 已授权的呈现与连接继续修复（2026-12-29）
用户“继续排查修复问题”承接r3真机失败结果，授权修复已报告的四项：glibc探针漏传DISPLAY、libxserver误拒绝GPU目标、内置共享内存校验导致断连、单帧呈现误报。限定现有初始化与呈现契约，不新增Vulkan能力、不改wire、不软件回退、不兼容旧数据。新发布、安装APK、Git操作与归档未授权。

## 本轮发布授权（2026-12-29）
用户明确要求“发布组件，构建新 APK”。允许发布上述修复的新修订组件、同步正式索引并本地构建交付APK；不覆盖既有归档，不迁移旧配置，不包含App Git提交推送、设备自动安装或归档。
