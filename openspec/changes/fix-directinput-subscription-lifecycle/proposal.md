# 修复DirectInput订阅与重新获取连接

小米11的古剑奇谭二已经获取虚拟手柄设备，但Android订阅列表为空；临时恢复7948订阅后，同一方向键操作立即移动游戏主菜单。普通枚举的notify=false请求会删除已有订阅；DLL枚举还会关闭重建全局socket，Unacquire后Acquire未重建连接且忽略失败。

用户在该排查结论和修复范围之后明确回复“批准执行”，作为本变更计划、实现和配套DLL资产修改授权。仅修复订阅维护、枚举与输入通道隔离、连接重新获取及失败反馈；保持64字节协议、独立API开关、映射、配置和各架构部署。回归并编译正常APK，供用户手动安装。无Git提交推送、设备安装或发布授权。

不修改HTTP契约，api_docs=N/A。用户可见手柄可用性变化，product_docs=Required，目标docs/product/game-controllers.md；最终验收前一致性保持Pending。Harness引导及严格脚本、OpenSpec CLI和产品基线缺失，采用现有文件布局记录，不宣称完整门禁通过。
