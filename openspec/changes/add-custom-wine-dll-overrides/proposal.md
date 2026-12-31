# Function Library 支持自定义 DLL

## Why

Function Library 目前只提供 Direct3D、DirectSound、DirectMusic、DirectShow、DirectPlay、DirectInput 和 XInput。配置某个游戏的其他 DLL 时，页面缺少可添加的加载顺序条目。

## What Changes

- 在 Function Library 最后一行提供「添加函数库」（Add Function Library），输入 DLL 名称后选择「内置」「原生」或「原生优先，回退内置」。已添加条目可编辑和移除，名称统一显示为 `WINHTTP` 这类去掉后缀的大写模块名。
- 自定义项随当前游戏的运行配置保存。游戏下次启动时，Native Wine、PRoot Wine 和 Hangover 使用保存的设置。
- 自定义项只覆盖同名 DLL。固定项为其余 DLL 提供默认策略，运行时继续校验 Hangover 控制器 DLL 支持的加载顺序。
- 函数库统一管理 DLL 加载顺序。用户在运行时「控制器」页启用或关闭 XInput 和 DirectInput。

## Capabilities

### New Capabilities

- `wine-dll-overrides` 定义逐游戏的自定义 DLL 加载顺序、界面交互及各 Wine 后端的生效方式。

### Modified Capabilities

当前仓库没有已归档的 DLL 加载顺序基线规格。相关控制器要求见已有 `default-controller-dll-load-order` 变更。

## Impact

影响 Android 游戏运行配置页、配置保存验证及 Native 和 PRoot 的 Wine 启动脚本。当前游戏已有的配置结构可承载新增列表。功能的边界是 DLL 加载顺序，DLL 文件来源由游戏和 Wine 管理。主要风险是同一 DLL 在多个来源中重复匹配，或启动后端未收到已保存配置。回滚通过撤销编辑入口、配置解析及启动合并接线完成。
