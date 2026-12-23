# Vortek差异移植运行摘要

用户已批准直接扩展现有Vortek；实现CPU BC6H/BC7与BC1～BC5精度对齐、BC6/7 GPU解码、专项SPIR-V pass和必要的查询/复制/资源处理，不叠加整库Wrapper、不改变客户端协议。没有旧数据迁移或兼容回退。

静态SPIRV依赖在远端编译机构建四ABI；本地真实重编arm64 native及原名APK，保留正常签名、无testOnly，已核对APK包内库与设备测试库。下载已匿名回读字节验证。

22项Python、147项Java、主机和小米11各46项Vulkan用例通过，小米11原生12帧呈现通过。glibc/PRoot/Hangover的隔离Wine前缀在进入Vulkan前失败，尚不能判Wine游戏回归通过；Mali设备缺失。自查没有开放MUST_FIX，但不替代独立审查与设备验收。严格Harness门禁Unavailable，产品文档Pending。

APK由用户手动安装；用户本轮明确要求“推送一下代码”，已授权将本次变更提交并推送到`master-x11-submodule-tmp`。发布结果以实际提交号和远端核对记录为准。未归档，不修改已有无关子模块工作。
