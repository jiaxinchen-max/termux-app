# 优化 Vortek 呈现链路

## 背景
当前独立窗口呈现逐帧 CPU 读回、转换和重新上传，尺寸查询重复往返，呈现拒绝只记日志。用户已阅读排查结论并指示“开始优化吧”，本变更将该已确认方案转为实现任务。

## 范围
首先补齐错误反馈、单次宽高查询、低频聚合计时和详细日志开关；随后复用独立 libxserver 的 AHB/EGLImage/Glamor 能力，移除硬件路径 CPU 整帧读回。保留正确的同步、裁剪、颜色、会话隔离和资源释放。

## 边界
不处理旧数据、旧协议或旧配置迁移。不虚报 Vulkan 特性，不更改 DXVK 包。BC 资源池、线程池和异步 native-fence 协议待测量后另行评估，本次不删除现有 GPU 完成保证。不发布、不提交推送、不替换手机 APK。

## 文档与授权
不改变 HTTP API，api_docs 为 N/A。影响 Vortek 呈现能力，product_docs 为 Required，目标 docs/product/xserver-rendering.md，验收前一致性 Pending。方案授权来自用户“开始优化吧”，承接 artifacts/vortek-review-20261228.md 的优先级。

## 发布授权补充
用户本轮明确要求“发布组件,编译出apk”，授权向 jiaxinchen-max/xserver 发布新 r11 组件及在本地构建、交付 ARM64 APK。新增发布编号，不覆盖 r10。同步 App 下载地址、包版本和校验值；不提交推送应用代码、不自动安装设备。真实 GPU 画面与性能验收仍 Pending。
