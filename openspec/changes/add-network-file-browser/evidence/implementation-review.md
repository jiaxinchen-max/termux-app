# 实现审查与验证记录

审查范围为网络浏览、三协议客户端、共享条目呈现、本地入口／工具栏改动、依赖和Manifest，不包含已有Wine／X11原生代码。实施审查时用户已批准实施及APK构建；用户随后明确授权提交并推送至master-x11-submodule-tmp，设备安装仍由用户手动执行。

## 实现与需求对应

| 能力 | 实现来源 | 验证 |
| --- | --- | --- |
| 首页网络入口、统一列表／网格及工具栏 | GameFileManagerActivity、BrowserEntryViews、NetworkFileBrowserActivity | 本地操作、空白菜单、详情、网络UI、网格密度和视图记忆用例 |
| 三协议连接和浏览 | RemoteConnection、RemotePath、SftpFileClient、FtpFileClient、SmbFileClient | 真实OpenSSH／FTP／Samba隔离服务目录与读写往返 |
| 可选凭据和主机指纹 | ConnectionStore、SecretStore、NetworkBrowserModel、SftpFileClient | 不记住不落盘、API21拒绝持久化、原子备份恢复、首次主机确认／变更拒绝／取消过期请求；真实Keystore待验 |
| 上传下载、移动、删除及冲突 | RemoteTransfers、ClientSupport、LocalTransferGuard、三协议客户端 | 递归／中文／空目录／内容一致性／冲突／链接／根保护／取消／只读与认证错误 |
| 前台任务与中断 | NetworkTransferService、TransferStore、TransferJob、TransferRecord | 去重、部分失败记录、中断不重放；真机生命周期仍待验 |
| 下载后复用本地能力 | NetworkFileBrowserActivity下载选择器和任务入口、GameFileManagerActivity初始目录、既有BrowserDocumentsProvider | 本地操作和Provider授权回归；游戏导入全链路真机待验 |

位置模型由RemoteConnection与RemotePath组合承载，未引入单独RemoteLocation类；协议路径不会转换为本地File交给Wine。远程内容先显式下载，再通过原本地浏览器打开、编辑或导入。Samba首版要求填写已知共享，不提供服务器共享枚举。

## 已修正的审查问题

- 递归删除在遍历之前验证连接根保护，避免先删根下内容再报错。
- SMB读取元数据、打开与删除使用不跟随重解析点语义，并拒绝检测到的链接。
- 配置、凭据、任务原子文件读取识别备份恢复；敏感数据不写普通配置、Intent或任务日志。
- 过期连接请求和主机指纹确认按请求代次取消；未保存表单的临时凭据关闭后清理。
- 单一前台执行器串行写入，去重和失败批次保留已完成数量；未知结果不重连重放。
- SFTP／FTP发布能力差异要求任务绑定确认；默认同名停止。上传临时路径在失败时可观察，下载取消只清理本任务本地文件。
- 原本地回归用例更新第四个首页入口，并重置测试授权broker避免测试顺序干扰。
- APK清理AGP增量ZIP空洞后重新对齐和使用原密钥签名，逐项核对应用内容与最新Gradle构建完全一致；没有更名或testOnly。

## 验证结论

最新命令构建成功，termux-ui 33项、app 52项，共85项通过，无失败／错误／跳过；其中7项使用真实隔离协议服务。详细命令、源文件哈希、测试汇总和安装包证明见verification.json。协议依赖固定版本和许可见dependencies.json及APK内assets/licenses/network-file-browser.txt。

Activity与Service在合并后的APK Manifest中均为exported=false。下载HTTP 200，MIME为Android APK，PK ZIP头、大小与SHA256匹配APK证明。

## 待验证边界

- 未安装到小米11或其他真机，没有真实Android界面、旋转、后台长传输、杀进程的端到端验证。
- API21/23 ART上的依赖运行与Android Keystore持久化加密往返仍待验证；Java8字节码和SDK28/30 Robolectric通过不等价于此兼容性验收。
- 原有SDK28 Activity测试因既有ColorStateList窗口背景加载失败；本轮未修改该主题资源。通过生成副本仅将相关UI用例改为SDK30运行同一断言，原始失败不计为通过。
- 真实SMB服务已协商SMB3并启用服务端必需签名；SMB2实际协商、Windows重解析点及所有协议失败矩阵未全部覆盖。
- 最大验证文件为2MiB+31字节；未验证GB级文件、长时间断网、所有服务器的重命名差异。
- SFTP/FTP客户端接口不能提供并发发布绝不覆盖的保证：任务绑定的显式风险确认后才允许相关写操作，已有目标仍拒绝；不承诺批次原子性、自动续传或跨连接移动。
- Harness引导、OpenSpec CLI及严格门禁脚本缺失，strict_gate为Unavailable；产品文档一致性等待最终用户验收。

审查未发现本次范围内尚未处理的MUST_FIX；此结论不表示真机兼容性或严格门禁已经通过。原始SDK28主题测试失败保留在工作日志中，SDK30验证仅为当前可运行环境的补充证据。产品文档最终一致性与归档等待用户验收。
