"""LeetCode-style signatures and private native adapters for Hot 100 templates."""
JAVA_TYPES = {
    "I":"int", "B":"boolean", "D":"double", "S":"String", "A":"int[]", "M":"int[][]",
    "L":"ListNode", "T":"TreeNode", "R":"Node", "LA":"ListNode[]", "SA":"String[]",
    "CA":"char[][]", "LS":"List<String>", "LI":"List<Integer>",
    "LLI":"List<List<Integer>>", "LLS":"List<List<String>>", "V":"void",
}
CPP_TYPES = {
    "I":"int", "B":"bool", "D":"double", "S":"string", "A":"vector<int>",
    "M":"vector<vector<int>>", "L":"ListNode*", "T":"TreeNode*", "R":"Node*",
    "LA":"vector<ListNode*>", "SA":"vector<string>", "CA":"vector<vector<char>>",
    "LS":"vector<string>", "LI":"vector<int>", "LLI":"vector<vector<int>>",
    "LLS":"vector<vector<string>>", "V":"void",
}
C_RETURNS = {
    "I":"int", "B":"bool", "D":"double", "S":"char*", "A":"int*", "M":"int**",
    "L":"struct ListNode*", "T":"struct TreeNode*", "R":"struct Node*",
    "LI":"int*", "LS":"char**", "LLI":"int**", "LLS":"char***", "V":"void",
}
DECLARATIONS = {
1:"twoSum|A|A nums,I target",
49:"groupAnagrams|LLS|SA strs",
128:"longestConsecutive|I|A nums",
283:"moveZeroes|V|A nums",
11:"maxArea|I|A height",
15:"threeSum|LLI|A nums",
42:"trap|I|A height",
3:"lengthOfLongestSubstring|I|S s",
438:"findAnagrams|LI|S s,S p",
560:"subarraySum|I|A nums,I k",
239:"maxSlidingWindow|A|A nums,I k",
76:"minWindow|S|S s,S t",
53:"maxSubArray|I|A nums",
56:"merge|M|M intervals",
189:"rotate|V|A nums,I k",
238:"productExceptSelf|A|A nums",
41:"firstMissingPositive|I|A nums",
73:"setZeroes|V|M matrix",
54:"spiralOrder|LI|M matrix",
48:"rotate|V|M matrix",
240:"searchMatrix|B|M matrix,I target",
160:"getIntersectionNode|L|L headA,L headB",
206:"reverseList|L|L head",
234:"isPalindrome|B|L head",
141:"hasCycle|B|L head",
142:"detectCycle|L|L head",
21:"mergeTwoLists|L|L list1,L list2",
2:"addTwoNumbers|L|L l1,L l2",
19:"removeNthFromEnd|L|L head,I n",
24:"swapPairs|L|L head",
25:"reverseKGroup|L|L head,I k",
138:"copyRandomList|R|R head",
148:"sortList|L|L head",
23:"mergeKLists|L|LA lists",
94:"inorderTraversal|LI|T root",
104:"maxDepth|I|T root",
226:"invertTree|T|T root",
101:"isSymmetric|B|T root",
543:"diameterOfBinaryTree|I|T root",
102:"levelOrder|LLI|T root",
108:"sortedArrayToBST|T|A nums",
98:"isValidBST|B|T root",
230:"kthSmallest|I|T root,I k",
199:"rightSideView|LI|T root",
114:"flatten|V|T root",
105:"buildTree|T|A preorder,A inorder",
437:"pathSum|I|T root,I targetSum",
236:"lowestCommonAncestor|T|T root,T p,T q",
124:"maxPathSum|I|T root",
200:"numIslands|I|CA grid",
994:"orangesRotting|I|M grid",
207:"canFinish|B|I numCourses,M prerequisites",
46:"permute|LLI|A nums",
78:"subsets|LLI|A nums",
17:"letterCombinations|LS|S digits",
39:"combinationSum|LLI|A candidates,I target",
22:"generateParenthesis|LS|I n",
79:"exist|B|CA board,S word",
131:"partition|LLS|S s",
51:"solveNQueens|LLS|I n",
35:"searchInsert|I|A nums,I target",
74:"searchMatrix|B|M matrix,I target",
34:"searchRange|A|A nums,I target",
33:"search|I|A nums,I target",
153:"findMin|I|A nums",
4:"findMedianSortedArrays|D|A nums1,A nums2",
20:"isValid|B|S s",
394:"decodeString|S|S s",
739:"dailyTemperatures|A|A temperatures",
84:"largestRectangleArea|I|A heights",
215:"findKthLargest|I|A nums,I k",
347:"topKFrequent|A|A nums,I k",
121:"maxProfit|I|A prices",
55:"canJump|B|A nums",
45:"jump|I|A nums",
763:"partitionLabels|LI|S s",
70:"climbStairs|I|I n",
118:"generate|LLI|I numRows",
198:"rob|I|A nums",
279:"numSquares|I|I n",
322:"coinChange|I|A coins,I amount",
139:"wordBreak|B|S s,LS wordDict",
300:"lengthOfLIS|I|A nums",
152:"maxProduct|I|A nums",
416:"canPartition|B|A nums",
32:"longestValidParentheses|I|S s",
62:"uniquePaths|I|I m,I n",
64:"minPathSum|I|M grid",
5:"longestPalindrome|S|S s",
1143:"longestCommonSubsequence|I|S text1,S text2",
72:"minDistance|I|S word1,S word2",
136:"singleNumber|I|A nums",
169:"majorityElement|I|A nums",
75:"sortColors|V|A nums",
31:"nextPermutation|V|A nums",
287:"findDuplicate|I|A nums",
}
DESIGNS = {
    146:("LRUCache","I capacity", [("get","I","I key"),("put","V","I key,I value")], "lRUCache"),
    155:("MinStack","", [("push","V","I val"),("pop","V",""),("top","I",""),("getMin","I","")], "minStack"),
    208:("Trie","", [("insert","V","S word"),("search","B","S word"),("startsWith","B","S prefix")], "trie"),
    295:("MedianFinder","", [("addNum","V","I num"),("findMedian","D","")], "medianFinder"),
}


