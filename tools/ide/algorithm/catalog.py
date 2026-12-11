#!/usr/bin/env python3
"""Generate independently written Hot 100 briefs, starter code and local test fixtures."""
import json
import api
import harness
from edge_cases import EDGE_CASES
from examples import EXPLANATIONS
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
TARGET = ROOT / "termux-ui/src/main/assets/ide/algorithm/common/practice/problems.json"
PROBLEMS = []


def add(number, slug, title, params, task, cases, compare="exact"):
    assert len(cases) >= 5
    PROBLEMS.append(dict(id=number, slug=slug, title=title, params=params,
                         task=task, cases=[dict(input=a, output=b) for a, b in cases], compare=compare))


add(1,"two-sum","两数之和","int[] nums,int target","返回两个不同元素的下标，使元素和等于 target。每个输入恰有一个有效下标对。",
    [([[4,8,2],6],[0,2]),([[-5,7,3],2],[0,1]),([[6,6],12],[0,1]),([[0,9,4],4],[0,2]),([[12,-3,5],9],[0,1])],"two-sum")
add(49,"group-anagrams","字母异位词分组","String[] strs","把字母计数相同的字符串放在同一组。组和组内的排列顺序不限。",
    [([["ab","ba","xy"]],[["ab","ba"],["xy"]]),([[""]],[[""]]),([["a","a","b"]],[["a","a"],["b"]]),([["abc","cab","bca","d"]],[["abc","cab","bca"],["d"]]),([["foo","oof","bar"]],[["foo","oof"],["bar"]])],"groups")
add(128,"longest-consecutive-sequence","最长连续序列","int[] nums","返回数组中数值连续的最长集合长度，重复值只算一次。",
    [([[9,2,4,3,2]],3),([[]],0),([[7]],1),([[-2,-1,0,8]],3),([[6,4,5,7]],4)])
add(283,"move-zeroes","移动零","int[] nums","保持非零元素的相对顺序，把所有零移到末尾，返回修改后的数组。",
    [([[0,4,0,2]],[4,2,0,0]),([[0]],[0]),([[3,4]],[3,4]),([[0,0,8]],[8,0,0]),([[2,0,2,0,3]],[2,2,3,0,0])])
add(11,"container-with-most-water","盛最多水的容器","int[] height","两个竖线与横轴围成容器，返回最大面积。线高取较短的一条。",
    [([[2,5,3,4]],8),([[2,2]],2),([[5,1,5]],10),([[0,0]],0),([[1,2,3,4]],4)])
add(15,"3sum","三数之和","int[] nums","返回所有和为零的不同三元组，元素来自不同下标。输出顺序不限。",
    [([[-2,0,2,1,-1]],[[-2,0,2],[-1,0,1]]),([[0,0,0,0]],[[0,0,0]]),([[1,2,4]],[]),([[-3,1,2,2]],[[-3,1,2]]),([[-2,-2,4,0]],[[-2,-2,4]])],"combinations")
add(42,"trapping-rain-water","接雨水","int[] height","每根柱宽为一，计算下雨后柱子之间可以存下多少水。",
    [([[3,0,3]],3),([[4,1,0,2,4]],9),([[1,2,3]],0),([[2,0,1,0,2]],5),([[0]],0)])
add(3,"longest-substring-without-repeating-characters","无重复字符的最长子串","String s","返回不含重复字符的最长连续子串长度。",
    [(["abca"],3),([""],0),(["zzzzz"],1),(["dvdf"],3),(["a b a"],3)])
add(438,"find-all-anagrams-in-a-string","找到字符串中所有字母异位词","String s,String p","返回 s 中长度等于 p 且字母计数与 p 相同的子串起点。",
    [(["baba","ab"],[0,1,2]),(["a","aa"],[]),(["abcdef","bc"],[1]),(["aaaa","aa"],[0,1,2]),(["cabac","abc"],[0,2])])
add(560,"subarray-sum-equals-k","和为 K 的子数组","int[] nums,int k","统计和等于 k 的非空连续子数组数量。",
    [([[2,1,2],3],2),([[0,0,0],0],6),([[-1,1,-1],-1],3),([[5],5],1),([[1,2],9],0)])
add(239,"sliding-window-maximum","滑动窗口最大值","int[] nums,int k","窗口从左到右每次前进一步，返回每个长度为 k 的窗口最大值。",
    [([[2,7,3,1,8],3],[7,7,8]),([[4],1],[4]),([[5,2,1],2],[5,2]),([[-4,-2,-5],2],[-2,-2]),([[1,3,2],3],[3])])
add(76,"minimum-window-substring","最小覆盖子串","String s,String t","返回覆盖 t 中所有字符及其次数的最短连续子串，无解返回空串。",
    [(["aabdec","abc"],"abdec"),(["ab","b"],"b"),(["a","aa"],""),(["bbbaa","aba"],"baa"),(["xy","z"],"")])
add(53,"maximum-subarray","最大子数组和","int[] nums","返回非空连续子数组的最大和。",
    [([[-3,4,-1,2,-6]],5),([[-5,-2,-8]],-2),([[6]],6),([[1,2,3]],6),([[0,-1,0]],0)])
