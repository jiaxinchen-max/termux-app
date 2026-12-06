# 规划直接审阅

结论：规划可提交用户确认。此为单代理直接自审，不是独立评审或代码验证；没有未解决的规划 MUST_FIX。业务代码尚未修改。

## 需求与证据

- `IdeActivity.createLinuxProject` 当前只选择模板，`IdeLinuxTemplate.create` 只生成 C／GTK／Qt CMake；规划补齐语言分支、Java模板和原子发布测试。
- `IdeLinuxRunMode.read/write` 与 `IdeLinuxBuildPanel` 引入目标级模式记忆；规划明确替代该行为，不静默改写上一轮已验证事实。
- `IdeLinuxProject` 当前构造器要求CMakeLists，`validateRoot`还参与导入；规划明确Java标记优先识别及Android不误判，并包括v1和无标记工程兼容。
- `IdeBuildService.executeLinux` 当前统一检查cmake/ninja/clang/clang++，不能直接用于Java；设计增加配置专属依赖和独立Gradle管线。
- `IdeBuildService.killGroup` 依赖启动runner身份仍可核验，正常退出可能遗漏后代；规划要求监督者存活至清理完成，测试后台后代、双fork、setsid与PID身份。
- `IdeTerminalSessions.stop` 只调用shell的finishIfRunning；共享终端该操作只杀shell PID。规划要求标签拥有监督者，覆盖shell自行退出和关闭标签，而非仅靠UI对象销毁。
- `IdeLinuxConsole.latest` 保留已结束TerminalSession；规划要求转换有界只读结果、断开引用并验证FD和线程退出。
- `linux-run.sh` 目前只对直接子进程做shell收尾。规划补齐后代监督和完成回执，保留socket身份保护与私有显示边界。

## 范围、风险和回滚

已明确Java/C/C++无新增源码断点调试、仅Termux原生、单application、无自定义命令配置；避免将运行向导误报为完整调试器。原生监督资产构建钩子和生命周期属于明确风险范围，确认后才改。若涉及共享JNI、权限或发布配置，必须重新补充范围。

对宿主死亡监测补充Android多线程父线程退出风险，禁止未经设备验证只用PDEATHSIG。对监督者自身SIGKILL和不可中断内核等待如实限制，禁止伪报清理成功或全UID查杀。打包方案不依赖so提取，不给Java用户增加Clang要求；自举构建验证未通过前不能降级运行。

产品知识目标路径已存在但不是本轮行为的验收证据；保持一致性Pending，不把规划写为已上线。回滚不删除用户工程，切回旧实现前必须收尾新监督任务。当前工具缺失不能被自审替代。

## 后续实施门槛

用户确认四件规划文件；完成按ABI监督者构建打包可行性验证；实施后另行运行聚焦／真实进程验证、代码审阅与可用门禁。现有40项测试和上轮PTY证据不代表本次类型和监督方案已验证。