def parameters(specification):
    return [dict(kind=kind, name=name) for kind, name in
            (value.strip().split() for value in specification.split(",") if value.strip())]


def api(number):
    if number in DESIGNS:
        owner, constructor, methods, prefix = DESIGNS[number]
        return dict(owner=owner, constructor=parameters(constructor), cPrefix=prefix,
                    methods=[dict(name=name, returns=result, params=parameters(args)) for name,result,args in methods])
    name, result, args = DECLARATIONS[number].split("|")
    return dict(owner="Solution", name=name, returns=result, params=parameters(args))


def java_params(params):
    return ", ".join(JAVA_TYPES[p["kind"]] + " " + p["name"] for p in params)


def cpp_params(params):
    by_reference = {"A","M","CA","LA","SA","LS"}
    return ", ".join(CPP_TYPES[p["kind"]] + ("&" if p["kind"] in by_reference else "") + " " + p["name"] for p in params)


def c_params(params, returns=None):
    result = []
    for param in params:
        kind, name = param["kind"], param["name"]
        if kind in ("A",):
            result += [f"int* {name}", f"int {name}Size"]
        elif kind in ("M","CA"):
            result += [("int** " if kind=="M" else "char** ") + name,
                       f"int {name}Size", f"int* {name}ColSize"]
        elif kind in ("SA","LS","LA"):
            result += [("struct ListNode** " if kind=="LA" else "char** ") + name, f"int {name}Size"]
        else:
            result += [C_RETURNS[kind] + " " + name]
    if returns in ("A","LI","LS","M","LLI","LLS"):
        result.append("int* returnSize")
    if returns in ("M","LLI","LLS"):
        result.append("int** returnColumnSizes")
    return ", ".join(result) or "void"


def sources(number, value):
    java_imports = "import java.util.*;\n"
    for kind, name in [("L","ListNode"),("T","TreeNode"),("R","Node")]:
        if any(param["kind"] in (kind, "LA" if kind=="L" else kind) for param in value.get("params", [])) or value.get("returns")==kind:
            java_imports += f"import practice.{name};\n"
    if value["owner"]=="Solution":
        java_body = f'    public {JAVA_TYPES[value["returns"]]} {value["name"]}({java_params(value["params"])}) {{\n        throw new UnsupportedOperationException("请完成本题");\n    }}'
        cpp_body = f'    {CPP_TYPES[value["returns"]]} {value["name"]}({cpp_params(value["params"])}) {{\n        throw std::logic_error("请完成本题");\n    }}'
        c_body = f'{C_RETURNS[value["returns"]]} {value["name"]}({c_params(value["params"], value["returns"])}) {{\n    abort();\n}}'
    else:
        owner=value["owner"]
        java_parts=[f'    public {owner}({java_params(value["constructor"])}) {{ throw new UnsupportedOperationException("请实现构造函数"); }}']
        cpp_parts=[f'    {owner}({cpp_params(value["constructor"])}) {{ throw std::logic_error("请实现构造函数"); }}']
        c_parts=[f'typedef struct {owner} {owner};\n\n{owner}* {value["cPrefix"]}Create({c_params(value["constructor"])}) {{ abort(); }}']
        for method in value["methods"]:
            java_parts.append(f'    public {JAVA_TYPES[method["returns"]]} {method["name"]}({java_params(method["params"])}) {{ throw new UnsupportedOperationException("请实现本方法"); }}')
            cpp_parts.append(f'    {CPP_TYPES[method["returns"]]} {method["name"]}({cpp_params(method["params"])}) {{ throw std::logic_error("请实现本方法"); }}')
            c_name=value["cPrefix"] + method["name"][0].upper()+method["name"][1:]
            args=owner+"* obj"
            if method["params"]: args+=", "+c_params(method["params"])
            c_parts.append(f'{C_RETURNS[method["returns"]]} {c_name}({args}) {{ abort(); }}')
        c_parts.append(f'void {value["cPrefix"]}Free({owner}* obj) {{ free(obj); }}')
        java_body="\n\n".join(java_parts)
        cpp_body="\n\n".join(cpp_parts)
        c_body="\n\n".join(c_parts)
    return dict(java=f'package challenges.p{number:04d};\n\n{java_imports}\nclass {value["owner"]} {{\n{java_body}\n}}\n',
                cpp='#include "types.hpp"\n\nclass '+value["owner"]+' {\npublic:\n'+cpp_body+'\n};\n',
                c='#include "types.h"\n\n/* 实现题目函数；包装器负责调用与输入输出。 */\n'+c_body+'\n')
