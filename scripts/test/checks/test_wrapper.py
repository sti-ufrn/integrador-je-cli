"""Contratos dos pontos de entrada, sem Maven, Docker ou JE reais."""
import json
import os
from pathlib import Path
import shutil
import signal
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]


class WrapperTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix='integrador com espacos ')
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.target = self.root / 'integrador-je-cli/target'
        self.target.mkdir(parents=True)
        self.java_home = self.root / 'jdk'
        (self.java_home / 'bin').mkdir(parents=True)
        java = self.java_home / 'bin/java'
        java.write_text('#!/usr/bin/env python3\nimport json, os, sys, time\n'
                        'if sys.argv[1:] == ["-version"]:\n'
                        ' print(\'openjdk version "%s"\' % os.getenv("TEST_JAVA", "25.0.1"), file=sys.stderr)\n'
                        ' sys.exit(0)\n'
                        'if "wait" in sys.argv:\n'
                        ' print("ready", flush=True)\n time.sleep(30)\n'
                        'else:\n print(json.dumps({"args":sys.argv[1:], "cwd":os.getcwd()}))\n'
                        'sys.exit(int(os.environ.get("TEST_EXIT", "0")))\n')
        java.chmod(0o755)
        self.env = dict(os.environ, JAVA_HOME=str(self.java_home))

    def copy_script(self, name):
        source = ROOT / name
        self.assertTrue(source.is_file(), f'Ponto de entrada ausente: {name}')
        destination = self.root / name
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, destination)
        return destination

    def run_wrapper(self, *args):
        script = self.copy_script('integrador-je')
        return subprocess.run([str(script), *args], cwd='/', env=self.env,
                              capture_output=True, text=True, timeout=10)

    def test_missing_build_gives_action_without_building(self):
        result = self.run_wrapper('--help')
        self.assertEqual(2, result.returncode)
        self.assertEqual('', result.stdout)
        self.assertIn('./scripts/build/package.sh', result.stderr)

    def test_ambiguous_build_is_rejected(self):
        for version in ('0.1', '0.2'):
            (self.target / f'integrador-je-cli-{version}.jar').touch()
        result = self.run_wrapper('--help')
        self.assertEqual(2, result.returncode)
        self.assertIn('./scripts/build/package.sh', result.stderr)

    def test_bundle_uses_java_from_path_and_refuses_a_mixed_installation(self):
        jar = self.root / 'integrador-je-cli.jar'
        jar.touch()
        self.env.pop('JAVA_HOME')
        self.env['PATH'] = str(self.java_home / 'bin') + os.pathsep + self.env['PATH']
        result = self.run_wrapper('--version')
        self.assertEqual(result.returncode, 0)
        self.assertEqual(result.stderr, '')
        self.assertEqual(json.loads(result.stdout)['args'], ['-jar', str(jar), '--version'])
        (self.target / 'integrador-je-cli-0.1.jar').touch()
        self.assertEqual(self.run_wrapper('--version').returncode, 2)

    def test_embedded_java_precedes_an_invalid_java_home(self):
        (self.root / 'integrador-je-cli.jar').touch()
        shutil.copytree(self.java_home, self.root / 'jre-25')
        self.env['JAVA_HOME'] = str(self.root / 'missing')
        self.assertEqual(self.run_wrapper('--version').returncode, 0)

    def test_incompatible_or_missing_java_home_explains_how_to_install_java(self):
        (self.root / 'integrador-je-cli.jar').touch()
        self.env['PATH'] = str(self.java_home / 'bin') + os.pathsep + self.env['PATH']
        self.env['TEST_JAVA'] = '21.0.4'
        result = self.run_wrapper('--about')
        self.assertEqual(result.returncode, 4)
        self.assertEqual(result.stdout, '')
        self.assertIn('21', result.stderr)
        self.env['JAVA_HOME'] = str(self.root / 'missing')
        result = self.run_wrapper('--about')
        self.assertEqual(result.returncode, 4)
        self.assertIn('Instale o Java 25 LTS', result.stderr)
        self.assertIn('JAVA_HOME', result.stderr)

    def test_json_spaces_root_env_and_exit_are_preserved(self):
        jar = self.target / 'integrador-je-cli-0.1.jar'
        jar.touch()
        (self.target / 'integrador-je-cli-0.1-sources.jar').touch()
        (self.root / '.env').write_text('TEST=$(touch should-not-exist)\n')
        self.env['TEST_EXIT'] = '5'
        result = self.run_wrapper('report', '--run-id', 'com espaços', '--format', 'json')
        self.assertEqual(5, result.returncode)
        data = json.loads(result.stdout)
        self.assertEqual(['-jar', str(jar), 'report', '--run-id', 'com espaços', '--format', 'json'], data['args'])
        self.assertEqual(str(self.root.resolve()), data['cwd'])
        self.assertIn(jar.name, result.stderr)
        self.assertFalse((self.root / 'should-not-exist').exists())

    def test_signal_reaches_process(self):
        (self.target / 'integrador-je-cli-0.1.jar').touch()
        script = self.copy_script('integrador-je')
        with subprocess.Popen([str(script), 'wait'], env=self.env, stdout=subprocess.PIPE,
                              stderr=subprocess.PIPE, text=True) as process:
            self.assertEqual('ready', process.stdout.readline().strip())
            process.send_signal(signal.SIGTERM)
            process.communicate(timeout=5)
            self.assertEqual(-signal.SIGTERM, process.returncode)

    def test_build_runs_clean_package_from_root(self):
        script = self.copy_script('scripts/build/package.sh')
        mvnw = self.root / 'mvnw'
        shutil.copy2(self.java_home / 'bin/java', mvnw)
        result = subprocess.run([str(script)], cwd='/', env=self.env,
                                capture_output=True, text=True, timeout=10)
        self.assertEqual(0, result.returncode)
        self.assertEqual({'args': ['clean', 'package'], 'cwd': str(self.root.resolve())}, json.loads(result.stdout))


if __name__ == '__main__':
    unittest.main()
