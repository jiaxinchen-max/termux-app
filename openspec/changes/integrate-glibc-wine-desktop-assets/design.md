# 设计

## 交付与构建
在distribution/termux-app-packages的Native prefix打包链路中，将附件固定字节写入delta.tgz并登记manifest.json；这两个文件不得再有source/sourceRoot映射，防止恢复时从Wine或rootfs复制不同内容。包内保留一套小写resources/themes/light路径，清理旧包中对应大小写重复的文件记录及空主题目录。其他文件与源映射不变。

WFM固定摘要8723c0844e75de8c0a3ce2118a9f04935fb817ad27032bc1757a1e47a1df03b0，主题固定摘要5bf9940a832cc855e6c75807faab324d715f0bd96ad5370dbcbb48da44c3636d。构建器校验输入大小与摘要，生成可复现输出、来源记录及新bundle资产摘要。完整重新制包和从已验证预制包重新打包共享同一构建函数。

五个既有native_prefix组件就地更新，文件名和URL不变，prefixComponentVersion与索引version同步递增。源码中的distribution bundle与APK bundle必须字节一致。无额外运行时下载依赖、迁移标记、共享组件或新准备快速路径。

## C盘内容与默认值
WFM位于drive_c/windows/system32/wfm.exe；主题位于drive_c/windows/resources/themes/light/light.msstyles。按预制user.reg的Shell Folders生成桌面和Programs下的Unicode“文件管理器.lnk”，目标为C:\windows\system32\wfm.exe，工作目录C:\。Wine用户root、Proton用户steamuser，不共用硬编码用户路径。

新包user.reg统一ThemeManager的ThemeActive=1、DllName、ColorName=Blue、SizeName=NormalSize和浅色偏好；覆盖重复Colors段中受管理的深色值，保留无关设置。打入C:\windows\termux-desktop-light.reg与termux-desktop-dark.reg两个模板。启动前小型shell helper按现有主题设置导入，默认light；dark使用原经典深色颜色并停用浅色视觉样式。Native的Z盘不是宿主根目录，导入必须使用C盘路径。

## 范围与保护
删除先前独立组件依赖、Python运行时补齐、资源收据、额外会话锁及Java桌面资源就绪检查；不迁移旧prefix。原有prefix恢复、字体、控制器、游戏退出逻辑不变。

修改范围为Native打包脚本/预制资产与元数据、APK组件索引、启动主题helper及其安装器、聚焦测试。仓库保护策略与Harness引导不存在，policy_id=Unavailable_MissingRepositoryPolicy。原拟保护范围已获批准，用户最新修订明确将实现收敛至C盘制包链路。

## 验证、发布与回滚
校验五包固定资源、用户快捷方式、唯一主题路径、颜色与manifest/delta/bundle摘要一致性、包可重复生成、源映射依赖不再覆盖附件；调用生产restore函数验证全新prefix以及卸载后全新恢复。检查PRoot/ARM不被引入x64依赖。

复用主机Wine10进行WFM快捷方式、C/G/中文路径及主题API/渲染验证；真机与未运行版本保持Pending。编译原名、原签名且无testOnly APK，核对与本地五包的索引绑定。远端发布在候选和验证完成后按授权执行；发布前APK不宣称可直接获取新版远端包。

回滚恢复原预制包、索引和主题调用，不处理历史数据。产品文档、归档待最终验收，缺失的严格门禁记Unavailable。