add(56,"merge-intervals","合并区间","int[][] intervals","合并所有相交或端点相接的闭区间，按起点升序返回。",
    [([[[4,6],[1,3],[3,5]]],[[1,6]]),([[[1,2]]],[[1,2]]),([[[1,2],[4,5]]],[[1,2],[4,5]]),([[[2,8],[3,4]]],[[2,8]]),([[[5,7],[1,2],[2,5]]],[[1,7]])])
add(189,"rotate-array","轮转数组","int[] nums,int k","把数组向右轮转 k 次，返回修改后的数组。",
    [([[1,2,3,4],1],[4,1,2,3]),([[2,4,6],5],[4,6,2]),([[7],10],[7]),([[1,2],0],[1,2]),([[-1,0,1],3],[-1,0,1])])
add(238,"product-of-array-except-self","除自身以外数组的乘积","int[] nums","返回每个位置之外所有元素的乘积，禁止使用除法。",
    [([[2,3,4]],[12,8,6]),([[0,2,3]],[6,0,0]),([[0,0,4]],[0,0,0]),([[-1,2,-3]],[-6,3,-2]),([[5,7]],[7,5])])
add(41,"first-missing-positive","缺失的第一个正数","int[] nums","返回数组中没有出现的最小正整数。",
    [([[2,3,1]],4),([[0,-1,2]],1),([[1,1]],2),([[]],1),([[5,6,7]],1)])
add(73,"set-matrix-zeroes","矩阵置零","int[][] matrix","若原矩阵某个元素为零，把该元素所在的整行、整列置零，返回结果矩阵。",
    [([[[1,0],[3,4]]],[[0,0],[3,0]]),([[[1]]],[[1]]),([[[0]]],[[0]]),([[[1,2,3],[4,0,6]]],[[1,0,3],[0,0,0]]),([[[0,2],[3,0]]],[[0,0],[0,0]])])
add(54,"spiral-matrix","螺旋矩阵","int[][] matrix","按顺时针方向从外向内遍历矩阵，返回元素序列。",
    [([[[1,2,3],[4,5,6]]],[1,2,3,6,5,4]),([[[9]]],[9]),([[[1],[2],[3]]],[1,2,3]),([[[1,2,3]]],[1,2,3]),([[[1,2],[3,4]]],[1,2,4,3])])
add(48,"rotate-image","旋转图像","int[][] matrix","把方阵顺时针旋转九十度，返回结果。",
    [([[[1,2],[3,4]]],[[3,1],[4,2]]),([[[8]]],[[8]]),([[[1,2,3],[4,5,6],[7,8,9]]],[[7,4,1],[8,5,2],[9,6,3]]),([[[0,1],[0,2]]],[[0,0],[2,1]]),([[[2,2],[3,3]]],[[3,2],[3,2]])])
add(240,"search-a-2d-matrix-ii","搜索二维矩阵 II","int[][] matrix,int target","矩阵每行和每列都递增，判断是否包含目标值。",
    [([[[1,3],[2,5]],2],True),([[[1,3],[2,5]],4],False),([[[7]],7],True),([[[7]],8],False),([[[1,2,4]],4],True)])
add(160,"intersection-of-two-linked-lists","相交链表","JsonArray listA,JsonArray listB,int skipA,int skipB","listA、listB 是链表值。非负 skipA/skipB 表示从这两个位置起共享同一尾链；均为 -1 表示不相交。返回相交节点的值，无交点返回 null。",
    [([[1,8,9],[2,3,8,9],1,2],8),([[1],[1],-1,-1],None),([[4,5],[4,5],0,0],4),([[],[], -1,-1],None),([[2,7],[7],1,0],7)])
add(206,"reverse-linked-list","反转链表","JsonArray head","链表由节点值数组表示，反转后返回节点值数组。",
    [([[2,4,6]],[6,4,2]),([[]],[]),([[9]],[9]),([[1,1]],[1,1]),([[-1,0,2]],[2,0,-1])])
add(234,"palindrome-linked-list","回文链表","JsonArray head","判断链表节点值从两个方向读取是否相同。",
    [([[1,2,2,1]],True),([[1,2]],False),([[7]],True),([[2,3,2]],True),([[1,2,3]],False)])
add(141,"linked-list-cycle","环形链表","JsonArray head,int pos","head 为节点值数组。尾节点指向 pos 下标节点，-1 表示没有环。判断是否存在环。",
    [([[1,2,3],1],True),([[1],-1],False),([[1],0],True),([[],-1],False),([[4,5],-1],False)])
add(142,"linked-list-cycle-ii","环形链表 II","JsonArray head,int pos","编码与环形链表相同，返回环入口在原数组中的下标，无环返回 -1。",
    [([[1,2,3],1],1),([[1],-1],-1),([[1],0],0),([[],-1],-1),([[3,2,5,7],2],2)])
add(21,"merge-two-sorted-lists","合并两个有序链表","JsonArray list1,JsonArray list2","合并两个非递减链表，返回合并后的节点值数组。",
    [([[1,4],[2,3]],[1,2,3,4]),([[],[]],[]),([[],[5]],[5]),([[-2,0],[-1,2]],[-2,-1,0,2]),([[1,1],[1]],[1,1,1])])
