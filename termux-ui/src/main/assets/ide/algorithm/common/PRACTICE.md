# Algorithm 刷题

在文件树的 problems 中长按题目，选择「开始挑战」。只实现生成的函数或类方法，处理单个案例，不需要 main、输入读取、JSON 或打印答案。再次开始会打开已有解答，不覆盖代码。

例如两数之和的接口：

~~~java
public int[] twoSum(int[] nums, int target)
~~~

~~~cpp
vector<int> twoSum(vector<int>& nums, int target)
~~~

~~~c
int* twoSum(int* nums, int numsSize, int target, int* returnSize)
~~~

C 返回数组需 malloc 分配并设置 returnSize；二维结果同时设置 returnColumnSizes。链表和树使用标准 ListNode、TreeNode，随机链表使用 Node。Java 节点类由 practice 包提供，C/C++ 节点结构在 types.h / types.hpp 中，生成的解答已包含所需导入。

LRUCache、MinStack、Trie、MedianFinder 直接实现构造函数和各方法；包装器负责创建实例、按顺序调用。原地修改题使用 void 接口，包装器读取被修改的参数。

完成后点 Run，仅编译当前挑战。判题器将每个案例写入临时输入文件并重定向到独立测试进程的 stdin，由内部包装器转换为参数、调用解答并比较结果。可以打印调试信息，但打印内容不作为答案。

每例解题阶段最多 4 秒、256 MiB RSS、64 KiB 输出；运行环境冷启动单独最多等待 30 秒；超时、异常与答案不符均记为失败。日志显示失败输入、期望、实际结果和通过率，报告保存在 .practice/results/p题号.json。用例文件 practice/problems.json 可以自行扩展；通过率仅对应这些本地用例，并非 LeetCode 在线提交结果。

案例中的链表值数组、二叉树层序数组、环入口 pos、共享尾链下标、随机指针下标和设计题 ops/args 都是框架的存储格式。包装器负责构造真实节点关系、定位树中节点、输出序列化以及部分对象身份检查；解题函数只接收节点和原生参数。原地题自动读取修改结果。判题支持无序多解、最长回文多解和平衡 BST 的合法形状。

在偏好设置 → 工具链 → 准备工具链安装当前语言工具和 Python 3。Java 使用 JDK 17–21、Gradle 8.7；C/C++ 使用 Clang、CMake、Ninja。Gson/cJSON/nlohmann JSON 仅用于内部包装器，不属于解题接口。

题号、题名对应 LeetCode Hot 100，题意为独立简述，每题附 8 个本地用例，覆盖基础场景和该题的典型边界。部分题含大输入或长操作序列。上游 JSON 组件许可和固定提交/源码哈希见 practice/THIRD-PARTY.json 及对应许可证文件。

## 挑战记录与抽题

功能标签栏「挑战记录」中可查看错题、已通过题目和全部题目。点击「随机挑战」后弹出大脑抽题动画，题目卡片快速蹦出，最后定格选中的题目。只从从未通过的题目中等概率选择；点击「开始挑战」打开对应语言的解答，不会覆盖已有解答。全部通过后停止抽题，可从列表复习。

每次完成全部本地用例判题计一次提交，含通过的那次，答案错误、运行异常和超时计入，编译错误和中途取消不计。每次通关会保存本轮用了几次提交，累计失败记录在通关后仍保留。记录在 `.practice/history/`，与各个工程一起保存。升级前只有最近一次结果可恢复，界面会标记，无法补出此前未保存的尝试次数。
