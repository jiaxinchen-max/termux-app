# Vortek 呈现优化需求

## ADDED Requirements

### Requirement: 单次尺寸快照
系统 SHALL 使用一次原生查询返回同一个窗口的完整宽高，查询失败 SHALL 返回可识别失败，禁止沿用旧尺寸。

#### Scenario: 正常获取交换链图像
- **WHEN** 请求下一张图像且窗口有效
- **THEN** 宽高仅进行一次窗口查询，图像尺寸变化得到错误反馈

### Requirement: 呈现错误反馈
系统 SHALL 将窗口丢失、尺寸变化、传输失败与暂不可呈现分类，并让交换链后续操作观察到不可恢复错误。

#### Scenario: 服务端拒绝呈现
- **WHEN** RPC 返回上传失败或窗口失效
- **THEN** 不得仅记录日志后继续将交换链当作正常可用

#### Scenario: 窗口暂不可呈现
- **WHEN** 服务端返回暂时不可用
- **THEN** 保持会话与资源有效，允许后续帧重试

### Requirement: 避免硬件路径 CPU 整帧读回
启用 Glamor 的独立窗口呈现 SHALL 在 GPU 完成图像导入、颜色处理和窗口复制，并遵守 clip、Composite、Damage 和 buffer 完成顺序；失败 SHALL 明确返回错误。软件模式 SHALL 复用 staging 内存。

#### Scenario: 重复呈现同一 buffer
- **WHEN** 同一 AHB 连续提交画面
- **THEN** 复用导入资源，硬件路径不调用 AHB CPU lock 读回画面，ACK 前完成必要 GPU 读取

### Requirement: 可关闭的聚合诊断
系统 SHALL 默认关闭详细逐帧日志；诊断开启时输出分段聚合计时，诊断关闭时不逐帧读取计时时钟。

#### Scenario: 常规游戏运行
- **WHEN** 未启用性能诊断
- **THEN** 不输出每个 GPU copy 矩形的详细日志

### Requirement: 发布索引与产物一致
组件发行 SHALL 使用新的版本号；APK 内所有独立 XServer 及共享 bridge 安装入口 SHALL 与公开组件文件的版本、大小和 SHA256 一致。

#### Scenario: 下载本轮候选
- **WHEN** 安装本轮 APK 并选择独立 libxserver
- **THEN** 使用 r11 的已校验组件，APK 无 testOnly 且可手动安装。
