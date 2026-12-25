# 修复无游戏时 Native Wine 桌面的图形配置入口

## 已确认的问题
模拟器没有导入游戏，通过“启动桌面”复现失败。内部桌面配置由推荐预设创建，固定选择 Turnip v6.5、Zink 27 和 DXVK GPLAsync 2.3；设备却是 Ranchu 虚拟 GPU。前缀准备成功，启动在图形探测时报 Vulkan 设备枚举失败、zink_hardware_renderer_mismatch，外层只留下 wine_exit_nonzero。PRoot 成功配置使用 LLVMpipe，不能证明 Turnip 可用。

## 原始建议范围（由下方用户修订补充）
1. Wine Native 工具栏菜单增加“桌面运行参数”，没有导入游戏也可访问，复用现有多级参数编辑器，编辑内部桌面自己的配置并在保存时校验；保存不自动启动桌面。
2. 裸桌面启动消费已保存的配置；模拟器通过该入口选择 VirGL 与 WineD3D 后验证。保留明确错误，不为绕过硬件校验而强行放行，不承诺尚未验证的 VirGL 路径一定成功。
3. 图形准备失败时向外层任务传递固定错误码，界面直接呈现对应错误，日志继续保留完整原因。

## 边界与文档
不更改其他游戏的参数，不做旧数据兼容、迁移或目录兜底。常规编辑当前内部桌面配置不属于历史迁移。
无 HTTP 契约变化，api_docs=N/A。product_docs=Required，最终验收后更新 docs/product/wine-runtime.md，consistency=Pending。
已获用户具体默认策略指示，开始本地实现；没有 Git、组件发布或 APK 安装授权。

## 用户修订：按设备平台初始化默认值

用户明确指定高通平台默认 Turnip 6.6 + Zink + DXVK GPLAsync 2.7.1；Mali 平台默认 Vortek + Zink + DXVK Verteck 1.10.3；其他设备默认 VirGL。按其后列出的三类规则统一裸桌面与新建游戏/PRoot 配置；模拟器归其他设备。前句裸桌面 LLVMpipe 已异步提请澄清，未答复时采用后列三类规则，不额外引入 GLIBC LLVMpipe。

对应组件 ID 为 native-turnip-mesa-27.0.0-20261129-r1、mesa-zink-27.0.0-devel-20261129-r1、shared-dxvk-gplasync-2.7.1-1、shared-vortek-client-r1、shared-dxvk-verteck-1.10.3。其他设备选显式版本的 VirGL 客户端和服务端，并搭配 Wine 内置 WineD3D，PRoot 保持内置 WineD3D 的 ARM 架构支持。

新默认值只在创建配置时生效，启动不重新计算、不覆盖手动设置，不迁移已有配置。保留原有桌面运行参数入口与固定白名单图形错误传递范围。
