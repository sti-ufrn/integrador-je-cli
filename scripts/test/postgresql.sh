#!/usr/bin/env bash
set -euo pipefail
ROOT=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)
cd -- "$ROOT"
exec ./mvnw verify '-Dit.test=PostgresAcademicSourceIT,CliWorkflowIT,SharedFixtureIT#postgresql,PackagedCliIT#readsSigaaWithDistributedConfiguration' \
    -Dcoverage.skipThresholds=true -Dfailsafe.failIfNoSpecifiedTests=false "$@"
