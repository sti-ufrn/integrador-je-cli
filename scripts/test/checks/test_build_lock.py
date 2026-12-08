"""Concorrência e propagação da exclusão mútua do build."""
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]


class BuildLockTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix='je-lock-test-')
        self.addCleanup(self.temporary.cleanup)
        root = Path(self.temporary.name)
        self.script = root / 'scripts/quality/build_lock.py'
        self.script.parent.mkdir(parents=True)
        shutil.copy2(ROOT / 'scripts/quality/build_lock.py', self.script)
        self.env = dict(os.environ)
        self.env.pop('INTEGRADOR_JE_BUILD_LOCK_FD', None)
        self.env.pop('INTEGRADOR_JE_MAVEN_GUARD_PID', None)

    def command(self, *args):
        return [sys.executable, str(self.script), '--', *args]

    def test_concurrent_command_is_rejected_and_lock_releases(self):
        holder = subprocess.Popen(
            self.command(sys.executable, '-u', '-c', 'import sys; print("pronto"); sys.stdin.read()'),
            env=self.env, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
        try:
            self.assertEqual('pronto', holder.stdout.readline().strip())
            contender = subprocess.run(self.command(sys.executable, '-c', 'raise SystemExit(42)'),
                                       env=self.env, capture_output=True, text=True, timeout=5)
            self.assertEqual(75, contender.returncode)
            self.assertIn('Outro build ou gate', contender.stderr)
        finally:
            holder.communicate(input='', timeout=5)
        after = subprocess.run(self.command(sys.executable, '-c', 'raise SystemExit(42)'),
                               env=self.env, capture_output=True, text=True, timeout=5)
        self.assertEqual(42, after.returncode)

    def test_nested_command_reuses_lock_and_preserves_exit_code(self):
        command = self.command(sys.executable, str(self.script), '--',
                               sys.executable, '-c', 'raise SystemExit(37)')
        result = subprocess.run(command, env=self.env, capture_output=True, text=True, timeout=5)
        self.assertEqual(37, result.returncode, result.stderr)

    def test_signal_termination_releases_lock(self):
        holder = subprocess.Popen(
            self.command(sys.executable, '-u', '-c', 'import time; print("pronto"); time.sleep(30)'),
            env=self.env, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
        try:
            self.assertEqual('pronto', holder.stdout.readline().strip())
            holder.terminate()
            holder.communicate(timeout=5)
            result = subprocess.run(self.command(sys.executable, '-c', 'pass'),
                                    env=self.env, capture_output=True, text=True, timeout=5)
            self.assertEqual(0, result.returncode, result.stderr)
        finally:
            if holder.poll() is None:
                holder.kill()
                holder.communicate()

    def test_descendant_keeps_lock_after_parent_exits(self):
        child = 'import sys; print("pronto", flush=True); sys.stdin.read()'
        parent = ('import os, subprocess, sys; '
                  'subprocess.Popen([sys.executable, "-u", "-c", sys.argv[1]], '
                  'pass_fds=(int(os.environ["INTEGRADOR_JE_BUILD_LOCK_FD"]),))')
        holder = subprocess.Popen(self.command(sys.executable, '-c', parent, child),
                                  env=self.env, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                  stderr=subprocess.PIPE, text=True)
        try:
            self.assertEqual('pronto', holder.stdout.readline().strip())
            self.assertEqual(0, holder.wait(timeout=5))
            result = subprocess.run(self.command(sys.executable, '-c', 'pass'),
                                    env=self.env, capture_output=True, text=True, timeout=5)
            self.assertEqual(75, result.returncode)
        finally:
            holder.stdin.close()
            holder.stdout.read()
            holder.stdout.close()
            holder.stderr.close()
        result = subprocess.run(self.command(sys.executable, '-c', 'pass'),
                                env=self.env, capture_output=True, text=True, timeout=5)
        self.assertEqual(0, result.returncode, result.stderr)


if __name__ == '__main__':
    unittest.main()
