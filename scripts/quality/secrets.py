#!/usr/bin/env python3
"""Analisa somente conteúdo versionável, sem abrir .env ou estado privado."""
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[2]
OUTPUT = ROOT / 'target/security'


def main():
    OUTPUT.mkdir(parents=True, exist_ok=True)
    names = subprocess.check_output(['git','-C',str(ROOT),'ls-files','--cached','--others','--exclude-standard','-z']).decode().split('\0')
    with tempfile.TemporaryDirectory(prefix='je-secret-scan-') as temporary:
        scan = Path(temporary)
        for name in names:
            if not name:
                continue
            source=ROOT/name
            if source.is_symlink() or not source.is_file():
                continue
            destination=scan/name
            destination.parent.mkdir(parents=True,exist_ok=True)
            shutil.copyfile(source,destination)
        result=subprocess.run(['gitleaks','dir',str(scan),'--redact','--no-banner','--report-format','json',
                               '--report-path',str(OUTPUT/'gitleaks.json')],capture_output=True,text=True)
    # Nenhum conteúdo ou valor detectado é ecoado pelo wrapper.
    if result.returncode:
        print('Varredura de segredos falhou; consulte o relatório redigido em target/security/gitleaks.json.')
    else:
        print('Varredura de segredos: nenhum achado no conteúdo versionável.')
    return result.returncode


if __name__=='__main__':
    try:
        sys.exit(main())
    except OSError:
        print('Gitleaks indisponível; instale a ferramenta para executar o gate.',file=sys.stderr)
        sys.exit(1)
