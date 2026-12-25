-- How full the real server is. Changes nothing, and shows only numbers, no names or contents.
-- Supabase: SQL Editor > New query > paste everything > Run. Needs 0012_limits.sql.

select
    (select count(*) from public.account_keys)                               as accounts,
    l.accounts                                                               as places,
    l.invited_accounts                                                       as places_with_guests,
    round(pg_database_size(current_database()) / 1048576.0, 1)               as database_mb,
    round(l.stop_bytes / 1048576.0, 1)                                       as stops_new_accounts_at_mb,
    round(coalesce((select max(used) from (
        select sum(s.total_bytes) as used from public.spaces s group by s.created_by
    ) each_account), 0) / 1048576.0, 2)                                      as largest_account_mb,
    round(l.account_bytes / 1048576.0, 1)                                    as account_limit_mb
from private.limits l;
