# 设计

## 窗口状态
将原生 provider 到 JNI 的呈现回调改为返回明确状态。独立 RPC 保留服务端 errno，并区分连接丢失、窗口丢失、尺寸变化和暂不可呈现。交换链对不可恢复错误停止后续无效工作；暂不可呈现允许下一帧重试。客户端异步 Present 的错误通过后续 acquire 反馈，避免改变既有 ICD 传输帧。内置路径保留已有异步合成，不额外逐帧阻塞 Xorg 主线程。

## 尺寸查询
用一个 JNI long 承载宽高各 32 位，一次 broker 查询获得一致尺寸；失败返回 0，不缓存旧尺寸。不增加 resize 通知协议。

## 测量
通过明确环境开关启用线程或会话内聚合计数，定期输出次数、总时长和最大时长，分别覆盖尺寸、Vulkan 等待、RPC 及独立 CPU/GPU 呈现。关闭时不逐帧取时钟、不输出逐帧日志。

## 独立 GPU 路径
沿用已选择的 renderer。Glamor 激活时复用 AHB 导入为 texture/pixmap，以 GPU 处理 X 像素颜色约定，再经正常 Xorg GC 将 pixmap 复制到窗口，保留 clip/Composite/Damage。EGLImage、texture、pixmap 按 buffer 缓存并在销毁时释放。软件模式复用每个 buffer 的 staging；硬件路径导入失败明确报错，不静默切换 CPU。使用现有完成同步后再 ACK，不提前复用仍被 GPU 读取的 buffer。

## 风险与回退
颜色交换、alpha、原点与 clip 必须由非对称像素探针及真实编译验证；真机尚未安装时明确标为待验收。回退仅撤销本变更补丁，不覆盖已有 libxserver 工作区修改；保留任务开始时涉及文件的基线副本。原生/JNI/组件源补丁影响与回退记录在 run manifest。

## 发布与构建
新发行 libxserver-21.1.16-r11，xorg-server 21.1.16-11、termux-render 0.2.1。所有安装分组统一使用新 bridge pin，更新 Xlorie/bridge 载荷哈希。编译机打包已验证的 ARM64 组件；完整公开下载逐一核验后在本地编译 APK，验证签名、ABI、testOnly、脚本和 native 载荷，交付至 artifacts/apk-download。发行附源码、构建输入、限制和 SHA256；不宣称已完成真机性能验收。