add(2,"add-two-numbers","两数相加","JsonArray l1,JsonArray l2","两个非负整数按低位在前的链表保存，返回它们的和，编码方式相同。",
    [([[1,2],[3,4]],[4,6]),([[9],[1]],[0,1]),([[0],[0]],[0]),([[9,9],[1]],[0,0,1]),([[5,1],[4]],[9,1])])
add(19,"remove-nth-node-from-end-of-list","删除链表的倒数第 N 个结点","JsonArray head,int n","删除倒数第 n 个节点，返回剩余链表的值。",
    [([[1,2,3],2],[1,3]),([[7],1],[]),([[1,2],2],[2]),([[1,2],1],[1]),([[2,4,6,8],1],[2,4,6])])
add(24,"swap-nodes-in-pairs","两两交换链表中的节点","JsonArray head","依次交换每对相邻节点，奇数个节点时最后一个保持原位。",
    [([[1,2,3,4]],[2,1,4,3]),([[]],[]),([[1]],[1]),([[1,2,3]],[2,1,3]),([[4,4]],[4,4])])
add(25,"reverse-nodes-in-k-group","K 个一组翻转链表","JsonArray head,int k","每连续 k 个节点翻转一次，末尾不足 k 个时保持顺序。",
    [([[1,2,3,4,5],2],[2,1,4,3,5]),([[1,2,3],3],[3,2,1]),([[1,2],1],[1,2]),([[1,2,3,4],3],[3,2,1,4]),([[7],1],[7])])
add(138,"copy-list-with-random-pointer","随机链表的复制","JsonArray head","节点编码为 [值,random下标或null]，next 按数组顺序连接。构造独立副本并返回相同编码。",
    [([[[4,None],[5,0]]],[[4,None],[5,0]]),([[]],[]),([[[1,0]]],[[1,0]]),([[[2,1],[3,0]]],[[2,1],[3,0]]),([[[1,None],[1,None]]],[[1,None],[1,None]])])
add(148,"sort-list","排序链表","JsonArray head","将链表按节点值非递减排序，返回节点值数组。",
    [([[4,1,3,2]],[1,2,3,4]),([[]],[]),([[1]],[1]),([[2,2,1]],[1,2,2]),([[-1,3,0]],[-1,0,3])])
add(23,"merge-k-sorted-lists","合并 K 个升序链表","JsonArray lists","输入是若干非递减链表值数组，返回合并后的节点值。",
    [([[[1,4],[2,3],[]]],[1,2,3,4]),([[]],[]),([[[]]],[]),([[[2],[1],[3]]],[1,2,3]),([[[-2,0],[-1,1]]],[-2,-1,0,1])])
add(146,"lru-cache","LRU 缓存","JsonObject operations","operations 包含 ops 和 args。实现 LRUCache(capacity)、put(key,value)、get(key)。构造和 put 返回 null，未命中的 get 返回 -1。按调用顺序返回结果。",
    [([dict(ops=["LRUCache","put","put","get","put","get"],args=[[2],[1,10],[2,20],[1],[3,30],[2]])],[None,None,None,10,None,-1]),
     ([dict(ops=["LRUCache","get"],args=[[1],[8]])],[None,-1]),
     ([dict(ops=["LRUCache","put","put","get"],args=[[1],[1,3],[2,4],[1]])],[None,None,None,-1]),
     ([dict(ops=["LRUCache","put","put","get"],args=[[2],[1,1],[1,7],[1]])],[None,None,None,7]),
     ([dict(ops=["LRUCache","put","get","get"],args=[[1],[5,9],[5],[5]])],[None,None,9,9])])
add(94,"binary-tree-inorder-traversal","二叉树的中序遍历","JsonArray root","二叉树按层序数组编码，null 表示缺少节点，末尾 null 可省略。返回中序遍历。",
    [([[2,1,3]],[1,2,3]),([[]],[]),([[5]],[5]),([[1,None,2]],[1,2]),([[3,2,None,1]],[1,2,3])])
add(104,"maximum-depth-of-binary-tree","二叉树的最大深度","JsonArray root","二叉树使用层序数组编码，返回根到最深叶节点的节点数。",
    [([[1,2,3,None,4]],3),([[]],0),([[8]],1),([[1,None,2,None,3]],3),([[1,2,3]],2)])
add(226,"invert-binary-tree","翻转二叉树","JsonArray root","递归交换每个节点的左右孩子，返回翻转后的层序编码，省略末尾 null。",
    [([[2,1,3]],[2,3,1]),([[]],[]),([[5]],[5]),([[1,None,2]],[1,2]),([[1,2,None,3]],[1,None,2,None,3])])
add(101,"symmetric-tree","对称二叉树","JsonArray root","判断二叉树的左右两部分是否互为镜像。",
    [([[1,2,2,3,4,4,3]],True),([[1,2,2,None,3,None,3]],False),([[]],True),([[7]],True),([[1,2,3]],False)])
add(543,"diameter-of-binary-tree","二叉树的直径","JsonArray root","返回任意两个节点之间最长路径的边数。",
    [([[1,2,3,4,5]],3),([[1]],0),([[1,2]],1),([[1,None,2,None,3]],2),([[2,1,3]],2)])
