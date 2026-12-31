-- Checks the rules of the real server. Changes nothing and shows no data, only OK or PROBLEM.
-- Supabase: SQL Editor > New query > paste everything > Run. Every line should say OK.

with tables as (
    select c.oid, c.relname, c.relrowsecurity from pg_class c
    where c.relnamespace = 'public'::regnamespace and c.relkind in ('r', 'p', 'v', 'm')
), functions as (
    select p.oid, p.proname, p.prosecdef, p.proconfig, p.prosrc, p.prorettype, n.nspname from pg_proc p
    join pg_namespace n on n.oid = p.pronamespace where n.nspname in ('public', 'private')
    -- Helpers of the automatic tests, which the real server does not have.
    and p.proname not in ('attempt', 'expect')
), checks (nr, what, problems) as (
    select 1, 'Every table has access rules',
        (select string_agg(relname, ', ') from tables where not relrowsecurity)
    union all select 2, 'Without signing in, no table can be used',
        (select string_agg(relname, ', ') from tables where has_table_privilege('anon', oid, 'select, insert, update, delete, truncate'))
    -- Triggers cannot be called by anyone. Supabase has one of its own here, rls_auto_enable.
    union all select 3, 'Without signing in, no function can be called',
        (select string_agg(proname, ', ') from functions
         where prorettype not in ('trigger'::regtype, 'event_trigger'::regtype)
           and has_function_privilege('anon', oid, 'execute') and has_schema_privilege('anon', nspname, 'usage')
           -- Says only yes or no, to the daily check on GitHub.
           and not (nspname = 'public' and proname = 'has_room'))
    union all select 4, 'Signed-in users change tables only through functions',
        (select string_agg(relname, ', ') from tables where has_table_privilege('authenticated', oid, 'insert, update, delete, truncate'))
    union all select 5, 'Nobody reads invitations or push addresses',
        (select string_agg(relname, ', ') from tables where relname in ('invites', 'push_tokens') and has_table_privilege('authenticated', oid, 'select'))
    union all select 6, 'Internal functions stay internal',
        (select string_agg(proname, ', ') from functions
         where proname in ('count_call', 'lock_out', 'push_targets', 'drop_push_tokens', 'has_place') and has_function_privilege('authenticated', oid, 'execute'))
    union all select 7, 'Functions with extra rights have a fixed search path',
        (select string_agg(proname, ', ') from functions where prosecdef and not coalesce(array_to_string(proconfig, ',') like '%search_path=%', false))
    union all select 8, 'Stored records are not readable, and small ones count towards the limit',
        (select string_agg(problem, ', ') from (
            select count(*) || ' readable records' as problem from public.records
            where position(convert_to('{"', 'UTF8') in ciphertext) = 1 or position(convert_to('"transaction"', 'UTF8') in ciphertext) > 0
               or position(convert_to('"name"', 'UTF8') in ciphertext) > 0 having count(*) > 0
            union all
            select '0007_storage.sql was not run' where not exists (select 1 from functions where proname = 'push_records' and prosrc like '%c_row%')
        ) found)
    union all select 9, 'Accounts and their space are limited',
        (select '0012_limits.sql was not run' where not exists (select 1 from functions where proname = 'has_place')
            or not exists (select 1 from functions where proname = 'push_records' and prosrc like '%account_bytes%'))
    union all select 10, 'Invitations always need their secret',
        (select '0013_invite_check.sql was not run' where (select count(*) from functions
            where proname in ('peek_invite', 'accept_invite') and prosrc like '%token_hash is distinct from sha256(p_token)%') <> 2)
)
select nr, case when problems is null then 'OK' else 'PROBLEM' end as result, what, problems from checks order by nr;
