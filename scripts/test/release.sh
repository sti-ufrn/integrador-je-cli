#!/bin/sh
set -eu
ROOT=$(CDPATH='' cd -- "$(dirname -- "$0")/../.." && pwd)
cd -- "$ROOT"
if [ "$#" -ne 0 ]; then
    echo "Uso: ./scripts/test/release.sh" >&2
    exit 2
fi
if [ "${INTEGRADOR_JE_MAVEN_GUARD_PID:-}" != "$$" ]; then
    exec python3 scripts/quality/build_lock.py -- ./scripts/test/release.sh
fi

python3 -m unittest discover -s scripts/test/checks -v
./mvnw clean install cyclonedx:makeAggregateBom
python3 scripts/quality/secrets.py
./mvnw -Pmutation -pl integrador-je-domain,integrador-je-application -am test-compile pitest:mutationCoverage
./mvnw -Psupply-chain license:aggregate-add-third-party
python3 scripts/quality/licenses.py
./mvnw -Pdependency-security dependency-check:aggregate
JE_BUNDLE_SBOM=1 ./scripts/build/bundle.sh --from-build
exec python3 scripts/quality/quality_gate.py release
