# Vortek差异移植运行摘要

## 当前：DXVK 1.10.3-async 补丁组件已发布，APK 本地构建完成

用户已授权组件原地发布、本地 APK 和相关代码推送。既有资产文件名和组件 ID 不变，组件修订提升至 2。最终外层 tar.xz 保留 glibc/opt/libs/d3d/dxvk-async-1.10.3.7z，内层为 system32/syswow64；最终 2936128 字节、SHA256 c9cd5f69e6f074dce3f1897b1ad2bdcbe8266b3f62d22050f993273478213b4b。原先直接将 DLL 放在 tar 根目录的候选未符合完整安装契约，本轮通过生产启动脚本红绿检查发现并修正；最终两次启用均核对 12 个 DLL、PE 架构与 15 个内层散列，修正包已重新发布并匿名完整下载核验。

组件库 main 已推送，App 索引同步；原名/原签名/无 testOnly APK 在本地构建并核验，未自动安装。补齐过时测试夹具的组件数量、显示名适用范围及真实 Zink helper/payload 后，37 项 Java 回归全部通过。Native 生产对象仍与前轮真机测试散列相符，当前 CMake 无待编译变动。小米11 glibc Wine10 + Vortek 同存档两次真实游戏验收已通过；PRoot/Hangover/Mali 不作通过声明。APK 匿名完整回下载已通过 MIME、ZIP、内置索引、全部字节与 SHA256 核验；App 相关实现已推送并核对远端提交。严格门禁 Unavailable，产品一致性 Pending。


## 历史：修订八新版 DXVK 专项已编译，小米11 Vortek 缺少两项核心能力

用户“那就假设支持吧,开始实施”已授权修订八。新增 tools/wine/dxvk-vortek 固定官方 DXVK 2.3.1 来源与散列、默认关闭的 D3D9 专项补丁、远端 PE32/PE64 构建及 ARM64 glibc 能力探针。按实际 robustness2 位启用特性，缺少空描述符时绑定真实零资源；设备先由 Rc 持有再初始化，未实现的空 storage/texel 描述符明确失败。保留原版常量边界与古剑二指数运算修正，不虚构硬件能力。

专项32/64位、普通64位和非法构建组合拒绝均完成；7项准备测试、bash语法、diff检查、固定归档和精确补丁应用通过。候选只含D3D9 DLL及来源/散列/许可，无正式索引修改，无新APK，无发布或推送。小米11实际App上下文的汇总和独立查询一致：Vortek缺少dynamicRendering和synchronization2，尽管vkCreateDevice仍返回成功；Turnip v6.6对照全部核心要求为1并通过设备创建。不能把成功创建当作缺失命令已实现。隔离DLL检查已完成：32/64位均加载v2.3.1-vortek-r1，Vortek明确在synchronization2检查处失败；Turnip离屏清屏读回各1024像素差异0，但可见窗口Present均超时124，不能当作通过。零资源采样、同存档游戏场景、退出/再次启动与Mali均未通过。PRoot/Hangover不推进。

修订八证据：evidence/dxvk231-verification.json、dxvk231-build.log、dxvk231-local-checks.json、dxvk231-vortek-features.log、dxvk231-turnip-features.log、dxvk231-review-findings.yaml。严格门禁Unavailable，产品一致性Pending。

## 前轮记录

### 修订六及被修订八替代的修订七路线

用户已手动安装修订六APK，设备散列5400c75540bf4368c8ba101de6007966ed9635f65ddb7f2893cd76aec5addea7与交付一致。实际App进入glibc Wine10 + Vortek r1 + DXVK1.10.3-async的“乐宅·偃甲房”，主菜单红蓝反转未再观察到，但地面、人物和近景大面积发黑，9.7及完整glibc验收仍失败。本轮只启动一次Vortek并从App正常结束为CANCELLED/COMPLETE；未将旧版两次重启记录冒充新APK重启验收。

