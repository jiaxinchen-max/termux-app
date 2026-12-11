# Algorithm 按需大脑抽题动画 · 2026-12-11

- 移除挑战记录页常驻转盘及宽按钮，顶栏保留紧凑的「随机挑战」按钮。最近选题的「打开挑战」改为轻量文字/图标按钮。
- 点击后打开独立圆角遮罩弹层：原生矢量大脑轻微跳动、神经节点闪动、题号和题名卡片快速向外蹦出，2.8 秒后定格题目。点击「开始挑战」打开对应解答；关闭弹层保留已选题目，不自动打开文件，不提供弹层内重抽。
- 仍从从未通过的题目中用 SecureRandom 等概率选取。候选在播放前固定，题目卡片为表现动画；抽题不增加挑战次数。取消、侧栏分离和 Activity 销毁均停止动画并释放弹层，过期加载不再弹出界面。
- 使用 Android Canvas/Path 和现有 Material 组件，无新增外部依赖、位图载荷或独立 JVM 组件。颜色适配当前明暗主题；关闭系统动画时直接显示选择结果。

## 验证

- `IdePracticeDrawDialogTest` 两项通过：未通关候选定格后等待用户开始、只打开一次；首帧前关闭后无延迟选题或开文件。
- emulator-5554 上仅执行新 UI 方法 `IdePracticeNotebookUiTest#brainAnimationIsOnDemandAndOpensAnUnsolvedProblem`，8.855 秒通过。使用完整 100 题模板并标记第 1 题通过，检查无常驻动画、按钮弹出独立动画、选中不为第 1 题、点开始后打开对应解答、抽题不改次数且未提交任何构建任务。未重跑编译判题回归。
- UI 线程在点击后 900 ms 捕获实际 View 动画帧，并断言动画 phase > 0 且 < 0.85，确认并非只显示静态结果。图片 `/private/tmp/ide-practice-brain-draw/brain-burst-frame.png`；记录页及完成态截图在同目录。
- 最终 Android APK 构建通过；用户项目和偏好保留，历史 X11 子模块脏改动未触碰。

最终 APK 46938094 字节，较上版增加 8267 字节，SHA256 `767b5a6930b9d5d35f9bea867aef63439c58ba9c9152df4e82a94a8ba611a6fc`；已覆盖安装 emulator-5554。

## 简笔画样式调整

按用户要求移除飘出题目的卡片底色、边框和阴影；大脑移除填色、渐变和背景光晕，仅保留适配明暗主题的单色轮廓、脑回线条和空心神经节点。保留现有抽选和蹦题时序。APK 构建通过，已安装 emulator-5554；复用 UI 用例 8.514 秒通过，并检查实际动画中间帧 `/private/tmp/ide-practice-brain-sketch/brain-sketch-frame.png`。未新增样式专用测试或重跑编译判题。最终 APK SHA256 `2e9622c5f93ee9a12d72a68bc479927ee71803d7cd949cb124db707450522407`。

## 精简按钮与说明

移除抽题过程中的 Drawing 禁用按钮、状态提示、概率说明和记录页页脚；概率规则归入随机挑战/大脑 tooltip，计数规则归入统计数字/题目行 tooltip，历史记录恢复说明归入题目行 tooltip，筛选/空状态说明归入筛选器 tooltip。仅抽中后显示「开始挑战」，收小结果弹层；保留实际错误和题目/统计数据。宿主定向测试 2 项通过，5554 UI 用例 59.722 秒通过（包含动画中按钮 GONE 和 tooltip 已设置的检查），实际截图在 `/private/tmp/ide-practice-minimal/`。APK 已安装，SHA256 `1654417af34acb1e2e459afe86618799b1cd0c8ce3cf28af648a4b62f1cd0107`。

## 点击脑袋重新抽题

- 点击脑袋启动新一轮动画，完成态和抽题中均可重抽；取消旧动画/排队回调并隐藏旧结果与开始按钮，完成后只打开最新结果。
- 继续使用从未通过的候选池；多道候选时排除上一轮题目，只有一道时仍允许重新播放抽取。不新增按钮或常驻说明，中英文 tooltip 和无障碍描述提供操作说明。
- 每轮重新打乱飘出的题目文字并恢复动画高度；关闭弹层停止动画，不修改挑战次数或启动构建。
- 宿主 `IdePracticeDrawDialogTest` 4 项通过，覆盖重抽、更换结果、单候选、关闭回调和只打开最新结果。Robolectric 会加速动画，中间帧仍由设备用例检查。
- emulator-5554 定向 UI 用例 `IdePracticeNotebookUiTest#brainAnimationIsOnDemandAndOpensAnUnsolvedProblem`：`OK (1 test)`，39.853 秒。检查初次动画中间帧、点击脑袋后旧结果隐藏、重抽不为上一题或已通过题、开始打开最新解答，挑战次数和构建任务状态不变。
- 已保留数据更新安装，APK 非签名载荷、签名及 zipalign 校验通过。交付路径 `build/ide-delivery/termux-app-androidide-arm64-debug.apk`，46,946,531 字节，较上一交付增长 0 字节（ZIP 对齐后总大小）。SHA256 `74ae0ab538697ddd3ecb219c4a14bd3f874e5126b19b69fdbe16e9d2cbe55d30`。
- 本轮构建/设备日志和校验记录：`/private/tmp/ide-practice-redraw/`。
