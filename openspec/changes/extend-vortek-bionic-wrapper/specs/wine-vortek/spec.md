# Vortek 差异移植规格

## 新增需求

### Requirement：直接复用现有Vortek链路
系统必须在现有Android Vortek服务端内补充缺失功能，保持系统Vulkan、既有图形菜单和固定glibc客户端协议。

#### Scenario：三种Wine运行
- 当glibc Wine、普通PRoot Wine或ARM64 Hangover使用现有Vortek
- 则从同一服务端获得新增能力，不要求新Wrapper模式或新Android运行时组件；Hangover不添加外部Box64。

### Requirement：BC6H和BC7仿真正确性
系统必须在设备缺少对应原生格式时提供经验证的BC6H／BC7解码，并保留现有BC1～BC5路径；每个格式的查询、创建、采样及释放保持一致。

#### Scenario：HDR和颜色空间
- 当使用BC6H有符号／无符号或BC7线性／sRGB纹理
- 则解码保留HDR／符号／alpha／颜色空间，不能将BC6H统一转换成8位颜色；边缘、行距、mipmap、array和局部上传与参考结果一致。

#### Scenario：原生支持
- 当设备原生支持当前格式
- 则优先使用该格式原生路径，不额外解码。

### Requirement：GPU解码路径按真实条件执行
系统必须在队列和资源条件满足时使用已验证的计算解码，每次上传只有一个解码责任，顺序、布局、同步和生命周期正确。

#### Scenario：GPU或CPU算法选择
- 当GPU路径条件满足或不满足
- 则分别使用已验证GPU算法或本版本明确实现的CPU算法，不在不支持compute的队列dispatch，不切换用户图形后端或D3D组件。

#### Scenario：失败和停止
- 当初始化失败、运行错误、取消、断连或device销毁
- 则报告具体阶段并完整释放本次资源，不以状态不明的重试冒充成功。

### Requirement：专项shader修正融入现有Inspector
系统必须复用已有ShaderInspector，按驱动及应用条件应用缺少的复合特化常量修正和优化屏障，并保留来源与许可。

#### Scenario：触发及未触发
- 当命中或没有命中适用驱动／shader条件
- 则分别执行经过验证的pass或维持原路径，和已有改写不冲突；日志能确认pass及结果，失败不冒充成功。

### Requirement：能力判定考虑真实仿真
系统必须区分原生能力、已实现仿真、有语义损失的兼容处理及未实现功能，不能只看原生feature就拒绝已有仿真，也不能靠声明支持放行缺失实现。

#### Scenario：原生缺少但仿真具备
- 当底层缺少某格式或功能，但当前路径具备完整且经验证的仿真
- 则允许通过对应仿真执行，不因原生缺少而一律阻断。

#### Scenario：两条路径均不满足
- 当游戏必需能力没有原生支持也没有对应完整仿真
- 则明确指出缺失能力，不仅修改版本或feature标志、不自动降级DXVK或更换图形后端。

### Requirement：验证与构建证据如实
系统必须记录GPU、有效路径、纹理格式、shader修正及失败阶段，并分别记录三种Wine和不同GPU的验证边界。

#### Scenario：小米11与Mali
- 当在Adreno660小米11完成回归但没有Mali设备证据
- 则只报告小米11结果，Mali专项效果和性能保持待验证。

#### Scenario：APK交付
- 当交付本变更APK
- 则本地实际重编所改native，保留原名、正常签名且无testOnly，由用户手动安装；代码推送另循明确授权。

## 范围边界
不新增整库Wrapper运行时或模式选择，不修改固定RPC／ring buffer，不开放Vortek的OpenGL／WineD3D／Zink，不移植实验性BCn→ETC2有损转码或仅声明支持的伪功能，不考虑旧数据兼容。缺失Harness严格门禁不得写为通过。
