#!/usr/bin/env bash
# Runs every migration on an empty Postgres and then tries to break the access rules.
# Needs PGHOST, PGUSER and PGPASSWORD for a throwaway database. Never run it on the real one.
set -euo pipefail
cd "$(dirname "$0")"

psql -v ON_ERROR_STOP=1 -q -f supabase_stub.sql
for file in ../migrations/*.sql; do
    echo "migration: $(basename "$file")"
    psql -v ON_ERROR_STOP=1 -q -f "$file"
done
for file in *_test.sql; do
    echo "test: $file"
    psql -v ON_ERROR_STOP=1 -q -f "$file"
done
# Newest first, the way they would be taken back.
for file in $(ls -r ../rollback/*_down.sql); do
    migration="../migrations/$(basename "$file" | sed 's/_down//')"
    echo "rollback: $(basename "$file"), then $(basename "$migration") again"
    psql -v ON_ERROR_STOP=1 -q -f "$file"
    psql -v ON_ERROR_STOP=1 -q -f "$migration"
done
echo "check: the one for the real server"
psql -v ON_ERROR_STOP=1 -f ../checks/live_check.sql | tee check.txt
[ "$(grep -c ' OK ' check.txt)" -eq 8 ] || { echo "The check found a problem"; exit 1; }
rm check.txt
echo "All server tests passed"
