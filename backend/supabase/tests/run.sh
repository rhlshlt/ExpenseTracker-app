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

echo "test: two people taking the last place at once"
as() { echo "select set_config('test.user', '00000000-0000-4000-8000-00000000000$1', false);"; }
save="select public.save_account_keys(decode(repeat('11', 40), 'hex'), decode(repeat('aa', 60), 'hex'));"
psql -v ON_ERROR_STOP=1 -q -c "insert into auth.users (id) values ('00000000-0000-4000-8000-00000000000a'), ('00000000-0000-4000-8000-00000000000b'); update private.limits set accounts = 1, invited_accounts = 1;"
psql -v ON_ERROR_STOP=1 -q -c "$(as a) begin; $save select pg_sleep(3); commit;" > /dev/null &
first=$!
sleep 1
# The second waits for the first, and then finds the place taken.
second=$(psql -q -c "$(as b) $save" 2>&1 || true)
wait "$first"
grep -q "sync_full" <<< "$second" || { echo "Two people got the last place: $second"; exit 1; }
psql -v ON_ERROR_STOP=1 -q -c "update private.limits set accounts = 100, invited_accounts = 150; delete from auth.users;"

echo "test: deleting an account that was asked for by email"
psql -v ON_ERROR_STOP=1 -q -c "delete from public.spaces; insert into auth.users (id, email) values ('00000000-0000-4000-8000-00000000000a', 'asha@example.com'), ('00000000-0000-4000-8000-00000000000b', 'bilal@example.com'); insert into public.spaces (id, kind, created_by) select gen_random_uuid(), 'personal', id from auth.users;"
delete_account() { sed "s/WRITE-THE-ADDRESS-HERE/$1/" ../admin/delete_account.sql | psql -v ON_ERROR_STOP=1 -q 2>&1; }
left() { psql -qtA -c "select (select string_agg(email, ',' order by email) from auth.users) || ' ' || (select count(*) from public.spaces)"; }
if delete_account "nobody@example.com" > /dev/null; then echo "An unknown address was accepted"; exit 1; fi
[ "$(left)" = "asha@example.com,bilal@example.com 2" ] || { echo "An unknown address deleted something: $(left)"; exit 1; }
delete_account " Asha@Example.com"
[ "$(left)" = "bilal@example.com 1" ] || { echo "The wrong things were deleted: $(left)"; exit 1; }
psql -v ON_ERROR_STOP=1 -q -c "delete from public.spaces; delete from auth.users;"

# Newest first, the way they would be taken back, and then everything again.
for file in $(ls -r ../rollback/*_down.sql); do
    echo "rollback: $(basename "$file")"
    psql -v ON_ERROR_STOP=1 -q -f "$file"
done
for file in ../migrations/*.sql; do
    [[ "$(basename "$file")" < "0008" ]] && continue
    echo "again: $(basename "$file")"
    psql -v ON_ERROR_STOP=1 -q -f "$file"
done
echo "check: the one for the real server"
psql -v ON_ERROR_STOP=1 -f ../checks/live_check.sql | tee check.txt
[ "$(grep -c ' OK ' check.txt)" -eq 10 ] || { echo "The check found a problem"; exit 1; }
rm check.txt
psql -v ON_ERROR_STOP=1 -f ../checks/usage.sql
echo "All server tests passed"