add(102,"binary-tree-level-order-traversal","二叉树的层序遍历","JsonArray root","从上到下逐层遍历，每层输出一个数组。",
    [([[2,1,3]],[[2],[1,3]]),([[]],[]),([[7]],[[7]]),([[1,None,2]],[[1],[2]]),([[1,2,3,4]],[[1],[2,3],[4]])])
add(108,"convert-sorted-array-to-binary-search-tree","将有序数组转换为二叉搜索树","int[] nums","把严格递增数组转换为高度平衡二叉搜索树，返回层序编码。任何合法的平衡树均可。",
    [([[-3,0,5]],[0,-3,5]),([[1]],[1]),([[]],[]),([[1,2]],[2,1]),([[1,2,3,4,5]],[3,2,5,1,None,4])],"balanced-bst")
add(98,"validate-binary-search-tree","验证二叉搜索树","JsonArray root","判断所有左子树值严格小于节点、右子树值严格大于节点，且子树也满足条件。",
    [([[2,1,3]],True),([[5,1,6,None,None,3,7]],False),([[1,1]],False),([[7]],True),([[0,-1,1]],True)])
add(230,"kth-smallest-element-in-a-bst","二叉搜索树中第 K 小的元素","JsonArray root,int k","树中值互不相同，返回按升序计数的第 k 个值，k 从一开始。",
    [([[2,1,3],2],2),([[5],1],5),([[3,1,4,None,2],3],3),([[0,-1,1],1],-1),([[2,1,3],3],3)])
add(199,"binary-tree-right-side-view","二叉树的右视图","JsonArray root","从右侧观察二叉树，返回每层最右边可见的节点值。",
    [([[1,2,3,None,5,None,4]],[1,3,4]),([[]],[]),([[7]],[7]),([[1,2,None,3]],[1,2,3]),([[1,2,3,4]],[1,3,4])])
add(114,"flatten-binary-tree-to-linked-list","二叉树展开为链表","JsonArray root","按前序遍历将树原地展开为只使用 right 的单链，返回链上的值数组。",
    [([[1,2,3,4,5]],[1,2,4,5,3]),([[]],[]),([[7]],[7]),([[1,None,2]],[1,2]),([[3,2,None,1]],[3,2,1])])
add(105,"construct-binary-tree-from-preorder-and-inorder-traversal","从前序与中序遍历构造二叉树","int[] preorder,int[] inorder","节点值不重复，利用前序和中序序列恢复二叉树，返回层序编码。",
    [([[2,1,3],[1,2,3]],[2,1,3]),([[5],[5]],[5]),([[],[]],[]),([[1,2],[1,2]],[1,None,2]),([[3,2,1],[1,2,3]],[3,2,None,1])])
add(437,"path-sum-iii","路径总和 III","JsonArray root,int targetSum","路径只能沿父到子方向延伸，可在任意节点开始或结束。统计节点值之和为 targetSum 的非空路径数量。",
    [([[1,2,3],3],2),([[0,0,0],0],5),([[5],5],1),([[],0],0),([[1,None,-1,None,1],1],3)])
add(236,"lowest-common-ancestor-of-a-binary-tree","二叉树的最近公共祖先","JsonArray root,int p,int q","节点值唯一，p 和 q 均在树中。返回它们最近公共祖先的节点值。",
    [([[3,1,5],1,5],3),([[3,1,5],3,1],3),([[2,1],2,1],2),([[4,2,6,1,3],1,3],2),([[4,2,6,1,3],1,6],4)])
add(124,"binary-tree-maximum-path-sum","二叉树中的最大路径和","JsonArray root","路径可从任意节点到任意节点，节点不重复且至少含一个节点，返回最大节点值之和。",
    [([[1,2,3]],6),([[-5]],-5),([[-2,-1]],-1),([[2,-1,3]],5),([[0]],0)])
add(200,"number-of-islands","岛屿数量","String[] grid","每个字符串是一行 0/1 网格，只有上下左右相邻的陆地相连。返回岛屿数量。",
    [([["110","010","001"]],2),([["0"]],0),([["1"]],1),([["101","010","101"]],5),([["111","111"]],1)])
add(994,"rotting-oranges","腐烂的橘子","int[][] grid","0 是空格，1 是新鲜橘子，2 是腐烂橘子。每分钟腐烂传播到上下左右的新鲜橘子。返回全部腐烂的最少分钟数，无法完成返回 -1。",
    [([[[2,1,1],[0,1,1]]],3),([[[1]]],-1),([[[0,2]]],0),([[[2,1,0,1]]],-1),([[[2,1],[1,1]]],2)])
add(207,"course-schedule","课程表","int numCourses,int[][] prerequisites","每个 [a,b] 表示先修 b 才能修 a。判断是否能完成全部课程。",
    [([3,[[1,0],[2,1]]],True),([2,[[0,1],[1,0]]],False),([1,[]],True),([1,[[0,0]]],False),([4,[[1,0],[3,2]]],True)])
