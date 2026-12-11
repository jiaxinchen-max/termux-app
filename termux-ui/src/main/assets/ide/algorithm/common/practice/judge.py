#!/usr/bin/env python3
"""Project-local JSON judge. Each case owns a bounded process group and output file."""
import collections
import json
import math
import os
from pathlib import Path
import resource
import signal
import subprocess
import sys
import tempfile
import time

ROOT = Path.cwd()
RESULT_PREFIX = "@ALGORITHM_RESULT@"
READY_MARKER = b"@ALGORITHM_READY@\n"
STARTUP_SECONDS = 30
CASE_SECONDS = 4


def canonical(value):
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":"))


def tree_info(values):
    if not isinstance(values, list) or not values:
        return [], True
    if values[0] is None:
        return [], len(values) == 1
    nodes = [[values[0], None, None]]
    queue = collections.deque([0])
    offset = 1
    while queue and offset < len(values):
        parent = queue.popleft()
        for side in (1, 2):
            if offset >= len(values):
                break
            value = values[offset]
            offset += 1
            if value is not None:
                if not isinstance(value, (int, float)) or isinstance(value, bool):
                    return [], False
                nodes[parent][side] = len(nodes)
                queue.append(len(nodes))
                nodes.append([value, None, None])
    if any(value is not None for value in values[offset:]):
        return [], False

    def inspect(index):
        if index is None:
            return [], 0, True
        value, left, right = nodes[index]
        before, left_height, left_ok = inspect(left)
        after, right_height, right_ok = inspect(right)
        return (before + [value] + after, max(left_height, right_height) + 1,
                left_ok and right_ok and abs(left_height - right_height) <= 1)

    sequence, _, balanced = inspect(0)
    return sequence, balanced


def equal(actual, expected):
    if type(actual) is bool or type(expected) is bool:
        return type(actual) is type(expected) and actual == expected
    if isinstance(actual, (int, float)) and isinstance(expected, (int, float)):
        return math.isfinite(actual) and math.isclose(actual, expected, rel_tol=1e-7, abs_tol=1e-7)
    if isinstance(actual, list) and isinstance(expected, list):
        return len(actual) == len(expected) and all(equal(a, b) for a, b in zip(actual, expected))
    if isinstance(actual, dict) and isinstance(expected, dict):
        return actual.keys() == expected.keys() and all(equal(actual[key], expected[key]) for key in actual)
    return type(actual) is type(expected) and actual == expected


def matches(problem, arguments, actual, expected):
    policy = problem.get("compare", "exact")
    if policy == "two-sum":
        if not isinstance(actual, list) or len(actual) != 2 or any(type(i) is not int for i in actual):
            return False
        left, right = actual
        nums, target = arguments
        return left != right and 0 <= left < len(nums) and 0 <= right < len(nums) and nums[left] + nums[right] == target
    if policy == "palindrome":
        return isinstance(actual, str) and actual in arguments[0] and actual == actual[::-1] and len(actual) == len(expected)
    if policy == "balanced-bst":
        sequence, balanced = tree_info(actual)
        return isinstance(actual, list) and balanced and sequence == arguments[0]
    if policy in ("unordered", "rows", "combinations", "groups"):
        if not isinstance(actual, list):
            return False
        if policy in ("combinations", "groups"):
            if any(not isinstance(row, list) for row in actual):
                return False
            actual = [sorted(row, key=canonical) for row in actual]
            expected = [sorted(row, key=canonical) for row in expected]
        return sorted(map(canonical, actual)) == sorted(map(canonical, expected))
    return equal(actual, expected)


def limits():
    resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
    resource.setrlimit(resource.RLIMIT_FSIZE, (65536, 65536))
    resource.setrlimit(resource.RLIMIT_CPU, (math.ceil(STARTUP_SECONDS + CASE_SECONDS), math.ceil(STARTUP_SECONDS + CASE_SECONDS) + 1))


