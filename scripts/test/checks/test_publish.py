"""Exercita a publicação com Git e GitHub simulados, sem acessar a rede."""
import hashlib
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / 'scripts'))
import publish

TAG = 'v1.0.0'
COMMIT = 'a' * 40
ARCHIVE = 'integrador-je-cli-1.0.0.zip'


class PublicationTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.readme = self.root / 'README.md'
        self.readme.write_text((ROOT / 'README.md').read_text(encoding='utf-8'), encoding='utf-8')
        self.pom = self.root / 'pom.xml'
        self.pom.write_text(f'<project><version>1.0.0</version><scm><url>{publish.URL}</url></scm></project>')
        self.release = None
        self.remote_commit = COMMIT
        self.dirty = ''
        self.interrupt = False
        self.corrupt = False
        self.files = {}
        self.payload = b'pacote do ensaio'
        self.mock(publish, 'ROOT', self.root)
        self.mock(publish.build_lock, 'LOCK', self.root / 'build.lock')
        self.mock(sys, 'stdout', io.StringIO())
        self.commands = self.mock(publish, 'output', side_effect=self.command)
        self.build = self.mock(subprocess, 'run', side_effect=self.generate)
        publish.main(['--prepare'])
        self.commands.assert_not_called()

    def mock(self, *args, **kwargs):
        replacement = patch.object(*args, **kwargs)
        self.addCleanup(replacement.stop)
        return replacement.start()

    def generate(self, args, **kwargs):
        self.assertEqual(args, ['./scripts/test/release.sh'])
        directory = self.root / 'target'
        directory.mkdir()
        (directory / ARCHIVE).write_bytes(self.payload)
        digest = hashlib.sha256(self.payload).hexdigest()
        (directory / (ARCHIVE + '.sha256')).write_text(f'{digest}  {ARCHIVE}\n')

    def command(self, *args):
        if args[:2] == ('git', 'rev-parse'):
            return COMMIT
        if args[:2] == ('git', 'status'):
            return self.dirty
        if args[:2] == ('git', 'ls-remote'):
            return (f'{COMMIT} refs/heads/main\n{"b" * 40} refs/tags/{TAG}\n'
                    f'{self.remote_commit} refs/tags/{TAG}^{{}}')
        if args[:3] == ('gh', 'release', 'create'):
            self.assertIn('--verify-tag', args)
            self.assertIn('--draft', args)
            self.assertIsNone(self.release)
            self.release = dict(id=123, draft=True, prerelease=False, tag_name=TAG,
                                body=args[args.index('--notes') + 1], assets=[], html_url='local')
            return ''
        if args[:3] == ('gh', 'release', 'upload'):
            self.assertTrue(self.release['draft'])
            path = Path(args[-1])
            if self.interrupt and path.suffix == '.sha256':
                raise subprocess.CalledProcessError(1, args)
            self.assertNotIn(path.name, self.files)
            self.files[path.name] = path.read_bytes()
            digest = hashlib.sha256(self.files[path.name]).hexdigest()
            self.release['assets'].append(dict(name=path.name, state='uploaded',
                                               digest=None if self.corrupt else 'sha256:' + digest))
            return ''
        if args[:4] == ('gh', 'api', '--hostname', 'github.com'):
            if '--paginate' in args:
                return json.dumps([[], [self.release]] if self.release else [[]])
            self.assertEqual(args[4], publish.RELEASES + '/123')
            if 'PATCH' in args:
                self.assertEqual(args[-1], 'draft=false')
                self.assertEqual(set(self.files), {ARCHIVE, ARCHIVE + '.sha256'})
                self.release['draft'] = False
            return json.dumps(self.release)
        self.fail(f'Comando inesperado: {args}')

    def test_resume_uses_identical_bytes_after_an_interrupted_upload(self):
        self.assertIn(publish.download_links(TAG, ARCHIVE), self.readme.read_text(encoding='utf-8'))
        self.interrupt = True
        with self.assertRaises(subprocess.CalledProcessError):
            publish.main([TAG])
        self.assertTrue(self.release['draft'])
        (self.root / 'target' / ARCHIVE).write_bytes(b'outro build')
        self.interrupt = False
        publish.main([TAG])
        self.assertFalse(self.release['draft'])
        self.assertEqual(self.files[ARCHIVE], self.payload)
        self.assertEqual(self.files[ARCHIVE + '.sha256'], (self.root / 'target' / (ARCHIVE + '.sha256')).read_bytes())
        with self.assertRaisesRegex(ValueError, 'já publicada'):
            publish.main([TAG])
        self.build.assert_called_once()

    def test_no_publication_if_remote_or_local_hash_changes(self):
        self.corrupt = True
        with self.assertRaisesRegex(ValueError, 'SHA-256 divergente'):
            publish.main([TAG])
        self.release['assets'][0]['digest'] = 'sha256:' + '0' * 64
        with self.assertRaisesRegex(ValueError, 'SHA-256 divergente'):
            publish.main([TAG])
        saved = self.root / '.quality/state/publications' / TAG / COMMIT
        (saved / ARCHIVE).write_bytes(b'alterado')
        with self.assertRaisesRegex(ValueError, 'Checksum inválido'):
            publish.main([TAG])
        self.assertTrue(self.release['draft'])

    def test_snapshot_wrong_tag_and_stale_links_stop_before_remote_access(self):
        with self.assertRaisesRegex(ValueError, 'tag esperada'):
            publish.main(['v2.0.0'])
        self.readme.write_text(self.readme.read_text(encoding='utf-8').replace('/v1.0.0/', '/v0.1.0/'), encoding='utf-8')
        with self.assertRaisesRegex(ValueError, 'Prepare os links'):
            publish.main([TAG])
        self.pom.write_text(self.pom.read_text().replace('1.0.0', '1.0.0-SNAPSHOT'))
        with self.assertRaisesRegex(ValueError, 'SNAPSHOT bloqueada'):
            publish.main([TAG])
        self.commands.assert_not_called()

    def test_dirty_checkout_divergent_tag_and_failed_build_block_draft(self):
        self.dirty = ' M README.md'
        with self.assertRaisesRegex(ValueError, 'checkout'):
            publish.main([TAG])
        self.dirty = ''
        self.remote_commit = 'c' * 40
        with self.assertRaisesRegex(ValueError, 'mesmo commit'):
            publish.main([TAG])
        self.build.assert_not_called()
        self.remote_commit = COMMIT
        self.build.side_effect = subprocess.CalledProcessError(1, './scripts/test/release.sh')
        with self.assertRaises(subprocess.CalledProcessError):
            publish.main([TAG])
        self.assertIsNone(self.release)
