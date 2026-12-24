# Wine 组件覆盖与统一参数编辑规格

## ADDED Requirements

### Requirement：各环境独立交付 DXVK 补丁候选
系统必须保持现有普通版 dxvk_1.10.3 不变，在 glibc、PRoot Wine 与 Hangover 增加已打 D3D9 Exp/ExpP 补丁的 dxvk_verteck_1.10.3 候选。

#### Scenario：选择普通 PRoot 的旧版 DXVK
- 给定游戏采用 rootfs_proot，并显式选择新增 shared-dxvk-verteck-1.10.3。
- 当准备、下载、安装并启动已发布的共享补丁组件。
- 则所选归档必须包含修复后的 x86/x64 Windows DLL，按现有 x32/x64 布局部署；运行版本可追溯。
- 且菜单不能因 glibc Async 包已经发布而将未补丁的上游原包宣称为修复版本。

#### Scenario：glibc 选择同名共享补丁候选
- 给定游戏采用 glibc_termux_box。
- 当用户在正常 DXVK 菜单浏览版本。
- 则必须提供显示名严格为 dxvk_verteck_1.10.3 的独立共享候选，其双架构 DLL 与 PRoot/Hangover 选择同一归档；原有 native Async 包不改名、不覆盖。

#### Scenario：ARM64 Hangover 使用共享补丁组件
- 给定 Wine Unix 端为 ARM64 Hangover，应用依赖 x86/x64 DXVK。
- 当按该后端合同解析与部署 DLL。
- 则保留 Windows PE 架构校验与既有翻译链；不得用 ARM64 Unix 驱动替代 Windows DLL。

#### Scenario：两类组件名称与语义保持
- 给定普通版 ID 为 rootfs_dxvk_1.10.3，glibc Async ID 为 native-dxvk-async-1.10.3。
- 当发布共享补丁候选。
- 则普通版条目与资产完全不变，glibc 既有 Async 包也不覆盖；新增独立共享补丁候选与 PRoot 布局归档，APK 与组件库索引必须一致。

#### Scenario：效果未验证
- 给定某设备或后端只完成编译、下载或文件部署。
- 当报告修复状态。
- 则不得声称其游戏黑地面已经解决，必须单独记录对应设备的实际场景结果。

### Requirement：无效字段直接在正常参数菜单编辑
系统必须取消“修正运行参数”独立中间页和“校验并继续编辑”步骤，将当前格式可确认身份的配置作为草稿直接显示在正常多级参数编辑器中。

#### Scenario：截图中的 Zink disabled 无效
- 给定当前格式配置的 Zink 值为 disabled，其他身份和映射结构有效。
- 当用户打开编辑或运行参数。
- 则直接显示正常参数菜单，允许进入其他字段和 Zink 选择，错误显示在实际字段附近；不得进入独立诊断字段列表。
- 且不自动改写 disabled，用户必须显式选择有效值。

#### Scenario：未完成更正就保存
- 给定草稿仍有字段缺失或组合无效。
- 当从任一保存入口提交。
- 则拒绝保存/准备/启动并定位相关字段，保留草稿继续编辑；不得构造可执行的无效 RuntimeProfile。

#### Scenario：更正后保存及取消
- 给定用户显式更正了草稿中的所有错误。
- 当保存。
- 则执行完整校验、并发快照和占用保护后原子发布，保留原游戏和容器绑定。
- 当取消或丢弃。
- 则不写回文件；旋转恢复不得绕过来源变化冲突检查。

#### Scenario：文件身份不可确认
- 给定 schema、身份、绑定或结构不可信。
- 当用户进入编辑。
- 则由正常宿主页报告不可编辑与重新读取动作，不渲染原始诊断字段表，不猜测或重建数据。

### Requirement：遵守当前数据合同
本变更不得新增旧 schema、旧目录或旧字段兼容，不迁移旧数据，不自动填默认值，不以容器重建或驱动回退掩盖错误。
