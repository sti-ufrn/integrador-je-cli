#!/usr/bin/env bash
set -euo pipefail
ROOT=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)
if [[ $# == 1 && $1 == --help ]]; then
    printf 'Uso: %s postgresql|mariadb\nEnvia a massa fictícia ao JE de homologação configurado.\n' "$0"
    exit 0
fi
if [[ $# != 1 || ( $1 != postgresql && $1 != mariadb ) ]]; then
    printf 'Uso: %s postgresql|mariadb\n' "$0" >&2
    exit 2
fi
cd -- "$ROOT"
umask 077
engine=$1
db="$ROOT/scripts/test/support/compose-db.sh"
fixture="$ROOT/integrador-je-cli/src/test/resources/sql/academic"
"$ROOT/integrador-je" --version --skip-conn-check >/dev/null
project=je-it-$(python3 -c 'import uuid; print(uuid.uuid4().hex)')
preview=$(mktemp -d)
report="$preview/report.json"
cleanup() {
    local status=$?
    trap - EXIT
    rm -rf -- "$preview"
    "$db" stop "$project" "$engine" || { [[ $status != 0 ]] || status=4; }
    exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
port=$("$db" start-fixture "$project" "$engine")
jdbc_url="jdbc:$engine://127.0.0.1:$port/fixture"
if [[ $engine == mariadb ]]; then jdbc_url+="?sslMode=disable"; fi
state="$ROOT/.state/test-homologation/$engine"
# As propriedades efetivas mantêm a origem isolada mesmo com outro datasource no ambiente.
fixture_settings=(
    "integrator.source.jdbc-url=$jdbc_url"
    "spring.datasource.username=fixture_reader" "spring.datasource.password=fixture"
    "integrator.source.driver-class-name="
    "integrator.source.students-query=$fixture/$engine/students-mec.sql"
    "integrator.source.enrollments-query=$fixture/enrollments-mec.sql"
    "integrator.batch-size=100"
)
printf 'Origem fictícia: %s. Estado e relatórios: %s\n' "$engine" "$state" >&2

# O CLI resolve o .env. Confira o destino efetivo e os lotes antes do primeiro POST.
env "${fixture_settings[@]}" "integrator.state-directory=$preview/state" \
    "$ROOT/integrador-je" run --dry-run --format json > "$report" || {
    status=$?
    printf 'A simulação local falhou (código %s). Confira a configuração e o banco temporário.\n' "$status" >&2
    exit "$status"
}
target=$(python3 - "$report" <<'PY'
import json
from pathlib import Path
import sys

report = json.loads(Path(sys.argv[1]).read_text())
identity = report['identity']
policy = Path('integrador-je-application/src/main/resources/br/ufrn/sti/je/application/model/MecOrigins.properties')
origin = dict(line.split('=', 1) for line in policy.read_text().splitlines())['homologation']
if (identity['environment'] != 'homologation'
        or identity['target'] not in (origin, origin + ':443')):
    sys.exit('Envio cancelado. Configure JE_ENVIRONMENT=homologation e a URL do JE de homologação.')
expected = [('STUDENTS', 100), ('STUDENTS', 5), ('ENROLLMENTS', 100), ('ENROLLMENTS', 5)]
if [(batch['endpoint'], batch['count']) for batch in report['batches']] != expected:
    sys.exit('Envio cancelado. A simulação deve produzir lotes de 100 e 5 para cada endpoint.')
print(identity['target'])
PY
)
env "${fixture_settings[@]}" "integrator.state-directory=$state" \
    "integrator.environment=homologation" "integrator.destination.base-url=$target" \
    "$ROOT/integrador-je" run --verbose
