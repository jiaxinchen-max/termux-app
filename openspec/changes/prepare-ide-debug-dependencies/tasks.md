# 实施任务

## 规划与确认

- [x] 核对工具链 prepare/check、Debug 启动预检、JDI 助手与现有脚本测试。
- [x] 形成中文 proposal/design/specs/tasks、API 与产品文档分类，以及风险、回滚和工具限制记录。
- [x] 完成直接规划审阅，记录结构检查与无开放 MUST_FIX；不声称独立审阅。
- [x] 用户以“批准执行”确认本次规划和安装脚本影响，开始实施。

## 实施与验证

- [x] prepare 缺包映射加入 gdb、bash、coreutils，复用一次合并安装和已有工具。
- [x] prepare/check 增加 java/javac/JDI 与 GDB/Bash/mkfifo 运行探测；保留自定义 JDK 选择、自动 JDK 重解析及准确失败。
- [x] 保持普通 Build/Gradle 原有条件，同步中英文准备确认文案。
- [x] 扩展现有脚本行为回归并执行，覆盖缺失依赖合并、幂等、JDK 自动解析、自定义 JDK、安装/探测失败、check 和旧构建兼容。
- [x] 完成聚焦验证、差异审阅与证据散列；记录真实安装、新 APK 及 strict gate 的实际状态，不把替身结果当设备安装通过。
- [x] 向用户交付结果，最终验收与产品一致性保持 Pending；另获授权后才更新正式产品文档、Git 操作或归档。

## 本轮证据与边界

34项脚本行为测试通过；旧脚本对照12项失败。证据：/home/user/workspace/artifacts/ide-debug-toolchain-20261207/report.md。Shell语法、XML和差异检查通过，直接源码审阅完成；未实际安装包或APK，strict因缺脚本未运行。另发现Java层旧opt目录JDK选择优先级这一既有P2，超出本次已批准四文件范围，详见同目录review-findings.yaml；已询问是否加入Issues。产品文档与用户验收仍Pending。