add(208,"implement-trie-prefix-tree","实现 Trie 前缀树","JsonObject operations","实现 Trie()、insert(word)、search(word)、startsWith(prefix)。输入 ops/args 与调用一一对应，构造和 insert 返回 null。",
    [([dict(ops=["Trie","insert","search","startsWith","search"],args=[[],["cat"],["cat"],["ca"],["ca"]])],[None,None,True,True,False]),
     ([dict(ops=["Trie","search"],args=[[],["a"]])],[None,False]),
     ([dict(ops=["Trie","insert","search"],args=[[],["a"],["a"]])],[None,None,True]),
     ([dict(ops=["Trie","insert","startsWith"],args=[[],["xyz"],["z"]])],[None,None,False]),
     ([dict(ops=["Trie","insert","insert","search"],args=[[],["ab"],["abc"],["ab"]])],[None,None,None,True])])
add(46,"permutations","全排列","int[] nums","元素互不相同，返回所有排列，每个排列内顺序有意义，排列之间顺序不限。",
    [([[1,2]],[[1,2],[2,1]]),([[7]],[[7]]),([[0,-1]],[[0,-1],[-1,0]]),([[1,2,3]],[[1,2,3],[1,3,2],[2,1,3],[2,3,1],[3,1,2],[3,2,1]]),([[]],[[]])],"rows")
add(78,"subsets","子集","int[] nums","元素互不相同，返回所有子集，子集和子集内的顺序不限。",
    [([[1,2]],[[],[1],[2],[1,2]]),([[7]],[[],[7]]),([[]],[[]]),([[0,-1]],[[],[0],[-1],[0,-1]]),([[1,2,3]],[[],[1],[2],[3],[1,2],[1,3],[2,3],[1,2,3]])],"combinations")
add(17,"letter-combinations-of-a-phone-number","电话号码的字母组合","String digits","数字 2 到 9 对应电话按键上的英文字母，返回所有字母组合，空输入返回空数组。",
    [(["2"],["a","b","c"]),([""],[]),(["7"],["p","q","r","s"]),(["22"],["aa","ab","ac","ba","bb","bc","ca","cb","cc"]),(["9"],["w","x","y","z"])],"unordered")
add(39,"combination-sum","组合总和","int[] candidates,int target","候选数是互不相同的正整数，可重复使用，返回和为 target 的所有不同组合。",
    [([[2,3],6],[[2,2,2],[3,3]]),([[5],3],[]),([[4],8],[[4,4]]),([[2,5],7],[[2,5]]),([[1,2],3],[[1,1,1],[1,2]])],"combinations")
add(22,"generate-parentheses","括号生成","int n","生成恰含 n 对括号的所有合法序列。",
    [([1],["()"]),([2],["(())","()()"]),([3],["((()))","(()())","(())()","()(())","()()()"]),([0],[""]),([4],["(((())))","((()()))","((())())","((()))()","(()(()))","(()()())","(()())()","(())(())","(())()()","()((()))","()(()())","()(())()","()()(())","()()()()"])],"unordered")
add(79,"word-search","单词搜索","String[] board,String word","每个字符串是一行字符。能否沿上下左右相邻格组成 word，每次搜索中每格最多使用一次。",
    [([["AB","CD"],"ABD"],True),([["AB","CD"],"ABA"],False),([["A"],"A"],True),([["A"],"B"],False),([["ABC"],"CBA"],True)])
add(131,"palindrome-partitioning","分割回文串","String s","把字符串拆成若干非空回文子串，返回全部分割方法。",
    [(["aab"],[["a","a","b"],["aa","b"]]),(["x"],[["x"]]),(["ab"],[["a","b"]]),(["aba"],[["a","b","a"],["aba"]]),(["aa"],[["a","a"],["aa"]])],"rows")
add(51,"n-queens","N 皇后","int n","在 n×n 棋盘放 n 个皇后，任意两个不能同行、同列或同对角线。每行字符串用 Q 和点表示，返回所有棋盘。",
    [([1],[["Q"]]),([2],[]),([3],[]),([4],[[".Q..","...Q","Q...","..Q."],["..Q.","Q...","...Q",".Q.."]]),([0],[[]])],"rows")
add(35,"search-insert-position","搜索插入位置","int[] nums,int target","数组严格递增，返回目标下标，或保持升序所需的插入位置。",
    [([[1,3,5],3],1),([[1,3,5],2],1),([[1,3,5],0],0),([[1,3,5],8],3),([[4],4],0)])
add(74,"search-a-2d-matrix","搜索二维矩阵","int[][] matrix,int target","每行升序，下一行首元素大于上一行末元素，判断是否含目标值。",
    [([[[1,3],[5,7]],5],True),([[[1,3],[5,7]],4],False),([[[2]],2],True),([[[2]],1],False),([[[1,2,3]],3],True)])
add(34,"find-first-and-last-position-of-element-in-sorted-array","在排序数组中查找元素的第一个和最后一个位置","int[] nums,int target","非递减数组中返回目标最左和最右下标，无目标返回 [-1,-1]。",
    [([[1,2,2,2,4],2],[1,3]),([[],1],[-1,-1]),([[3],3],[0,0]),([[1,3],2],[-1,-1]),([[2,2],2],[0,1])])
