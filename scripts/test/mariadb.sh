#!/usr/bin/env bash
set -euo pipefail
ROOT=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)
cd -- "$ROOT"
exec ./mvnw verify '-Dit.test=MariaDbAcademicSourceIT,MariaDbCliIT,SharedFixtureIT#mariadb' \
    -Dcoverage.skipThresholds=true -Dfailsafe.failIfNoSpecifiedTests=false "$@"
