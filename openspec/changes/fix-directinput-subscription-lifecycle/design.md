# 设计

## 订阅维护

将旧协议订阅与接口身份共同交由GamepadApiPolicy管理。notify=true只增加订阅，notify=false仅查询设备，不能取消已有订阅；显式RELEASE删除身份与订阅，桥接停止清空。API禁用继续阻断推送并复位已按下状态，重新开启保留有效订阅。保留另一套多槽协议既有路径。

### 真机验收发现的兼容性回归

小米11日志确认本变更新增的ConcurrentHashMap.newKeySet在APK脱糖后的j$.util.concurrent.ConcurrentHashMap中缺少对应方法，导致GamepadApiPolicy构造时抛出NoSuchMethodError，游戏运行页无法初始化。作为已批准手柄修复的验收回归，订阅集合改用既有运行环境支持的CopyOnWriteArraySet，保持去重、并发迭代和显式释放语义，不改变产品范围。补充从实际APK提取DEX后在小米11独立Android进程执行策略的兼容性验证，对旧包复现失败、对新包验证初始化及订阅生命周期；不安装APK、不修改应用数据或游戏进程。

## DirectInput连接

枚举使用临时UDP socket查询，使用完成显式释放其Android客户端登记并关闭；不关闭已获取设备使用的固定7948通道。每次临时查询独立平衡Winsock引用。活动通道创建幂等，Acquire确保通道存在并确认订阅成功，失败释放资源并返回DIERR_INPUTLOST，不再返回假成功。Unacquire停止读取通知后显式退订并关闭，后续Acquire重新创建通道。普通Wine9.15与Hangover11.16沿用同源补丁处理。

实现以明确校验输入片段的补丁脚本接在现有apply-api-flags.py之后；构建使用隔离任务目录及固定源码，仅更新普通Wine x86_64/i386与Hangover aarch64/i386的dinput和dinput8共8个DLL，保留其余DLL、builtin标记、节对齐、成员名称及原部署方式。

## 风险、验证与回滚

敏感资产为termux-x11/src/main/assets/wine.tar.gz，影响上述四种架构的DirectInput。风险是DLL与Java策略不一致、错误连接恢复、丢失现有API开关语义。用户已批准本修复，修改前保存原归档及成员摘要；回滚需配套恢复本次Java、补丁与归档，不改prefix、配置或游戏文件。

聚焦测试以真实策略和从真实补丁源码提取的C连接函数验证获取、重复枚举、显式释放、重新获取、请求失败和API开关；构建与检查8个DLL及归档差异。运行安装链路回归、Java编译及正常APK构建，核对原文件名、签名、无testOnly和载荷一致性。新APK由用户手动安装，设备验收保持待确认。
