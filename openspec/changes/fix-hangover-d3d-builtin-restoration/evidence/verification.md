# 验证记录

本地 35 项 Python/shell 聚焦回归全部通过，无跳过；其中7项新增回归执行实际启动脚本的D3D激活分支，覆盖内置恢复、DXVK覆盖、重复切换、错误源保留目标、自定义Wine及符号链接。sh -n 与 git diff --check 通过。

小米11在本轮自建隔离prefix中运行生产恢复函数，对实际Hangover ARM64/x86源文件逐一校验并确认复制后字节一致。未改用户真实游戏prefix、选择或组件。加载探针在ADB run-as环境中遇到ntdll页面保护错误，前后都未到达DLL加载检查，故不计为加载成功或A/B恢复成功；应用执行入口尝试未启动该探针。完整游戏等待候选APK手动安装验收。已清理本轮复制的844MB临时prefix，保留小型日志。

APK由Gradle assembleDebug构建成功，复用既有X11原生输出（无native源码修改），原始文件名、签名及16KiB对齐验证通过，testOnly=false，实际打包脚本与本轮源码字节一致。下载服务以APK MIME响应，非JSON。未自动安装、提交、推送、发布或归档。产品文档一致性待最终验收；仓库Harness严格门禁和OpenSpec CLI缺失，不声明通过。
