#!/usr/bin/env bash
# Runs the Danub schema/RLS pgTAP suite against a fresh throwaway PostgreSQL
# container (never production). Uses the cached Supabase Postgres image, which
# includes pgTAP and the Supabase auth/roles shims.
set -euo pipefail

TEST_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$TEST_DIR/../../.." && pwd)"
IMAGE="${DANUB_TEST_PG_IMAGE:-public.ecr.aws/supabase/postgres:17.12.0.006}"
CONTAINER="danub-schema-test-$$"
PSQL_USER="${DANUB_TEST_PG_USER:-supabase_admin}"
PSQL_IN="docker exec -i $CONTAINER psql -X -U $PSQL_USER -d postgres -v ON_ERROR_STOP=1"

cleanup() {
    docker rm -f "$CONTAINER" >/dev/null 2>&1 || true
}
trap cleanup EXIT

if ! docker image inspect "$IMAGE" >/dev/null 2>&1; then
    echo "Image $IMAGE not available locally; pull it first (docker pull $IMAGE)." >&2
    exit 2
fi

docker run -d --name "$CONTAINER" \
    -v "$REPO_ROOT:/workspace:ro" \
    -e POSTGRES_PASSWORD=postgres "$IMAGE" >/dev/null

for _ in $(seq 1 60); do
    STATUS="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$CONTAINER" 2>/dev/null || echo unknown)"
    if [ "$STATUS" = "healthy" ]; then
        break
    fi
    sleep 1
done
if [ "${STATUS:-unknown}" != "healthy" ]; then
    docker logs "$CONTAINER" >&2 || true
    echo "PostgreSQL test container did not become healthy (status=$STATUS)." >&2
    exit 3
fi

run_sql() {
    local rel="$1"
    docker exec "$CONTAINER" psql -X -U "$PSQL_USER" -d postgres \
        -v ON_ERROR_STOP=1 -f "/workspace/$rel"
}

echo "== bootstrap =="
run_sql "supabase/tests/schema/00_bootstrap.sql"
echo "== production schema snapshot =="
run_sql "supabase/tests/schema/10_prod_schema_snapshot.sql"

echo "== pending hardening migrations =="
for migration in 20261217090000_db_hardening_v1.sql; do
    run_sql "supabase/migrations/$migration"
done

OVERALL=0
for testfile in 01_schema_contract.sql 02_private_rls.sql 03_hardening_target.sql; do
    echo
    echo "== $testfile =="
    set +e
    OUT="$(run_sql "supabase/tests/schema/$testfile" 2>&1)"
    STATUS=$?
    set -e
    printf '%s\n' "$OUT"
    if [ "$STATUS" -ne 0 ] || printf '%s\n' "$OUT" | grep -qE '^[[:space:]]*not ok'; then
        echo "--> $testfile: FAILURES (see not ok lines above)"
        OVERALL=1
    else
        echo "--> $testfile: OK"
    fi
done

exit "$OVERALL"