def evaluate(command, arguments):
    started = time.monotonic()
    with tempfile.TemporaryFile() as output, tempfile.TemporaryFile() as case_input:
        case_input.write(canonical(arguments).encode("utf-8"))
        case_input.seek(0)
        process = subprocess.Popen(command + ["--case"], stdout=output,
                                   stderr=subprocess.STDOUT, stdin=case_input,
                                   start_new_session=True, preexec_fn=limits)
        timeout = False
        memory_exceeded = False
        execution_started = None
        deadline = started + STARTUP_SECONDS
        try:
            while process.poll() is None:
                if execution_started is None and READY_MARKER in os.pread(output.fileno(), 65536, 0):
                    execution_started = time.monotonic()
                    deadline = execution_started + CASE_SECONDS
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    timeout = True
                    break
                try:
                    process.wait(timeout=min(remaining, 0.05))
                except subprocess.TimeoutExpired:
                    try:
                        status = Path(f"/proc/{process.pid}/status").read_text()
                        rss = next((line.split()[1] for line in status.splitlines() if line.startswith("VmRSS:")), "0")
                        if int(rss) > 256 * 1024:
                            memory_exceeded = True
                            break
                    except (OSError, ValueError):
                        pass
        finally:
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            process.wait()
        output.seek(0)
        captured = output.read(65536).decode("utf-8", errors="replace")
    duration = round((time.monotonic() - started) * 1000)
    if timeout:
        message = f"解题超时（{CASE_SECONDS} 秒）" if execution_started is not None else f"运行环境启动超时（{STARTUP_SECONDS} 秒）"
        return dict(error=message, milliseconds=duration)
    if memory_exceeded:
        return dict(error="内存超限（256 MiB）", milliseconds=duration)
    if process.returncode:
        return dict(error=f"运行异常，退出码 {process.returncode}", detail=captured[-4000:], milliseconds=duration)
    markers = [line[len(RESULT_PREFIX):] for line in captured.splitlines() if line.startswith(RESULT_PREFIX)]
    if len(markers) != 1:
        return dict(error="缺少唯一的 JSON 返回值", detail=captured[-4000:], milliseconds=duration)
    try:
        return dict(actual=json.loads(markers[0]), milliseconds=duration)
    except (ValueError, RecursionError):
        return dict(error="返回值不是有效 JSON", detail=markers[0][:4000], milliseconds=duration)


def run(command):
    from history import record, seed_legacy
    marker = json.loads((ROOT / ".termux-ide-algorithm.json").read_text())
    problems = json.loads((ROOT / "practice/problems.json").read_text())
    selected = os.environ.get("IDE_PRACTICE_ID")
    if not selected:
        active = ROOT / ".practice/active"
        selected = active.read_text().strip() if active.is_file() else None
    problem = next((item for item in problems if f'p{item["id"]:04d}' == selected), None)
    if problem is None:
        if selected:
            print(f"未找到当前挑战 {selected}，请重新选择题目。", file=sys.stderr)
            return 2
        print("请在 problems 中长按一道题，选择「开始挑战」，完成代码后点 Run。")
        return 0
    seed_legacy(ROOT, selected)
    os.environ["IDE_PRACTICE_ID"] = selected
    print(f'\n{problem["id"]}. {problem["title"]} · {marker["language"]}', flush=True)
    results = []
    for index, case in enumerate(problem["cases"], 1):
        result = evaluate(command, case["input"])
        try:
            result["passed"] = "actual" in result and matches(problem, case["input"], result["actual"], case["output"])
        except (TypeError, ValueError, IndexError, RecursionError, OverflowError):
            result["passed"] = False
        result.update(input=case["input"], expected=case["output"])
        results.append(result)
        print(f'[{index}/{len(problem["cases"])}] {"通过" if result["passed"] else "失败"}'
              f' · {result["milliseconds"]} ms', flush=True)
        if not result["passed"]:
            print("  输入  " + canonical(case["input"]))
            print("  期望  " + canonical(case["output"]))
            print("  实际  " + (canonical(result["actual"]) if "actual" in result else result["error"]))
            if result.get("detail"):
                print("  输出  " + result["detail"][:2000])
    passed = sum(case["passed"] for case in results)
    total = len(results)
    rate = round(100 * passed / total, 2) if total else 0
    report = dict(problem=problem["id"], language=marker["language"], timestamp=int(time.time()), passed=passed, total=total,
                  passRate=rate, status="accepted" if total and passed == total else "failed", cases=results)
    record(ROOT, report)
    folder = ROOT / ".practice/results"
    folder.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile("w", dir=folder, delete=False, encoding="utf-8") as stream:
        temporary = Path(stream.name)
        json.dump(report, stream, ensure_ascii=False, indent=2)
    temporary.replace(folder / (selected + ".json"))
    print(f'\n{"全部通过" if total and passed == total else "未全部通过"} · {passed}/{total} · 通过率 {rate:.2f}%')
    print(f'结果已保存到 .practice/results/{selected}.json', flush=True)
    return 0 if total and passed == total else 1


if __name__ == "__main__":
    try:
        sys.exit(run(sys.argv[1:]))
    except (OSError, ValueError, KeyError) as error:
        print(f"判题配置错误：{error}", file=sys.stderr)
        sys.exit(2)
