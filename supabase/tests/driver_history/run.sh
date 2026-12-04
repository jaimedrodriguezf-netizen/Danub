#!/usr/bin/env bash
# Deterministic, isolated RLS test for the driver-owned history draft.
#
# Requires an EMPTY throwaway PostgreSQL database (never a Supabase project).
# Connect as a role that can CREATE ROLE / CREATE SCHEMA (local superuser).
#
# Usage:
#   createdb danub_driver_history_test
#   DRIVER_HISTORY_TEST_DATABASE_URL="postgresql:///danub_driver_history_test" \
#       bash supabase/tests/driver_history/run.sh
#   dropdb danub_driver_history_test
#
# Optional: PSQL=/path/to/psql (must be >= 10 for :ERROR / \if).
set -euo pipefail

: "${DRIVER_HISTORY_TEST_DATABASE_URL:?set DRIVER_HISTORY_TEST_DATABASE_URL to an empty throwaway database}"

TEST_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$TEST_DIR/../../.." && pwd)"
MIGRATION="$REPO_ROOT/supabase/migrations/20261204093000_driver_owned_history.sql"
PSQL="${PSQL:-psql}"

run_sql() {
    "$PSQL" -X "$DRIVER_HISTORY_TEST_DATABASE_URL" -v ON_ERROR_STOP=1 -f "$1"
}

echo "== bootstrap (local auth/anon/authenticated shims) =="
run_sql "$TEST_DIR/00_local_bootstrap.sql"

echo "== legacy compatibility fixture (pre-migration) =="
run_sql "$TEST_DIR/10_legacy_fixture.sql"

echo "== apply draft migration =="
run_sql "$MIGRATION"

echo "== assertions (anon + two authenticated identities) =="
run_sql "$TEST_DIR/90_assert_after_migration.sql"
