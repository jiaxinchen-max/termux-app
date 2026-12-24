# 交付记录

用户已批准按新契约实施，不考虑历史数据兼容。分类恢复包与选择性安装已完成：85 个组件、18 个叶子目录，共用 `component-menu.json`；离线清单和任务 schema 2，拒绝旧平铺包。页面支持默认空选、分类/版本勾选、全选/半选/清空、返回及重建恢复、Wine prefix 关联与确认；执行端冻结集合，只暂存/验证/重装有效选择，保留先卸载再安装、失败停止和当前任务重试。

59 个 Java、7 个 Python 测试通过；本地 APK 构建及签名、ABI、testOnly、资源与内容一致性核对通过。编译机同名 `termux-components-offline-all-20261224.7z` 已原子替换：85 项原生完整解包逐项 SHA256 通过，当前 App 生产读取器 inspect/all/single/category/cross/wine 全部通过。总包 1,719,540,428 字节，SHA256 `0fb9593327b198a76afe7fbe8f8edaa46f69628e890216043575d81c6bf561db`。原始组件字节、版本及安装目标未变，无去重。

APK 位于 `/home/user/workspace/artifacts/organize-selectable-offline-components/termux-app_apt-android-7-debug_arm64-v8a.apk`，55,546,179 字节，SHA256 `c4bcf9284070273d70b2e9c575692460a3f53999971245ecccda5997c0832ac6`。整包私有快照仍占空间，实心 7z 仍可能解码整包；界面工具提示已说明。

真机/模拟器实装验证 Pending，按约定由用户手动安装；没有自动部署。产品文档与一致性验收 Pending；Harness 引导文件、verify.sh、baseline specs、OpenSpec CLI 缺失，strict gate Unavailable。用户追加授权“推送所有代码”，现在进入提交推送阶段；GitHub 组件发布与归档不在本轮范围，dirty X11 子模块保持原样。提交前当前源码摘要与已测构建一致，Wine 打包回归重新验证通过。
