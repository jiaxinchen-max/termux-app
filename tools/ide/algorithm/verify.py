#!/usr/bin/env python3
"""Linux-only build and execution verification for the three Algorithm project recipes."""
import argparse
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import platform
import shutil
import subprocess
import sys
import tempfile

REPO = Path(__file__).resolve().parents[3]
ASSETS = REPO / "termux-ui/src/main/assets/ide/algorithm"
BASE = REPO / "termux-ui/src/main/assets/ide/linux/java"
CHECKS = []

JAVA_GOOD = """
package challenges.p0001;
class Solution {
    public int[] twoSum(int[] nums,int target) {
        System.out.print("debug without newline");
        for(int i=0;i<nums.length;i++) for(int j=i+1;j<nums.length;j++)
            if(nums[i]+nums[j]==target) return new int[]{i,j};
        return new int[0];
    }
}
"""
CPP_GOOD = """
#include "types.hpp"
class Solution {public:
    vector<int> twoSum(vector<int>& nums,int target) {
        std::cout << "debug without newline";
        for(int i=0;i<(int)nums.size();i++) for(int j=i+1;j<(int)nums.size();j++)
            if(nums[i]+nums[j]==target) return {i,j};
        return {};
    }
};
"""
C_GOOD = """
#include "types.h"
int* twoSum(int* nums,int numsSize,int target,int* returnSize) {
    fputs("debug without newline", stdout);
    for(int i=0;i<numsSize;i++) for(int j=i+1;j<numsSize;j++)
        if(nums[i]+nums[j]==target) {int* out=malloc(2*sizeof(int));out[0]=i;out[1]=j;*returnSize=2;return out;}
    *returnSize=0; return NULL;
}
"""


def check(label, condition):
    if not condition:
        raise AssertionError(label)
    CHECKS.append(label)
    print("PASS " + label, flush=True)


