# 验证记录

## 自动验证
键盘模块全部105项测试通过，零失败、错误和跳过。包含常用页底行四键、292／360／800像素布局完整、行数与默认高度不变、点按和长按取消、换页释放、中文同步／异步提交及失败、控制器发送目标键码等检查。Robolectric实际绘制横竖布局已查看。

文件浏览器四组既有UI回归共44项通过，零失败、错误和跳过；与键盘105项合计149项通过。APK assembleDebug 已成功，构建耗时55秒。文件UI既有API28用例因仓库原有ColorStateList背景资源限制，使用临时生成的SDK30副本运行同一断言，不修改仓库原测试或生产资源。

## 设备与门禁边界
用户手动安装新APK前，手机实际编辑框、终端、IDE和X11光标行为均标为待验。不自动安装，不声称设备验证通过。Harness引导、verify.sh和OpenSpec CLI缺失，严格门禁不可用。

## 已处理的验证过程问题
首轮发现既有底行子视图数量断言仍为4，已随获批的八键布局更新为8。尝试直接在Robolectric Android编辑框内观察导航的测试未得到预期光标移动，故不将其用作平台验证；改为通过实际键盘控制器检查当前InputConnection收到的KEYCODE_MOVE_HOME、KEYCODE_MOVE_END、KEYCODE_DPAD_LEFT、KEYCODE_DPAD_RIGHT及完整按下抬起。最终105项回归全部通过，平台实际效果留待设备验收。

## APK二进制校验
原文件名 termux-app_apt-android-7-debug_arm64-v8a.apk；无 testOnly，签名与上一交付包相同，16KiB ZIP对齐通过。本次文件竖三点资源已进入APK，已有FPS叠加保留；所有 assets 与原生库同上一交付包逐字节一致，未混入无关控制器类。

大小：57,918,439字节；SHA-256：9a309575df44b3d694c9a8a2fac7d8a71b8997e30ceb0b2cb44b5f82231e8a8f。产物保存在工作区 artifacts/file-menu-cursor-keys 下，仅APK作为交付文件，日志和校验材料保存在task-state中。

## 附件交付
已上传为真实APK附件，完整HTTP GET返回200，MIME为APK，实际下载字节数与SHA-256均同本地产物一致。下载地址：https://de.shopee.io/api/platform/file/v1/objects/de-agent-task/3dabf353f23245e89f3c565c7a8d0de8.apk