add(33,"search-in-rotated-sorted-array","搜索旋转排序数组","int[] nums,int target","严格递增数组经过一次旋转，返回目标下标，无目标返回 -1。",
    [([[4,5,1,2,3],2],3),([[1],1],0),([[1],2],-1),([[2,1],1],1),([[1,2,3],3],2)])
add(153,"find-minimum-in-rotated-sorted-array","寻找旋转排序数组中的最小值","int[] nums","严格递增数组经旋转后，返回最小元素。",
    [([[4,5,1,2,3]],1),([[8]],8),([[2,1]],1),([[1,2,3]],1),([[-1,0,-4,-3]],-4)])
add(4,"median-of-two-sorted-arrays","寻找两个正序数组的中位数","int[] nums1,int[] nums2","两个数组各自非递减且总长度大于零，返回合并后的中位数。",
    [([[1,5],[2,4]],3.0),([[],[7]],7.0),([[0],[0]],0.0),([[-3,-1],[2]],-1.0),([[1,2],[]],1.5)])
add(20,"valid-parentheses","有效的括号","String s","字符串只含三类左右括号，判断能否按类型正确嵌套匹配。",
    [(["([])"],True),(["([)]"],False),(["("],False),([""],True),(["{}[]()"],True)])
add(155,"min-stack","最小栈","JsonObject operations","实现 MinStack()、push(x)、pop()、top()、getMin()，每步常数时间。构造和无返回值调用输出 null，测试只对非空栈执行读取与弹出。",
    [([dict(ops=["MinStack","push","push","getMin","pop","top"],args=[[],[3],[1],[],[],[]])],[None,None,None,1,None,3]),
     ([dict(ops=["MinStack","push","top"],args=[[],[7],[]])],[None,None,7]),
     ([dict(ops=["MinStack","push","push","pop","getMin"],args=[[],[2],[2],[],[]])],[None,None,None,None,2]),
     ([dict(ops=["MinStack","push","getMin"],args=[[],[-5],[]])],[None,None,-5]),
     ([dict(ops=["MinStack","push","push","getMin"],args=[[],[1],[4],[]])],[None,None,None,1])])
add(394,"decode-string","字符串解码","String s","表达式 k[内容] 表示内容重复 k 次，允许嵌套，返回解码字符串。",
    [(["2[ab]"],"abab"),(["2[a3[b]]"],"abbbabbb"),(["abc"],"abc"),(["1[z]x"],"zx"),(["3[a]2[c]"],"aaacc")])
add(739,"daily-temperatures","每日温度","int[] temperatures","每个位置返回还需等待多少天才会出现更高温度，没有更高温度返回零。",
    [([[30,40,35,50]],[1,2,1,0]),([[5]],[0]),([[5,4,3]],[0,0,0]),([[2,2,3]],[2,1,0]),([[1,2,3]],[1,1,0])])
add(84,"largest-rectangle-in-histogram","柱状图中最大的矩形","int[] heights","柱宽都为一，返回由相邻柱子覆盖范围内可以容纳的最大矩形面积。",
    [([[2,1,4,5,1]],8),([[3]],3),([[0]],0),([[2,2,2]],6),([[1,2,3,4]],6)])
add(215,"kth-largest-element-in-an-array","数组中的第 K 个最大元素","int[] nums,int k","按降序排列后返回第 k 个值，重复元素也参与计数。",
    [([[4,1,7,3],2],4),([[2,2,1],2],2),([[9],1],9),([[-3,-1,-2],1],-1),([[1,2,3],3],1)])
add(347,"top-k-frequent-elements","前 K 个高频元素","int[] nums,int k","返回出现次数最多的 k 个不同值，输出顺序不限，测试保证分界频次没有歧义。",
    [([[1,1,1,2,2,3],2],[1,2]),([[9],1],[9]),([[2,3,3],1],[3]),([[-1,-1,0],1],[-1]),([[4,4,5,5,6],2],[4,5])],"unordered")
add(295,"find-median-from-data-stream","数据流的中位数","JsonObject operations","实现 MedianFinder()、addNum(x)、findMedian()。构造和添加返回 null，查询时已有数据。",
    [([dict(ops=["MedianFinder","addNum","addNum","findMedian","addNum","findMedian"],args=[[],[2],[6],[],[3],[]])],[None,None,None,4.0,None,3.0]),
     ([dict(ops=["MedianFinder","addNum","findMedian"],args=[[],[7],[]])],[None,None,7.0]),
     ([dict(ops=["MedianFinder","addNum","addNum","findMedian"],args=[[],[-3],[-1],[]])],[None,None,None,-2.0]),
     ([dict(ops=["MedianFinder","addNum","addNum","findMedian"],args=[[],[0],[0],[]])],[None,None,None,0.0]),
     ([dict(ops=["MedianFinder","addNum","addNum","addNum","findMedian"],args=[[],[9],[1],[5],[]])],[None,None,None,None,5.0])])
add(121,"best-time-to-buy-and-sell-stock","买卖股票的最佳时机","int[] prices","只能先买一次、再卖一次，返回最大非负利润。",
    [([[5,2,7,1,4]],5),([[5,4,3]],0),([[8]],0),([[1,2,3]],2),([[3,3]],0)])
