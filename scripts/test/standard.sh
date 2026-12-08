#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
cd -- "$ROOT"
if [ "$#" -ne 0 ]; then
    echo "Uso: ./scripts/test/standard.sh" >&2
    exit 2
fi
if [ "${INTEGRADOR_JE_MAVEN_GUARD_PID:-}" != "$$" ]; then
    exec python3 scripts/quality/build_lock.py -- ./scripts/test/standard.sh
fi

python3 -m unittest discover -s scripts/test/checks -v
./mvnw clean verify
python3 scripts/quality/secrets.py
exec python3 scripts/quality/quality_gate.py standard
