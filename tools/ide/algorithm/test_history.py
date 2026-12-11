#!/usr/bin/env python3
"""Receipt/judge integration without compiling any standalone language component."""
import importlib.util
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

REPO = Path(__file__).resolve().parents[3]
PRACTICE = REPO / 'termux-ui/src/main/assets/ide/algorithm/common/practice'
spec = importlib.util.spec_from_file_location('practice_history', PRACTICE / 'history.py')
history = importlib.util.module_from_spec(spec)
spec.loader.exec_module(history)


class HistoryTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        (self.root / '.practice').mkdir()
        (self.root / '.practice/active').write_text('p0001\n')
        (self.root / '.termux-ide-algorithm.json').write_text('{"version":2,"language":"java"}')

    def report(self, accepted=False):
        return dict(problem=1, language='java', timestamp=10, passed=2 if accepted else 1,
                    total=2, status='accepted' if accepted else 'failed')

    def receipts(self):
        return [json.loads(path.read_text()) for path in (self.root / '.practice/history/p0001').glob('*.json')]

    def invoke(self, *command):
        env = dict(os.environ)
        env.pop('IDE_PRACTICE_ATTEMPT', None)
        return subprocess.run([sys.executable, '-B', str(PRACTICE / 'history.py'), *command],
                              cwd=self.root, env=env, capture_output=True, text=True, timeout=15)

    def test_receipt_is_atomic_and_idempotent(self):
        history.record(self.root, self.report(), 'a' * 32)
        history.record(self.root, self.report(), 'a' * 32)
        history.record(self.root, self.report(True), 'b' * 32)
        self.assertEqual(2, len(self.receipts()))
        self.assertTrue(all(value['version'] == 1 for value in self.receipts()))
        self.assertEqual([], list((self.root / '.practice/history/p0001').glob('.*')))
        with self.assertRaises(ValueError):
            history.record(self.root, dict(self.report(), total=0), 'c' * 32)

    def test_old_recipe_is_recorded_without_modifying_it(self):
        legacy = self.root / 'old-judge.py'
        legacy.write_text("import json,os\nfrom pathlib import Path\np=Path('.practice/results');p.mkdir(exist_ok=True)\n"
                          f"(p/'new').write_text(json.dumps({self.report(True)!r}))\n"
                          "os.replace(p/'new',p/'p0001.json')\n")
        original = legacy.read_bytes()
        for _ in range(2):
            result = self.invoke(sys.executable, str(legacy))
            self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(2, len(self.receipts()))
        self.assertEqual(original, legacy.read_bytes())

    def test_failed_launch_does_not_recount_stale_result(self):
        folder = self.root / '.practice/results'; folder.mkdir()
        (folder / 'p0001.json').write_text(json.dumps(self.report(True)))
        for _ in range(2):
            result = self.invoke(sys.executable, '-c', 'raise SyntaxError("not a judgement")')
            self.assertNotEqual(0, result.returncode)
        receipts = self.receipts()
        self.assertEqual(1, len(receipts))
        self.assertTrue(receipts[0]['imported'])
        self.assertEqual('accepted', receipts[0]['status'])

    def test_new_judge_and_wrapper_count_completed_runs_once(self):
        folder = self.root / 'practice'; folder.mkdir()
        for name in ('judge.py', 'history.py'):
            shutil.copy2(PRACTICE / name, folder / name)
        (folder / 'problems.json').write_text(json.dumps([dict(id=1, title='Double', cases=[
            dict(input=[2], output=4), dict(input=[3], output=6)])]))
        for factor in (0, 2, 2):
            program = ('import json,sys;print("@ALGORITHM_READY@",flush=True);'
                       f'print("@ALGORITHM_RESULT@"+json.dumps(json.load(sys.stdin)[0]*{factor}))')
            result = self.invoke(sys.executable, str(folder / 'judge.py'), sys.executable, '-c', program)
            self.assertEqual(1 if factor == 0 else 0, result.returncode, result.stdout + result.stderr)
        receipts = sorted(self.receipts(), key=lambda r: r['finishedNs'])
        self.assertEqual(['failed', 'accepted', 'accepted'], [r['status'] for r in receipts])
        self.assertTrue(all(not r['imported'] for r in receipts))
        self.assertEqual(3, len({r['attempt'] for r in receipts}))


if __name__ == '__main__':
    unittest.main()
