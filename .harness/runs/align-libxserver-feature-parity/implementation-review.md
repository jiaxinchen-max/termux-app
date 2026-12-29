# 实现候选复核

按 stellios-code-review 对协议、所有权、线程、安装门禁、构建配方和规划逐项直接自审，非独立审查。当前候选可以进入经授权的设备验证，不能替代设备或产品验收。

修正了内置握手缺少角色检查、服务端队列断连并发释放、FD/句柄接收等待界面线程、连接重建后旧缓冲区注册残留、旧代次Xorg工作项进入新连接、JNI局部引用、样例RUNPATH指向编译目录及缺失C++运行库等问题。共享桥接库的导出符号未删除；NDK25/30的实际ARM64对象布局对照一致。

独立窗口路径在Xorg主线程使用AHB读取、CPU像素转换和所选screen的GC上传；保留窗口裁剪/合成与Damage。它带来CPU拷贝成本；探针和host mock不能证明某款游戏的画面正确或性能合格。实际RPC服务器的resize/destroy、颜色和设备故障仍需真机验证。

参考 evidence/reviewed-source-hashes.json、evidence/abi-consumers.json、evidence/candidate-inspection.json、evidence/apk-verification.json。完整限制及发布就绪状态见 implementation-review-findings.yaml。产品文档一致性保持Pending。
