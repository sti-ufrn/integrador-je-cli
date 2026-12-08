#!/usr/bin/env python3
"""Prepara os links do README ou publica o pacote aprovado pela STI."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

from quality import build_lock

ROOT = Path(__file__).resolve().parents[1]
REPO = 'sti-ufrn/integrador-je-cli'
URL = f'https://github.com/{REPO}'
RELEASES = f'repos/{REPO}/releases'


def output(*args):
    return subprocess.check_output(args, cwd=ROOT, text=True).strip()


def api(endpoint, *args):
    return json.loads(output('gh', 'api', '--hostname', 'github.com', endpoint, *args))


def download_links(tag, archive):
    url = f'{URL}/releases/download/{tag}/{archive}'
    return f'[Baixar o Integrador JE CLI {tag}]({url}) · [Checksum SHA-256]({url}.sha256)'


def readme(links, prepare):
    path = ROOT / 'README.md'
    text = path.read_text(encoding='utf-8')
    start, end = '<!-- release:start -->', '<!-- release:end -->'
    if text.count(start) != 1 or text.count(end) != 1 or text.index(start) > text.index(end):
        raise ValueError('Revise os marcadores de download no README.')
    expected = text[:text.index(start) + len(start)] + '\n' + links + '\n' + text[text.index(end):]
    if prepare:
        path.write_text(expected, encoding='utf-8')
        print('Links de download preparados no README.md.')
    elif text != expected:
        raise ValueError('Prepare os links com ./scripts/publish.py --prepare antes de fechar a versão.')


def check_commit(tag, commit):
    if output('git', 'rev-parse', 'HEAD') != commit or output('git', 'status', '--porcelain', '-uall'):
        raise ValueError('O checkout deve estar limpo e no commit da release.')
    ref = f'refs/tags/{tag}'
    main = 'refs/heads/main'
    lines = output('git', 'ls-remote', URL + '.git', main, ref, ref + '^{}')
    refs = {name: sha for sha, name in (line.split() for line in lines.splitlines())}
    # A referência ^{} resolve tags anotadas até o commit.
    if refs.get(main) != commit or refs.get(ref + '^{}', refs.get(ref)) != commit:
        raise ValueError(f'HEAD, main e a tag {tag} publicada em {REPO} precisam apontar para o mesmo commit.')


def draft(tag):
    pages = api(RELEASES + '?per_page=100', '--paginate', '--slurp')
    matches = [r for page in pages for r in page if r['tag_name'] == tag]
    if not matches:
        return None
    if len(matches) != 1 or not matches[0]['draft']:
        raise ValueError(f'Release já publicada ou ambígua para {tag}.')
    return matches[0]


def hashes(folder, archive):
    digest = hashlib.sha256()
    with (folder / archive).open('rb') as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(chunk)
    checksum = archive + '.sha256'
    content = (folder / checksum).read_bytes()
    if content != f'{digest.hexdigest()}  {archive}\n'.encode():
        raise ValueError(f'Checksum inválido para {archive}.')
    return {archive: digest.hexdigest(), checksum: hashlib.sha256(content).hexdigest()}


def approved_bundle(tag, commit, archive, existing, lock):
    folder = ROOT / '.quality/state/publications' / tag / commit
    if not folder.exists():
        if existing:
            raise ValueError('Rascunho sem pacote aprovado neste checkout. Retome na máquina de origem.')
        subprocess.run(['./scripts/test/release.sh'], cwd=ROOT, pass_fds=(lock,), check=True)
        check_commit(tag, commit)
        folder.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=folder.parent) as tmp:
            staged = Path(tmp) / 'approved'
            staged.mkdir()
            approved = hashes(ROOT / 'target', archive)
            for name in approved:
                shutil.copyfile(ROOT / 'target' / name, staged / name)
            (staged / 'hashes.json').write_text(json.dumps(approved), encoding='utf-8')
            staged.rename(folder)
    approved = json.loads((folder / 'hashes.json').read_text(encoding='utf-8'))
    if hashes(folder, archive) != approved:
        raise ValueError('O pacote local diverge do ensaio aprovado.')
    return folder, approved


def missing_assets(release, notes, approved):
    if not release or not release['draft'] or release['prerelease'] or release['body'] != notes:
        raise ValueError('O rascunho não corresponde a este ensaio.')
    missing = set(approved)
    for asset in release['assets']:
        name = asset['name']
        if (name not in missing or asset['state'] != 'uploaded'
                or asset.get('digest') != 'sha256:' + approved[name]):
            raise ValueError(f'Confira o anexo {name} no rascunho. Nome, estado ou SHA-256 divergente.')
        missing.remove(name)
    return sorted(missing)


def publish(tag, archive, links, lock):
    commit = output('git', 'rev-parse', 'HEAD')
    check_commit(tag, commit)
    release = draft(tag)
    folder, approved = approved_bundle(tag, commit, archive, release, lock)
    notes = f'{links}\n\nCommit `{commit}` · SHA-256 `{approved[archive]}`'
    repo = 'github.com/' + REPO
    if not release:
        output('gh', 'release', 'create', tag, '--repo', repo, '--verify-tag', '--draft',
               '--target', commit, '--title', f'Integrador JE CLI {tag}', '--notes', notes)
        release = draft(tag)
    for name in missing_assets(release, notes, approved):
        output('gh', 'release', 'upload', tag, '--repo', repo, str(folder / name))
    check_commit(tag, commit)
    endpoint = f"{RELEASES}/{release['id']}"
    latest = api(endpoint)
    if latest['tag_name'] != tag or missing_assets(latest, notes, approved):
        raise ValueError('A tag mudou ou faltam anexos no rascunho.')
    published = api(endpoint, '--method', 'PATCH', '-F', 'draft=false')
    if published['draft'] or published['tag_name'] != tag:
        raise ValueError('Confira o estado da release no GitHub.')
    print('Release publicada em', published['html_url'])


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    action = parser.add_mutually_exclusive_group(required=True)
    action.add_argument('--prepare', action='store_true', help='atualizar somente os links do README')
    action.add_argument('tag', nargs='?', help='tag publicada, por exemplo v1.0.0')
    args = parser.parse_args(argv)
    pom = ET.parse(ROOT / 'pom.xml')
    version = pom.findtext('{*}version', '')
    if not re.fullmatch(r'(0|[1-9][0-9]*)(\.(0|[1-9][0-9]*)){2}', version):
        raise ValueError(f'Versão {version} bloqueada. Use uma versão estável X.Y.Z no POM.')
    if pom.findtext('{*}scm/{*}url') != URL:
        raise ValueError(f'O repositório no POM deve ser {URL}.')
    tag = 'v' + version
    if args.tag is not None and args.tag != tag:
        raise ValueError(f'A tag esperada para o POM é {tag}.')
    archive = f'integrador-je-cli-{version}.zip'
    links = download_links(tag, archive)
    with build_lock.acquire() as lock:
        readme(links, args.prepare)
        if not args.prepare:
            publish(tag, archive, links, lock)


if __name__ == '__main__':
    try:
        main()
    except build_lock.BuildBusy:
        print('Outro build ou publicação está em execução neste checkout.', file=sys.stderr)
        sys.exit(75)
    except (OSError, ValueError, ET.ParseError, KeyError, subprocess.CalledProcessError) as error:
        sys.exit(f'Falha na preparação ou publicação. {error}')
