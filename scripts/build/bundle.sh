#!/usr/bin/env bash
set -euo pipefail
ROOT=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)
cd -- "$ROOT"
if (( $# > 1 )) || { (( $# == 1 )) && [[ $1 != --from-build ]]; }; then
    echo 'Uso: ./scripts/build/bundle.sh [--from-build]' >&2
    exit 2
fi
if [[ ${INTEGRADOR_JE_MAVEN_GUARD_PID:-} != "$$" ]]; then
    exec python3 scripts/quality/build_lock.py -- ./scripts/build/bundle.sh "$@"
fi
command -v unzip >/dev/null || { echo "Instale unzip para testar o pacote." >&2; exit 1; }
if (( $# == 0 )); then
    ./scripts/build/package.sh
fi

name=integrador-je-cli
version=$(python3 -c 'import xml.etree.ElementTree as ET; print(ET.parse("pom.xml").findtext("{*}version"))')
jar="$name/target/$name-$version.jar"
archive="$name-$version.zip"
mkdir -p target
work=$(mktemp -d "$ROOT/target/bundle.XXXXXX")
trap 'rm -rf -- "$work"' EXIT
args=(portable --output "$work")
if [[ ${JE_BUNDLE_SBOM:-} == 1 ]]; then args+=(--sbom); fi
python3 scripts/build/distribution.py "${args[@]}"
unset UNZIP UNZIPOPT
unzip -q "$work/$archive" -d "$work/teste local"
extracted="$work/teste local/$name"
cmp "$jar" "$extracted/$name.jar"
cmp USAGE.md "$extracted/README.md"
test -x "$extracted/integrador-je"
run_cli() {
    env -i PATH="$PATH" JAVA_HOME="${JAVA_HOME:-}" HOME="$work" LANG=en_US.UTF-8 \
        "$extracted/integrador-je" "$@"
}
if [[ $(run_cli --version) != "Integrador JE CLI $version" ]]; then
    echo 'O executável do ZIP não informou a versão esperada do POM.' >&2
    exit 1
fi
run_cli --help | grep -F -- '--about' >/dev/null
run_cli --about | grep -F 'https://github.com/sti-ufrn/integrador-je-cli' >/dev/null
cat > "$extracted/.env" <<'ENV'
JE_INSTITUTION=teste
JE_BASE_URL=https://example.invalid
SOURCE_JDBC_URL=jdbc:postgresql://127.0.0.1:1/teste
SOURCE_USERNAME=teste
SOURCE_PASSWORD=teste
SOURCE_STUDENTS_QUERY=queries/students.sql
SOURCE_ENROLLMENTS_QUERY=queries/enrollments.sql
ENV
echo 'SELECT 1' > "$extracted/queries/students.sql"
echo 'SELECT 1' > "$extracted/queries/enrollments.sql"
run_cli validate

mv "$work/$archive" "$work/$archive.sha256" "$ROOT/target/"
printf 'Pacote validado em target/%s\n' "$archive"
cat "$ROOT/target/$archive.sha256"