同一Wine/DXVK/1366x768/存档，经App切换Turnip v6.6仍复现黑地面。保留Turnip6.6，换回GPLAsync2.7.1-1后地板、人物和室内物件正常；实际DXVK版本来自新鲜任务stdout与prefix/组件DLL散列一致证明，游戏目录旧d3d9日志未更新，不能误用。切换Turnip时自动派生GAMES_ZINK_COMPONENT_ID，完整启动差异有记录；不是逐环境变量完全一致或仅一个补丁的实验。三条任务均从App结束为CANCELLED/COMPLETE。

上游DXVK问题3838的同场景截图高度吻合，修复PR3839/提交e9a0fec5b3f03c460a8945a6599c99374d6ea614为快速D3D9浮点仿真的Exp/ExpP增加NMin(FLT_MAX)，固定1.10.3源码缺少此处理。它是优先回移候选，尚未在当前DLL上通过单补丁红绿对照证明。修订七中文四件套已更新，新增可追溯DXVK/匹配Async构建、直接浮点测试和既有组件索引范围，等待用户确认后才实施。没有改业务源码、组件或重新构建/安装APK，没有暂存/提交/推送/公开发布。

本轮新鲜备份的11份profile/library文件已逐字节恢复；仅Native两份文件有注释/顺序差异而无语义差异，恢复前校验未被并发修改。控制器/触控偏好未被本轮成功修改；已停止本轮自有logcat采集。未推进PRoot/Hangover，未验证Mali/PE64。严格门禁Unavailable，产品一致性Pending。

实测证据：evidence/renderer-color-app-validation.json；源截图/日志/新鲜备份在task-state/vortek-color-boundary-fix/app-ui-verification；对比图在artifacts/vortek-black-floor/comparison.png。规划审查：evidence/dxvk-float-plan-review.md与dxvk-float-plan-findings.yaml。

修订六实现及既有验证保持：两生产入口每次写来源像素标记，队列消费者区分Vulkan规范颜色与普通Xorg像素，固定外部协议/能力检测/最终root/cursor/同步及引用流程不变。194项实际队列测试旧对象66项失败、新对象全部通过，32项能力测试通过，均不是完整游戏验收。既有22项Python、147项Java、主机/小米11各151项Vulkan结果属于前轮，本轮未重跑且未伪报为新结果。此前所有源码与脏子模块保持。

## 修订九：DXVK 1.10.3-async 最小浮点回移

用户要求给旧版打补丁，恢复修订七最小方案。已回移固定上游 Exp/ExpP 修复，远端完成旧/新 PE32/PE64 DLL。实际 Vortek GPU 对照证明 Enabled 溢出用例由错误改为正确，Strict 和 Disabled 保持原结果。

小米11 App 的 glibc Wine10 + Vortek +1366x768 同一存档两次真实3D场景均正常，黑地面、人物及近景发黑本次不再复现，完成退出和再次启动/加载。版本日志明确 v1.10.3-async-float-r1。临时相邻DLL和本轮游戏配置恢复，正式安装归档/索引与APK不变。

候选组件原名 native-dxvk-async-1.10.3.tar.xz，3312660字节，SHA256 27f4546643fbbec934d8f5db48a509f1761ae103aa200c664a04a8c23a287a15。证据见 evidence/dxvk1103-verification.json 与直接自查记录。组件发布、索引更新及Git操作未执行；其他Wine/Mali仍待对应验证，用户最终验收与产品一致性Pending，严格门禁Unavailable。

本轮 APK：https://de.shopee.io/api/platform/file/v1/objects/de-agent-task/44d8887c54414a87bca26fc6522242f6.apk ，55431331 字节，SHA256 0388a674da80efbed78499c57edee8c288382e786f2d6b68a3363909d937bbc0，原文件名和签名保持，未自动安装。

发布交付完成：App 实现提交 06b8aadadada875b833a98b7174a9c2ad16f293e；组件库提交 f9d4fa06d8c0fac493391eaf031fe814a3be6976。两者均经 ls-remote 核对。当前交付 APK 中资产/索引与源码一致，native 与已验证生产对象分配节一致；新 APK 未自动安装，其他环境和最终产品验收保持待完成。