add(55,"jump-game","跳跃游戏","int[] nums","每个值表示从该位置最多能向右跳多少格，判断能否到达末尾。",
    [([[2,1,0]],True),([[1,0,2]],False),([[0]],True),([[3,0,0,1]],True),([[0,1]],False)])
add(45,"jump-game-ii","跳跃游戏 II","int[] nums","输入保证能到达末尾，返回从首位置到末尾所需的最少跳跃次数。",
    [([[2,1,1,1]],2),([[0]],0),([[1,1,1]],2),([[4,0,0,0]],1),([[2,3,1,1,1]],2)])
add(763,"partition-labels","划分字母区间","String s","把字符串切成尽量多的连续段，同一字母只能出现在一段中，返回每段长度。",
    [(["abac"],[3,1]),(["abc"],[1,1,1]),(["aaaa"],[4]),(["abcbde"],[1,3,1,1]),(["abacdc"],[3,3])])
add(70,"climbing-stairs","爬楼梯","int n","每次可上一级或两级台阶，返回恰好上 n 级的方案数。",
    [([1],1),([2],2),([3],3),([5],8),([10],89)])
add(118,"pascals-triangle","杨辉三角","int numRows","返回杨辉三角前 numRows 行，边界为一，内部是上一行相邻两个数之和。",
    [([1],[[1]]),([2],[[1],[1,1]]),([3],[[1],[1,1],[1,2,1]]),([4],[[1],[1,1],[1,2,1],[1,3,3,1]]),([5],[[1],[1,1],[1,2,1],[1,3,3,1],[1,4,6,4,1]])])
add(198,"house-robber","打家劫舍","int[] nums","从一排房屋取钱，相邻房屋不能同时选，返回可取的最大总额。",
    [([[2,5,3]],5),([[1,2,3,1]],4),([[9]],9),([[2,1,1,2]],4),([[0,0]],0)])
add(279,"perfect-squares","完全平方数","int n","用正完全平方数相加得到 n，返回最少项数，允许重复。",
    [([1],1),([2],2),([7],4),([13],2),([16],1)])
add(322,"coin-change","零钱兑换","int[] coins,int amount","硬币面值均为正数且供应无限，返回凑出 amount 的最少硬币数，无解返回 -1。",
    [([[1,3,4],6],2),([[2],3],-1),([[5],0],0),([[2,5],7],2),([[1],4],4)])
add(139,"word-break","单词拆分","String s,String[] wordDict","判断能否把 s 拆成词典中的非空单词，词可重复使用。",
    [(["applepenapple",["apple","pen"]],True),(["abcd",["ab","cd"]],True),(["abc",["ab","d"]],False),(["a",["a"]],True),(["aaaaab",["a","aa"]],False)])
add(300,"longest-increasing-subsequence","最长递增子序列","int[] nums","返回严格递增子序列的最大长度，子序列可以不连续。",
    [([[3,1,2,5,4]],3),([[2,2,2]],1),([[5]],1),([[5,4,3]],1),([[1,2,3,4]],4)])
add(152,"maximum-product-subarray","乘积最大子数组","int[] nums","返回非空连续子数组的最大乘积。",
    [([[2,-3,4]],4),([[-2,-3,4]],24),([[0,-2,0]],0),([[-3]],-3),([[2,3,-1,4]],6)])
add(416,"partition-equal-subset-sum","分割等和子集","int[] nums","数组由正整数构成，判断能否分成两个元素和相等的子集，每个元素恰好使用一次。",
    [([[1,2,3]],True),([[1,2,4]],False),([[2,2]],True),([[3]],False),([[1,1,2,2]],True)])
add(32,"longest-valid-parentheses","最长有效括号","String s","字符串只含左右圆括号，返回最长合法连续括号子串长度。",
    [(["(()"],2),([")()())"],4),([""],0),(["((("],0),(["()(())"],6)])
add(62,"unique-paths","不同路径","int m,int n","从 m×n 网格左上角走到右下角，每次只能向右或向下，返回路径数。",
    [([2,3],3),([1,1],1),([1,5],1),([3,3],6),([3,4],10)])
add(64,"minimum-path-sum","最小路径和","int[][] grid","网格含非负整数，只能向右或向下，返回左上到右下经过格子的最小总和。",
    [([[[1,2],[4,1]]],4),([[[7]]],7),([[[1,2,3]]],6),([[[1],[2]]],3),([[[1,5,1],[2,1,1]]],5)])
add(5,"longest-palindromic-substring","最长回文子串","String s","返回最长连续回文子串，有多个最优答案时任选一个。",
    [(["babad"],"bab"),(["cbbd"],"bb"),(["a"],"a"),(["abcd"],"a"),(["racecarx"],"racecar")],"palindrome")
add(1143,"longest-common-subsequence","最长公共子序列","String text1,String text2","返回两个字符串的最长公共子序列长度，子序列可以不连续。",
    [(["abcde","ace"],3),(["abc","abc"],3),(["abc","xyz"],0),(["","a"],0),(["abca","aca"],3)])
add(72,"edit-distance","编辑距离","String word1,String word2","每步可插入、删除或替换一个字符，返回把 word1 转成 word2 的最少步骤。",
    [(["cat","cut"],1),(["","abc"],3),(["abc",""],3),(["same","same"],0),(["kitten","sitting"],3)])
