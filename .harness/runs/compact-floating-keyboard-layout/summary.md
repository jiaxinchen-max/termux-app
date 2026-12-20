# 紧凑键盘和termux-ui设置已实施，等待用户设备验收

竖屏默认高度改为内容高度，普通四行空闲260dp，组合／候选／错误及进度按需显示，Fn按六行计算。旧48%默认迁移为自动，可识别的手调高度及横竖屏记忆保留。ABC／123／#+=／Fn为左列唯一切页入口，顶部切页栏及底部重复123删除，底部中英、固定9/26、空格和回车；顶部移除停靠切换，保留拖动、收起、设置及角标缩放。

内置设置改成LocalGamesActivity下的真正子页，复用SettingsMenuBuilder与FrostedDialogBuilder及主题。显示方式为悬浮／停靠，宽度、高度自动／比例、透明度、重置、预览及许可可达。原库设置名称经非导出alias进入相同菜单，消费跳转、层级返回、旋转刷新及全局模式隔离均有测试。

124项聚焦测试通过（floating-ime 92、termux-ui 24、app 8），Lint 0错误／7警告，主APK构建通过。实际NativeGraphics键盘横竖屏、中文候选和主设置页面渲染已查看。APK原文件名、原签名、非testOnly、arm64、非导出alias及下载完整GET验证通过。238个静态资产和原生库内容完全沿用上一包，包大小仅增加4096字节。详细证据见build/agent-tmp/compact-floating-keyboard/。

新版未在小米11安装，安装由用户手动完成；设备验收及产品文档一致性Pending，不归档。保留detached HEAD及既有未提交改动，未执行stage／commit／push。远端只读核对因Connector未配置github.com失败，未声称与远端一致；Harness引导／CLI／strict门禁缺失为Unavailable。
