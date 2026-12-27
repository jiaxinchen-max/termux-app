# 验证与交付

| 验证 | 最终结果 |
| --- | --- |
| 全部Agent Node回归 | 148通过，0失败/跳过 |
| Java相关7套件 | 47通过，0失败/跳过 |
| 固定SDK实际HTTP请求 | 一次摘要、两次主请求；规则只出现一次；工具完整配对且未重放；后续前缀追加稳定 |
| 模拟器ARM64/Bionic独立夹具 | 83通过，0失败/跳过；包含设备固定SDK的HTTP回放 |
| tooltip布局与无障碍 | Robolectric检查文字、无常驻新增高度、重建后保持 |
| 原始未提交修改 | 未交叉10文件哈希保持；交叉Client/Runtime保留会话分支代码；未改子模块 |
| 本地APK构建 | 成功，ARM64，未修改签名配置 |
| APK内容、签名与标志 | 所有未压缩内容与构建输出逐项一致，原证书，对齐有效，无testOnly |
| 匿名完整下载 | HTTP200，APK MIME，55595737字节，SHA256匹配，ZIP完整 |

只读真实规则样本移除7个完整重复章节，规则本地预估14168→8888、字节24490→15214。合成普通文本原文保留7299，本次截图路径仍可超过8192。原始会话未修改，当前约束与独有规则原文保留；没有将本地估算当作供应商用量或速度测量。

APK位于`/home/user/workspace/artifacts/apk-download/termux-app_apt-android-7-debug_arm64-v8a.apk`，完整交付信息见`apk-delivery.json`。SHA256为`aa00e71a383c45670adf52761c05c927ac3b0057ed07e98a9b9762e67363134f`。

原始命令日志、脱敏统计及设备清理记录保存在工作区`task-state/optimize-agent-compacted-context-size/`；运行目录只收录数字证据，不收录用户原始规则、消息或图片。

新主APK未安装到用户设备。真实主界面、真实供应商token与时延收益待用户安装后验收，不能以隔离Node或Robolectric结果替代。更新后重新启动Agent会构造新快照，普通原文预算在下次整理时应用；可在空闲时手动整理现有会话，不重写历史记录。

仓库缺少Harness严格工具，未执行strict gate；审查为直接自审。产品文档一致性Pending，未归档。未stage、commit、push、安装主APK或部署。