add(136,"single-number","只出现一次的数字","int[] nums","除一个值只出现一次以外，其余值均出现两次，返回唯一值。",
    [([[2,1,2]],1),([[7]],7),([[0,0,-3]],-3),([[4,1,1,2,2]],4),([[5,5,8]],8)])
add(169,"majority-element","多数元素","int[] nums","输入保证有一个值出现次数超过数组长度的一半，返回该值。",
    [([[2,1,2]],2),([[7]],7),([[1,1,2,1]],1),([[-2,-2,3]],-2),([[4,4,4,2,3]],4)])
add(75,"sort-colors","颜色分类","int[] nums","数组只包含 0、1、2，原地按非递减顺序排列并返回数组，禁止直接调用排序。",
    [([[2,0,1,2,0]],[0,0,1,2,2]),([[0]],[0]),([[2,2]],[2,2]),([[1,0]],[0,1]),([[1,2,1,0]],[0,1,1,2])])
add(31,"next-permutation","下一个排列","int[] nums","返回字典序中的下一个排列，已是最大排列时返回升序排列，需原地修改。",
    [([[1,2,3]],[1,3,2]),([[3,2,1]],[1,2,3]),([[1,1,5]],[1,5,1]),([[1]],[1]),([[1,3,2]],[2,1,3])])
add(287,"find-the-duplicate-number","寻找重复数","int[] nums","长度 n+1 的数组中，值都在 1 到 n 内，恰有一种值重复。返回重复值，要求不修改输入并使用常数额外空间。",
    [([[1,3,4,2,2]],2),([[3,1,3,4,2]],3),([[1,1]],1),([[2,2,2]],2),([[1,4,3,2,4]],4)])



def generate():
    assert len(PROBLEMS) == 100, len(PROBLEMS)
    assert len({item["id"] for item in PROBLEMS}) == 100
    assert EDGE_CASES.keys() == {problem["id"] for problem in PROBLEMS}
    assert EXPLANATIONS.keys() == {problem["id"] for problem in PROBLEMS}
    catalog = []
    for original in PROBLEMS:
        problem = dict(original)
        extra = EDGE_CASES[problem["id"]]
        assert extra, problem["id"]
        problem["cases"] = [dict(case) for case in original["cases"]] + [
            {"input": arguments, "output": expected} for arguments, expected in extra
        ]
        inputs = {json.dumps(case["input"], sort_keys=True) for case in original["cases"]}
        for arguments, _ in extra:
            key = json.dumps(arguments, sort_keys=True)
            assert key not in inputs, f'Duplicate added input in problem {problem["id"]}'
            inputs.add(key)
        catalog.append(problem)
        problem["api"] = api.api(problem["id"])
        problem["source"] = api.sources(problem["id"], problem["api"])
        problem["harness"] = {language: getattr(harness,language)(problem["id"],problem["api"]) for language in ("c","cpp")}
        signatures = "\n\n".join("~~~"+language+"\n"+source+"~~~" for language,source in problem["source"].items())
        code = chr(96) * 3
        examples = []
        names = [parameter.strip().rsplit(" ", 1)[-1] for parameter in problem["params"].split(",")]
        assert len(EXPLANATIONS[problem["id"]]) == 2
        for index, case in enumerate(problem["cases"][:2]):
            case["explanation"] = EXPLANATIONS[problem["id"]][index]
            assert len(names) == len(case["input"]), problem["id"]
            values = ", ".join(f'{name} = {json.dumps(value, ensure_ascii=False)}'
                               for name, value in zip(names, case["input"]))
            examples.append(f'### 示例 {index + 1}\n\n{code}text\n输入：{values}\n'
                            f'预期输出：{json.dumps(case["output"], ensure_ascii=False)}\n{code}\n\n'
                            f'解释：{case["explanation"]}')
        problem["document"] = (
            f'# {problem["id"]}. {problem["title"]}\n\n'
            f'{problem["task"]}\n\n'
            '## 解题接口\n\n只需实现以下函数或类，处理单个案例。不要编写 main、读取输入或序列化输出。'
            '包装器负责将用例转换为真实数组、链表和树，调用你的实现并比较返回值；void 函数读取原地修改结果。\n\n'
            + signatures + '\n\n'
            +             '## 本地示例\n\n' + "\n\n".join(examples) +
            f'\n\n本题附 {len(problem["cases"])} 个本地用例，可在 practice/problems.json 中扩展。'
            '通过率按这些用例计算。题意为独立简述，题目编号与题名用于索引。\n\n'
            '## 开始\n\n文件树中长按此文档，选择「开始挑战」。编辑生成的解答文件后点 Run。'
            '每个用例在独立进程中执行，超时、异常和答案不符会记录为失败。案例编码仅供理解和扩展测试，转换由框架完成。详见 PRACTICE.md。\n\n'
            f'[原题](https://leetcode.cn/problems/{problem["slug"]}/)\n'
        )
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_text(json.dumps(catalog, ensure_ascii=False, separators=(",", ":")) + "\n")
    print(f"Generated {len(catalog)} problems and {sum(len(p['cases']) for p in catalog)} cases")


if __name__ == "__main__":
    generate()
