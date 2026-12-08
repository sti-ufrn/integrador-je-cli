#!/usr/bin/env bash
set -euo pipefail
ROOT=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../../.." && pwd)
if [[ $# -ne 3 || ! $2 =~ ^je-it-[0-9a-f]{32}$ || ( $3 != postgresql && $3 != mariadb ) ]]; then
    printf 'Uso: compose-db.sh start|start-fixture|stop PROJETO postgresql|mariadb\n' >&2
    exit 2
fi
service=$3
compose=(docker compose --env-file /dev/null -p "$2" -f "$ROOT/compose.$service.yml")
cleanup() {
    "${compose[@]}" down --volumes --remove-orphans >&2
}

case "$1" in
    start|start-fixture)
        trap cleanup ERR
        "${compose[@]}" up -d --wait "$service" >&2
        port=5432
        if [[ $service == mariadb ]]; then port=3306; fi
        if [[ $1 == start-fixture ]]; then
            fixture="$ROOT/integrador-je-cli/src/test/resources/sql/academic"
            if [[ $service == postgresql ]]; then
                client=(psql -X -U fixture -d fixture -v ON_ERROR_STOP=1)
            else
                client=(sh -c 'MYSQL_PWD="$MARIADB_ROOT_PASSWORD" exec mariadb --default-character-set=utf8mb4 -uroot fixture')
            fi
            cat "$fixture/schema.sql" "$fixture/seed.sql" "$fixture/$service/reader.sql" |
                "${compose[@]}" exec -T "$service" "${client[@]}" >&2
        fi
        address=$("${compose[@]}" port "$service" "$port")
        [[ $address =~ ^127\.0\.0\.1:([0-9]+)$ ]]
        printf '%s\n' "${BASH_REMATCH[1]}"
        ;;
    stop) cleanup ;;
    *) exit 2 ;;
esac
