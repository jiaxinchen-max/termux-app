# 原位发布验证

授权：用户2026-12-21明确要求现在发布，并使用此前Git token。目标是jiaxinchen-max/termux-app-packages既有五个Native prefix release资产及两份索引，不含应用仓库推送或设备APK安装。

已核对远端main基线ebfe5fc8f3807763773b3077234abcbe932d0f91，固定本地候选与APK bundle及索引。五份旧包完整备份并核验；新候选上传、下载校验后切回原资产名，再一次匿名下载正式URL，五个大小/摘要均匹配。无残留临时发布资产。

catalog-v1.json与repository/index-v1.json通过一个GitHub GitData提交原子同步，提交8904881c44e762b99e3f8da4bf693487d1f6f6e5；只更新五个prefix描述符，其余62项不变。提交内容与公开main文档一致。APK链接已再次完整下载验证。

证据：build/agent-tmp/glibc-wine-desktop-assets/publication/publication-verification.json；旧包备份在同目录backups/。发布凭据只经隐藏终端输入并保留在当次进程内存中。

这是组件分发验证；小米11和其他Wine/Proton运行验收仍Pending，未擅自安装APK或修改设备。严格Harness门禁不可用，未写成通过。产品知识与归档等待最终用户验收。
