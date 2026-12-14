# 任务（规划已批准，实施及本地验证完成，待设备验证）

- [x] 1. 确认公共设置入口、迁移边界及Terminal首次明确确认后使用公共配置的行为；记录原规范兼容调整的用户确认。保持当前工作树与分支，实施前核对远端提交，失败如实记录。
- [x] 2. 添加独立公共配置与幂等迁移：新值优先、commit失败可重试、损坏字段安全回退、旧值/其他IDE设置保留；聚焦迁移测试通过。
- [x] 3. 抽取公共方案/解析/对话框读写，移除IdeEditorSettings键盘字段及回写；全局设置添加入口，IDE原入口委托同一对话框；IDE关闭仍可设置，取消不保存。
- [x] 4. 编辑器、全局Agent和IDE Agent接入公共配置，按宿主保存页码并响应配置变化；生命周期回收、IME避让、成功发送收起键盘回归通过。
- [ ] 5. 主Terminal接入公共配置边界，未明确确认保持properties及可见性，确认后使用公共开关与方案；保留终端特有动作、宏、上滑、样式及原工具栏文本输入页，升级兼容与输入测试通过。
- [x] 6. 运行受影响模块聚焦单测、主/测试APK编译和diff检查；独立实现评审条件不足则明确标记直接自审，保存发现及证据，无开放MUST_FIX才可交付。
- [x] 7. 提供候选APK及哈希，用户安装后在模拟器验证Terminal、全局Agent、IDE Agent和编辑器及重建；验证前后配置隔离与恢复。不得未确认安装新主包，不清数据、不调用真实模型。
- [ ] 8. 更新运行台账和结果，严格门禁可用时执行，否则记录缺失；等待最终验收后才更新产品文档与归档，不自动stage/commit/push。

## 当前证据与待办

- 任务1：用户“确认,批准执行”已记录；当前分支保持，GitHub远端核对尝试因Connector域名未配置失败，未声称一致。
- 任务2、6：31项聚焦单测通过（28项termux-ui、3项app），主/测试APK编译成功，签名与旧包一致，无testOnly，zipalign和diff检查通过；直接自审无开放MUST_FIX，独立评审未进行。
- 任务3—5：实现与聚焦单测已完成；涉及设置入口、四宿主、生命周期、IME及Terminal宏/样式的设备验收尚待用户安装新主包后执行，因此暂不整体勾选。
- 任务7：候选APK及SHA256已整理，下载服务HTTP200、大小50440730字节；安装和设备验证Pending，未使用旧包结果替代。
- 任务8：台账已更新，Harness严格脚本及OpenSpec CLI缺失如实记录；最终用户验收、产品一致性审查、产品文档及归档未完成。
- 证据目录：`.harness/runs/extract-shared-extra-keyboard-preferences/`；交付目录：`/home/user/workspace/artifacts/shared-extra-keyboard/`。

## 安装后验证更新

- 用户安装后核对主APK哈希一致；累计6项聚焦设备用例通过（首轮4通过，两项测试框架修正后重跑通过）。
- 任务3、4、7的公共入口/宿主输入与配置、页码隔离、IME、发送收起和重建主要场景已验证；Terminal及全局Agent重建通过，编辑器及IDE Agent没有单列重建设备用例。
- 任务5主要边界、分页、草稿、开关、重建均通过；宏/上滑/不同样式尚未逐项设备验收，保留未整体勾选。
- 测试前后配置文件哈希一致，无真实模型请求、未发送Terminal命令；只更新测试包，主包与主代码未改。
- 设备证据：`.harness/runs/extract-shared-extra-keyboard-preferences/device-verification.json`和`/home/user/workspace/artifacts/shared-extra-keyboard-device/`。
- 严格门禁/产品一致性/最终用户验收未完成，不自动归档、stage、commit或push。
