"""Exercise the real shared shell rendezvous, without an Android game or timing sleeps."""
from pathlib import Path
import os
import shlex
import subprocess
import tempfile
import unittest


HELPER = Path(__file__).resolve().parents[2] / 'main/assets/local-games/controller_runtime.sh'


class ControllerReadinessTest(unittest.TestCase):
    def start(self, root, env=None):
        spec, cancel, spawned = (root / name for name in ('task.launchspec', 'cancel', 'spawned'))
        script = '. ' + shlex.quote(str(HELPER)) + '\n'
        script += 'games_controller_wait_ready "$1" launch-1 "$2" || exit $?\n'
        script += 'touch "$3"\n'
        return subprocess.Popen(['sh', '-c', script, 'probe', str(spec), str(cancel), str(spawned)], env=env)

    def test_only_exact_task_readiness_releases_wait(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            ready = root / 'task.launchspec.controller-ready'
            ready.write_text('another-launch\n')
            proc = self.start(root)
            try:
                # Observe a blocked process before publishing the matching task, not elapsed startup time.
                with self.assertRaises(subprocess.TimeoutExpired):
                    proc.wait(timeout=0.2)
                self.assertFalse((root / 'spawned').exists())
                ready.write_text('launch-1\n')
                self.assertEqual(0, proc.wait(timeout=3))
                self.assertTrue((root / 'spawned').exists())
            finally:
                if proc.poll() is None:
                    proc.kill()
                proc.wait()

    def test_cancellation_stops_wait_without_spawning_game(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / 'cancel').touch()
            proc = self.start(root)
            self.assertEqual(2, proc.wait(timeout=3))
            self.assertFalse((root / 'spawned').exists())

    def test_timeout_is_bounded_and_does_not_spawn_game(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            date = root / 'date'
            # Advance the deadline clock deterministically, without waiting thirty seconds.
            date.write_text('#!/bin/sh\nif [ -f "$PROBE_CLOCK" ]; then echo 31; else touch "$PROBE_CLOCK"; echo 0; fi\n')
            date.chmod(0o700)
            env = dict(os.environ, PATH=str(root)+os.pathsep+os.environ['PATH'], PROBE_CLOCK=str(root/'clock'))
            proc = self.start(root, env)
            self.assertEqual(1,proc.wait(timeout=3))
            self.assertFalse((root/'spawned').exists())


if __name__ == '__main__':
    unittest.main()
