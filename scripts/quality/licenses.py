#!/usr/bin/env python3
"""Valida presença e política explícita de licenças no SBOM da aplicação."""
import json
from pathlib import Path
import sys

ROOT=Path(__file__).resolve().parents[2]
# Licenças permissivas e licenças com exceção de ligação utilizadas pelo ecossistema.
ALLOWED={'Apache-2.0','MIT','BSD-2-Clause','BSD-3-Clause','EPL-2.0','EDL-1.0',
         'CC0-1.0','Unicode-3.0','Unicode-DFS-2016','CDDL-1.1','CDDL-1.0','GPL-2.0-with-classpath-exception',
         'GPL-2.0-only WITH Classpath-exception-2.0','GPL-2.0-with-classpath-exception OR CDDL-1.1'}

def main():
    bom=json.loads((ROOT/'target/bom.json').read_text())
    failures=[]
    for component in bom.get('components',[]):
        if component.get('group')=='br.ufrn.sti':
            continue
        licenses=component.get('licenses',[])
        identifiers=[item.get('license',{}).get('id',item.get('expression','')) for item in licenses]
        mariadb = (component.get('group') == 'org.mariadb.jdbc'
                   and component.get('name') == 'mariadb-java-client'
                   and component.get('version') == '4.0.0'
                   and 'LGPL-2.1-or-later' in identifiers)
        if not identifiers or not (mariadb or any(value in ALLOWED for value in identifiers)):
            failures.append({'component':component.get('purl',component.get('name')),'licenses':identifiers})
    output=ROOT/'target/security';output.mkdir(parents=True,exist_ok=True)
    (output/'licenses.json').write_text(json.dumps({'failures':failures},indent=2)+'\n')
    print('Licenças:', 'aprovadas pela política técnica' if not failures else 'revisão necessária')
    return bool(failures)*1

if __name__=='__main__':
    sys.exit(main())
