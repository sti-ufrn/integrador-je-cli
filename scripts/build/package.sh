#!/usr/bin/env bash
set -euo pipefail
ROOT=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)
cd -- "$ROOT"
printf 'Gerando o build com os testes da fase package: ./mvnw clean package\n' >&2
exec ./mvnw clean package
