# Wine 桌面共享存储修复提案

## 问题与依据

用户反馈 Wine 桌面的文件管理器看不到 sdcard，希望必要时使用 `~/storage/shared`。当前内置 Wine desktop 使用原生 GLIBC 后端；预构建前缀仅将 D/E 盘映射至下载子目录，Z 盘指向运行时目录，不提供整个 Android 共享存储入口。PRoot Wine 启动参数另有缺口：未绑定 `/sdcard` 或其实际目录，宿主绝对路径软链接进入 guest 后可能悬空。

`SharedStorageSetup` 创建的 `~/storage/shared` 指向 Android 共享存储；它不是可绕过 Android 权限的独立存储。模拟器上已确认链接存在、包的传统读写权限已授予；`run-as` 仍不可读，但该执行上下文不能证明真实 App 进程也不可读。模拟器目前未检测到 Wine/Box64/PRoot 可执行文件，本阶段不宣称已复现 Wine 窗口问题。

## 目标与用户可见行为

- Wine 文件管理器提供默认 `G:` 共享存储盘，直达手机共享存储根目录，可浏览 Download、Documents、Pictures 等子目录。
- 原生 Wine 解析宿主共享目录；PRoot 显式绑定真实目录到 guest，保证 `/sdcard` 和标准 shared 入口有效。优先检查 `/sdcard`，必要时解析 `~/storage/shared`，不得绑定一个仍然悬空的链接。
- Wine 桌面入口复用现有存储授权与链接初始化；权限不足、目录不可读或盘符冲突须说明原因。拒绝共享存储权限不得破坏私有前缀，或导致无限授权循环。
- 保留已有 C/D/E/F/Z 盘及用户设置。G 盘已有非本功能管理的对象时保留并提示冲突，不强行覆盖。

## 范围与非目标

覆盖内置原生 Wine desktop，以及既有 PRoot Wine 桌面的同类共享目录链路；共用启动脚本的游戏路径须回归。仅建立已有权限范围内的目录/盘符映射，不复制共享目录文件，不扩大 Android 的访问权限，不增加 USB/物理 SD 卡协议，不修改 Linux 桌面文件管理器或 Agent 后台生命周期。

## 兼容性、风险与回滚

新旧前缀在下次启动时获得受管理的 G 盘，无需重建或重下 Wine。共享存储可见范围取决于 Android 授权和系统限制，Android/data 等受限目录不承诺解锁。PRoot 需同时处理路径别名，防止共享链接在 guest 悬空；不得将空路径或 `/` 误绑为共享盘。既有 G 盘冲突须可诊断。回滚恢复相关启动/授权代码，仅清理可确认属于本功能的盘符，不删除用户文件或原有盘符。

## 文档与确认

HTTP 契约不变，`api_docs: N/A`。产品行为有变化，`product_docs: Required`，最终验收后新建能力文档 `docs/product/wine-runtime.md`，一致性保持 Pending。用户在审阅方案后明确要求覆盖 GLIBC 并复用现有 G 盘；按此修正实施，不新增盘符。

用户已修正并确认：不新增 S 盘，桌面模式复用 G 盘；直接启动游戏时保留既有 G 游戏盘语义。GLIBC 与 PRoot 都在本次修复范围。
