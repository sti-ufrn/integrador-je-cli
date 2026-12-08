"""Contrato do comando de homologação, com banco e CLI substituídos por processos locais."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]


class HomologationTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        tests = self.root / 'scripts/test'
        (tests / 'support').mkdir(parents=True)
        self.command = tests / 'homologation.sh'
        shutil.copy2(ROOT / 'scripts/test/homologation.sh', self.command)
        policy = Path('integrador-je-application/src/main/resources/br/ufrn/sti/je/application/model/MecOrigins.properties')
        (self.root / policy).parent.mkdir(parents=True)
        shutil.copy2(ROOT / policy, self.root / policy)
        db = tests / 'support/compose-db.sh'
        db.write_text('#!/bin/sh\necho "$@" >> db.log\necho 12345\n')
        db.chmod(0o755)
        cli = self.root / 'integrador-je'
        cli.write_text('''#!/usr/bin/env python3
import json, os, sys
from pathlib import Path
with open("cli.log", "a") as stream:
    print(json.dumps([sys.argv[1:], os.getenv("integrator.source.jdbc-url"),
                      os.getenv("integrator.state-directory"), os.getenv("integrator.destination.base-url")]), file=stream)
if "--dry-run" in sys.argv:
    print(Path("preview.json").read_text())
elif "run" in sys.argv:
    sys.exit(int(os.environ.get("TEST_RESULT", "0")))
''')
        cli.chmod(0o755)
        self.preview = {
            'identity': {'environment': 'homologation', 'target': 'https://hmg-jornadadoestudante.mec.gov.br'},
            'batches': [{'endpoint': endpoint, 'count': count}
                        for endpoint in ('STUDENTS', 'ENROLLMENTS') for count in (100, 5)]
        }

    def invoke(self, engine, result='0'):
        (self.root / 'preview.json').write_text(json.dumps(self.preview))
        return subprocess.run([str(self.command), engine], env=dict(os.environ, TEST_RESULT=result),
                              capture_output=True, text=True, timeout=10)

    def calls(self):
        return [json.loads(line) for line in (self.root / 'cli.log').read_text().splitlines()]

    def assert_cleaned(self, engine):
        start, stop = [line.split() for line in (self.root / 'db.log').read_text().splitlines()]
        self.assertEqual(['start-fixture', start[1], engine], start)
        self.assertEqual(['stop', start[1], engine], stop)
        self.assertRegex(start[1], r'^je-it-[0-9a-f]{32}$')

    def test_postgresql_sends_once_and_preserves_cli_result(self):
        self.assertEqual(5, self.invoke('postgresql', '5').returncode)
        _, preview, send = self.calls()
        self.assertEqual(['run', '--verbose'], send[0])
        self.assertEqual('jdbc:postgresql://127.0.0.1:12345/fixture', send[1])
        self.assertEqual(self.root.resolve() / '.state/test-homologation/postgresql', Path(send[2]).resolve())
        self.assertFalse(Path(preview[2]).exists())
        self.assert_cleaned('postgresql')

    def test_mariadb_uses_its_own_source_and_state(self):
        self.preview['identity']['target'] += ':443'
        self.assertEqual(0, self.invoke('mariadb').returncode)
        _, _, send = self.calls()
        self.assertEqual('jdbc:mariadb://127.0.0.1:12345/fixture?sslMode=disable', send[1])
        self.assertEqual(self.root.resolve() / '.state/test-homologation/mariadb', Path(send[2]).resolve())
        self.assertEqual(self.preview['identity']['target'], send[3])
        self.assert_cleaned('mariadb')

    def test_wrong_target_cancels_before_send(self):
        self.preview['identity']['target'] = 'https://example.test'
        self.assertNotEqual(0, self.invoke('mariadb').returncode)
        self.assertEqual(2, len(self.calls()))
        self.assert_cleaned('mariadb')

    def test_production_label_cancels_before_send_even_for_official_host(self):
        self.preview['identity']['environment'] = 'production'
        self.assertNotEqual(0, self.invoke('postgresql').returncode)
        self.assertEqual(2, len(self.calls()))
        self.assert_cleaned('postgresql')

    def test_incomplete_fixture_cancels_before_send(self):
        self.preview['batches'].pop()
        self.assertNotEqual(0, self.invoke('postgresql').returncode)
        self.assertEqual(2, len(self.calls()))
        self.assert_cleaned('postgresql')

    def test_requires_explicit_database(self):
        self.assertEqual(2, self.invoke('all').returncode)
        self.assertFalse((self.root / 'db.log').exists())