def command(args, cwd, env=None, timeout=180, expected=0):
    print("RUN " + " ".join(map(str, args)), flush=True)
    result = subprocess.run(list(map(str, args)), cwd=cwd, env=env, universal_newlines=True,
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
    print(result.stdout[-20000:], flush=True)
    if expected is not None and result.returncode != expected:
        raise RuntimeError(f"exit {result.returncode}, expected {expected}")
    return result


def copy_recipe(recipe, destination):
    folder = ASSETS / recipe
    for relative in json.loads((folder / "files.json").read_text()):
        target = destination / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(folder / relative, target)


def make_project(root, language):
    root.mkdir()
    if language == "java":
        for relative in ("settings.gradle", "gradle.properties"):
            shutil.copy2(BASE / relative, root / relative)
        (root / "gradle/wrapper").mkdir(parents=True)
        for relative in ("gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties"):
            shutil.copy2(REPO / relative, root / relative)
        shutil.copy2(REPO / "gradlew", root / "gradlew")
    copy_recipe("common", root)
    copy_recipe(language, root)
    (root / ".termux-ide-algorithm.json").write_text(json.dumps(dict(version=2, language=language)))
    (root / ".practice").mkdir()
    (root / ".practice/active").write_text("p0001\n")
    problems = json.loads((root / "practice/problems.json").read_text())
    (root / ".practice/generated").mkdir()
    for problem in problems:
        if language != "java":
            (root / f".practice/generated/p{problem['id']:04d}.{language}").write_text(problem["harness"][language])
        source_path(root, language, problem["id"]).parent.mkdir(parents=True, exist_ok=True)
        source_path(root, language, problem["id"]).write_text(problem["source"][language])
    return problems


def source_path(root, language, number):
    if language == "java":
        return root / f"src/main/java/challenges/p{number:04d}/Solution.java"
    return root / f"solutions/p{number:04d}.{language if language == 'c' else 'cpp'}"


def build(root, language, env):
    if language == "java":
        command(["sh", "gradlew", "--no-daemon", "--max-workers=2", "--console=plain", "installDist"], root, env)
        return [str(root / "build/install/termux-app/bin/termux-app")]
    command(["cmake", "-S", root, "-B", root / "build", "-G", "Ninja", "-DCMAKE_BUILD_TYPE=Debug"], root, env)
    command(["cmake", "--build", root / "build", "--parallel", "2"], root, env)
    return [str(root / "build/algorithm")]


def check_report(root, passed, total):
    report = json.loads((root / ".practice/results/p0001.json").read_text())
    check(f"{root.name}: {passed}/{total}", report["passed"] == passed and report["total"] == total)
    check(f"{root.name}: rate {passed / total:.0%}", report["passRate"] == round(100 * passed / total, 2))


def syntax_all(root, language, problems, env):
    if language == "java":
        jars = list((root / "build/install/termux-app/lib").glob("gson-*.jar"))
        check("Gson runtime dependency exists", len(jars) == 1)
        sources = sorted((root / "src/main/java").rglob("*.java"))
        command([Path(env["JAVA_HOME"]) / "bin/javac", "-J-Xmx256m", "-cp", jars[0],
                 "-d", root / "syntax-classes", *sources], root, env)
    else:
        combined = root / ("all.c" if language == "c" else "all.cpp")
        header = "practice.h" if language == "c" else "practice.hpp"
        lines = [f'#include "{header}"']
        for problem in problems:
            number = problem["id"]
            lines.append(f"#define run_case run_case_p{number:04d}")
            if language == "cpp": lines.append(f"namespace p{number:04d} {{")
            elif problem["api"]["owner"] == "Solution":
                name=problem["api"]["name"]
                lines.append(f"#define {name} {name}_p{number:04d}")
            lines.append(f'#include ".practice/generated/p{number:04d}.{language}"')
            if language == "cpp": lines.append("}")
            elif problem["api"]["owner"] == "Solution": lines.append("#undef "+problem["api"]["name"])
            lines.append("#undef run_case")
        combined.write_text("\n".join(lines) + "\n")
        compiler = "cc" if language == "c" else "c++"
        standard = "-std=c11" if language == "c" else "-std=c++17"
        command([compiler, standard, "-fsyntax-only", "-I", root / "practice", combined], root, env)
    check(language + ": all 100 generated solutions compile", True)


def verify_judge(root, env):
    spec = importlib.util.spec_from_file_location("algorithm_judge", root / "practice/judge.py")
    judge = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(judge)
    problems = json.loads((root / "practice/problems.json").read_text())
    for problem in problems:
        for case in problem["cases"]:
            check(f'fixture {problem["id"]}', judge.matches(problem, case["input"], case["output"], case["output"]))
    check("numeric booleans are distinct", not judge.equal(True, 1))
    check("two-sum rejects duplicate index", not judge.matches(problems[0], [[3, 3], 6], [0, 0], [0, 1]))
    check("two-sum accepts reversed indices", judge.matches(problems[0], [[3, 3], 6], [1, 0], [0, 1]))
    check("palindrome accepts equivalent optimum",
          judge.matches(dict(compare="palindrome"), ["babad"], "aba", "bab"))
    check("BST rejects unbalanced equivalent ordering",
          not judge.matches(dict(compare="balanced-bst"), [[1, 2, 3]], [1, None, 2, None, 3], [2, 1, 3]))
    # Slow JVM/runtime startup is separate from the student's execution deadline.
    startup = root / "startup.py"
    startup.write_text("import time; time.sleep(0.3); print('@ALGORITHM_READY@',flush=True); print('@ALGORITHM_RESULT@1',flush=True)\n")
    previous_case, previous_startup = judge.CASE_SECONDS, judge.STARTUP_SECONDS
    judge.CASE_SECONDS = 0.2
    check("cold startup excluded from case budget", judge.evaluate([sys.executable,str(startup)],[]).get("actual")==1)
    judge.STARTUP_SECONDS = 0.1
    check("runtime startup has a separate bound", "启动超时" in judge.evaluate([sys.executable,str(startup)],[]).get("error",""))
    judge.CASE_SECONDS, judge.STARTUP_SECONDS = previous_case, previous_startup
    worker = root / "fault.py"
    for name, body, expected in [
        ("timeout", "import time; print('@ALGORITHM_READY@', flush=True); time.sleep(30)", "解题超时"),
        ("output-limit", "import os\nwhile True: os.write(1, b'x' * 8192)", "运行异常"),
        ("missing-answer", "print('no result')", "缺少"),
        ("crash", "raise RuntimeError('test')", "运行异常"),
    ]:
        worker.write_text(body + "\n")
        result = judge.evaluate([sys.executable, str(worker)], [])
        check(name, expected in result.get("error", ""))


def verify(root, language, env):
    problems = make_project(root, language)
    good = dict(java=JAVA_GOOD, cpp=CPP_GOOD, c=C_GOOD)[language]
    selected = source_path(root, language, 1)
    cases = problems[0]["cases"]
    selected.write_text(good)
    runner = build(root, language, env)
    syntax_all(root, language, problems, env)
    command(runner, root, env)
    check_report(root, len(cases), len(cases))
    if language == "java":
        partial = "if (nums[0] != 4) return new int[0];"
        anchor = 'System.out.print("debug without newline");'
    elif language == "cpp":
        partial = "if (nums[0] != 4) return {};"
        anchor = 'std::cout << "debug without newline";'
    else:
        partial = "if (nums[0] != 4) { *returnSize=0; return NULL; }"
        anchor = 'fputs("debug without newline", stdout);'
    selected.write_text(good.replace(anchor, anchor + "\n" + partial))
    runner = build(root, language, env)
    command(runner, root, env, expected=1)
    check_report(root, sum(case["input"][0][0] == 4 for case in cases), len(cases))
    selected.write_text(problems[0]["source"][language])
    runner = build(root, language, env)
    command(runner, root, env, expected=1)
    check_report(root, 0, len(cases))
    if language == "c":
        verify_judge(root, env)
    verify_adapters(root, language, problems, env)


def verify_adapters(root, language, problems, env):
    examples = {
        206: dict(java="ListNode prev=null; while(head!=null) {ListNode next=head.next;head.next=prev;prev=head;head=next;} return prev;",
                  cpp="ListNode* prev=nullptr; while(head) {auto next=head->next;head->next=prev;prev=head;head=next;} return prev;",
                  c="ListNode* prev=NULL; while(head) {ListNode* next=head->next;head->next=prev;prev=head;head=next;} return prev;"),
        283: dict(java="int n=0; for(int x:nums) if(x!=0) nums[n++]=x; while(n<nums.length) nums[n++]=0;",
                  cpp="int n=0; for(int x:nums) if(x) nums[n++]=x; while(n<(int)nums.size()) nums[n++]=0;",
                  c="int n=0;for(int i=0;i<numsSize;i++) if(nums[i]) nums[n++]=nums[i];while(n<numsSize) nums[n++]=0;"),
        104: dict(java="return depth(root); } private int depth(TreeNode n) {return n==null?0:1+Math.max(depth(n.left),depth(n.right));",
                  cpp="return depth(root); } int depth(TreeNode* n) {return n?1+max(depth(n->left),depth(n->right)):0;",
                  c="return root?1+(maxDepth(root->left)>maxDepth(root->right)?maxDepth(root->left):maxDepth(root->right)):0;"),
        142: dict(java="Set<ListNode> seen=Collections.newSetFromMap(new IdentityHashMap<>());while(head!=null && seen.add(head)) head=head.next; return head;",
                  cpp="unordered_set<ListNode*> seen; while(head && seen.insert(head).second) head=head->next; return head;",
                  c="ListNode* seen[1000];int size=0;while(head){for(int i=0;i<size;i++) if(seen[i]==head)return head;seen[size++]=head;head=head->next;}return NULL;"),
        160: dict(java="Set<ListNode> seen=Collections.newSetFromMap(new IdentityHashMap<>());for(;headA!=null;headA=headA.next) seen.add(headA);for(;headB!=null;headB=headB.next) if(seen.contains(headB)) return headB;return null;",
                  cpp="unordered_set<ListNode*> seen; for(;headA;headA=headA->next)seen.insert(headA);for(;headB;headB=headB->next)if(seen.count(headB))return headB;return nullptr;",
                  c="for(ListNode* a=headA;a;a=a->next)for(ListNode* b=headB;b;b=b->next)if(a==b)return a;return NULL;"),
        200: dict(java="int result=0;for(int r=0;r<grid.length;r++)for(int c=0;c<grid[r].length;c++)if(grid[r][c]=='1'){result++;fill(grid,r,c);}return result;} private void fill(char[][] g,int r,int c){if(r<0||r>=g.length||c<0||c>=g[r].length||g[r][c]!='1')return;g[r][c]='0';fill(g,r-1,c);fill(g,r+1,c);fill(g,r,c-1);fill(g,r,c+1);",
                  cpp="int result=0;for(int r=0;r<(int)grid.size();r++)for(int c=0;c<(int)grid[r].size();c++)if(grid[r][c]=='1'){result++;fill(grid,r,c);}return result;}void fill(vector<vector<char>>&g,int r,int c){if(r<0||r>=(int)g.size()||c<0||c>=(int)g[r].size()||g[r][c]!='1')return;g[r][c]='0';fill(g,r-1,c);fill(g,r+1,c);fill(g,r,c-1);fill(g,r,c+1);",
                  c="int count=0;int q[10000],n,m;for(int r=0;r<gridSize;r++)for(int c=0;c<gridColSize[r];c++)if(grid[r][c]=='1'){count++;n=0;m=0;q[m++]=r*100+c;grid[r][c]='0';while(n<m){int v=q[n++],y=v/100,x=v%100;int dy[]={1,-1,0,0},dx[]={0,0,1,-1};for(int k=0;k<4;k++){int a=y+dy[k],b=x+dx[k];if(a>=0&&a<gridSize&&b>=0&&b<gridColSize[a]&&grid[a][b]=='1'){grid[a][b]='0';q[m++]=a*100+b;}}}}return count;"),
    }
    examples.update({
        114: dict(java="flatten(root,null); } private TreeNode flatten(TreeNode n,TreeNode tail){if(n==null)return tail;n.right=flatten(n.left,flatten(n.right,tail));n.left=null;return n;",
                  cpp="flat(root,nullptr);}TreeNode* flat(TreeNode* n,TreeNode* tail){if(!n)return tail;n->right=flat(n->left,flat(n->right,tail));n->left=nullptr;return n;",
                  c="if(!root)return; flatten(root->left);flatten(root->right);TreeNode* right=root->right;if(root->left){root->right=root->left;root->left=NULL;TreeNode* tail=root->right;while(tail->right)tail=tail->right;tail->right=right;}"),
        236: dict(java="if(root==null||root==p||root==q)return root;TreeNode l=lowestCommonAncestor(root.left,p,q),r=lowestCommonAncestor(root.right,p,q);return l!=null&&r!=null?root:l!=null?l:r;",
                  cpp="if(!root||root==p||root==q)return root;auto l=lowestCommonAncestor(root->left,p,q),r=lowestCommonAncestor(root->right,p,q);return l&&r?root:l?l:r;",
                  c="if(!root||root==p||root==q)return root;TreeNode* l=lowestCommonAncestor(root->left,p,q);TreeNode* r=lowestCommonAncestor(root->right,p,q);return l&&r?root:l?l:r;"),
        138: dict(java="Map<Node,Node> map=new IdentityHashMap<>();for(Node n=head;n!=null;n=n.next)map.put(n,new Node(n.val));for(Node n=head;n!=null;n=n.next){map.get(n).next=map.get(n.next);map.get(n).random=map.get(n.random);}return map.get(head);",
                  cpp="unordered_map<Node*,Node*> m;for(auto n=head;n;n=n->next)m[n]=new Node(n->val);for(auto n=head;n;n=n->next){m[n]->next=m[n->next];m[n]->random=m[n->random];}return m[head];",
                  c="Node* orig[1000];Node* copy[1000];int size=0;for(Node* n=head;n;n=n->next){orig[size]=n;copy[size]=calloc(1,sizeof(Node));copy[size++]->val=n->val;}for(int i=0;i<size;i++){if(i+1<size)copy[i]->next=copy[i+1];for(int j=0;j<size;j++)if(orig[i]->random==orig[j])copy[i]->random=copy[j];}return size?copy[0]:NULL;"),
        118: dict(java="List<List<Integer>> rows=new ArrayList<>();for(int i=0;i<numRows;i++){List<Integer> r=new ArrayList<>();for(int j=0;j<=i;j++)r.add(j==0||j==i?1:rows.get(i-1).get(j-1)+rows.get(i-1).get(j));rows.add(r);}return rows;",
                  cpp="vector<vector<int>> rows;for(int i=0;i<numRows;i++){vector<int> r(i+1,1);for(int j=1;j<i;j++)r[j]=rows[i-1][j-1]+rows[i-1][j];rows.push_back(r);}return rows;",
                  c="*returnSize=numRows;*returnColumnSizes=malloc(numRows*sizeof(int));int** rows=malloc(numRows*sizeof(int*));for(int i=0;i<numRows;i++){(*returnColumnSizes)[i]=i+1;rows[i]=malloc((i+1)*sizeof(int));for(int j=0;j<=i;j++)rows[i][j]=(j==0||j==i)?1:rows[i-1][j-1]+rows[i-1][j];}return rows;"),
    })
    designs = {
        'java': 'package challenges.p0155; import java.util.*; class MinStack { ArrayList<Integer> a=new ArrayList<>(); public MinStack(){} public void push(int val){a.add(val);}public void pop(){a.remove(a.size()-1);}public int top(){return a.get(a.size()-1);}public int getMin(){return Collections.min(a);} }',
        'cpp': '#include "types.hpp"\nclass MinStack {vector<int>a;public:MinStack(){}void push(int val){a.push_back(val);}void pop(){a.pop_back();}int top(){return a.back();}int getMin(){return *min_element(a.begin(),a.end());}};',
        'c': '#include "types.h"\ntypedef struct MinStack{int a[1000];int n;}MinStack;MinStack* minStackCreate(void){return calloc(1,sizeof(MinStack));}void minStackPush(MinStack* o,int val){o->a[o->n++]=val;}void minStackPop(MinStack* o){o->n--;}int minStackTop(MinStack* o){return o->a[o->n-1];}int minStackGetMin(MinStack* o){int v=INT_MAX;for(int i=0;i<o->n;i++)if(o->a[i]<v)v=o->a[i];return v;}void minStackFree(MinStack* o){free(o);}',
    }
    examples[155] = None
    # Representative typed calls exercise arrays, trees, pointer identity and char grids.
    for number,bodies in examples.items():
        problem=next(p for p in problems if p["id"]==number)
        source=source_path(root,language,number)
        stub=problem["source"][language]
        placeholder={'java':'throw new UnsupportedOperationException("请完成本题");','cpp':'throw std::logic_error("请完成本题");','c':'abort();'}[language]
        source.write_text(designs[language] if number==155 else stub.replace(placeholder,bodies[language],1))
        selected=f"p{number:04d}"
        selected_env=dict(env,IDE_PRACTICE_ID=selected)
        runner=build(root,language,selected_env)
        command(runner,root,selected_env)
        report=json.loads((root/f".practice/results/{selected}.json").read_text())
        check(f"{language}: typed API {number}",report["passed"]==len(problem["cases"]))


def main():
    if platform.system() != "Linux":
        raise SystemExit("Algorithm template programs must be compiled and verified on the remote Linux builder.")
    parser = argparse.ArgumentParser()
    parser.add_argument("--report", type=Path, required=True)
    parser.add_argument("--work", type=Path)
    args = parser.parse_args()
    env = dict(os.environ, IDE_PRACTICE_ID="p0001")
    if "JAVA_HOME" not in env:
        env["JAVA_HOME"] = str(Path(shutil.which("javac")).resolve().parents[1])
    with tempfile.TemporaryDirectory(prefix="algorithm-verify-", dir=args.work.resolve() if args.work else None) as temporary:
        for language in ("java", "c", "cpp"):
            verify(Path(temporary) / language, language, env)
    args.report.write_text(json.dumps(dict(status="passed", checks=len(CHECKS), labels=CHECKS), ensure_ascii=False, indent=2) + "\n")


if __name__ == "__main__":
    main()
