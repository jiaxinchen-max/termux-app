# glibc Wine预制C盘桌面资源

WFM和白色主题直接放入五个既有Native预制prefix的`delta.tgz`，随新建或重装C盘释放。
不增加共享组件、首次运行补丁或已有prefix迁移。APK只包含bundle元数据和主题选择脚本。

固定来源、架构、大小和摘要见
`distribution/termux-app-packages/native-desktop-resources.json`。
WFM为x86-64 PE，由所选Wine/Box64执行；不适用于ARM原生Hangover。
资源来源附件不附额外许可文本，此处不推断许可。

```sh
python3 tools/wine/desktop-assets/build.py \
  --inputs /path/to/attachments --output /path/to/new-candidate
python3 tools/wine/desktop-assets/test_desktop_assets.py
```

构建器先验证现有bundle的资产及delta文件摘要，使用与完整Native制包器相同的
`native_prefix_desktop.apply`写入固定资源、两类快捷方式、默认浅色注册表和明暗模板。
输出在新目录，保留原下载URL与归档文件名，更新版本/摘要；重复构建结果一致且不重复加版本。
源文件和脚本无网络、发布或Git副作用。

完整重建Wine prefix使用`package-native-wine-prefix.py --desktop-assets /path/to/attachments`。
更新候选时同步distribution预制资产、APK bundle与索引，组件库索引使用同一描述符。
远端原位发布需经用户授权，尚未发布的候选APK不能获取新版远端资源。

资源路径：
- `C:\windows\system32\wfm.exe`
- `C:\windows\resources\themes\light\light.msstyles`
- 实际Windows用户的Desktop和Start Menu\Programs下的`文件管理器.lnk`

Wine explorer继续管理桌面；不设置全局文件关联或自动在程序独占模式弹出WFM。
已有light/dark设置通过C盘内的模板导入；Native Z盘不指向宿主根目录。
主题目录没有指向Wine/rootfs副本的source映射，旧大小写重复记录在制包时移除。

测试调用生产恢复器检查五种全新prefix及删除后重新释放；Unix/Wine来源文件使用小型替身，
桌面资源使用归档真实字节，因此不能将此项当成原生Wine运行验证。
