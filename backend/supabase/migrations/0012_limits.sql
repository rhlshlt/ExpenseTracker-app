-- Expense Tracker server, step 12: limits on accounts and on the space of each, so that the free
-- 500 MB cannot fill up without warning. Plan: docs/v2/20-drive-sync-plan.md, part A.
--
-- Run once in Supabase after 0011_key_transfers.sql. Tested automatically; see backend/supabase/tests.
-- Undo with rollback/0012_limits_down.sql.
--
-- Existing accounts keep working whatever the limits say. To change a limit later, run for example:
--   update private.limits set accounts = 200, invited_accounts = 250;

begin;

create table private.limits (
    only_row          boolean primary key default true check (only_row),
    -- Places for everyone.
    accounts          int not null check (accounts >= 0),
    -- Places including those kept for people who were invited to a group.
    invited_accounts  int not null check (invited_accounts >= accounts),
    -- For everything one account created: its own data and its groups.
    account_bytes     bigint not null check (account_bytes > 0),
    -- New accounts stop when the whole database is this large, 70% of what is free.
    stop_bytes        bigint not null check (stop_bytes >= 0)
);
alter table private.limits enable row level security;
revoke all on private.limits from public, anon, authenticated;
insert into private.limits (accounts, invited_accounts, account_bytes, stop_bytes)
values (100, 150, 10 * 1024 * 1024, 350 * 1024 * 1024);

-- Nobody may be above the new limit already: their phones could not save any more.
do $$
begin
    if exists (select 1 from public.spaces s group by s.created_by
               having sum(s.total_bytes) > (select l.account_bytes from private.limits l)) then
        raise exception 'An account already uses more than the new limit. Nothing was changed.';
    end if;
end $$;

-- Whether the database is still small enough to take new accounts.
create function public.has_room() returns boolean
language sql stable security definer set search_path = '' as $$
    select pg_database_size(current_database()) < (select l.stop_bytes from private.limits l);
$$;

-- Whether one more account fits. An invitation that still works opens the places kept for guests; it
-- is not used up by this.
create function private.has_place(p_invite uuid, p_token bytea) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    v_limits private.limits%rowtype;
    v_count  int;
begin
    if not public.has_room() then return false; end if;
    select * into v_limits from private.limits;
    select count(*) into v_count from public.account_keys;
    if v_count < v_limits.accounts then return true; end if;
    return v_count < v_limits.invited_accounts
        and exists (select 1 from public.invites i
                    where i.id = p_invite and i.token_hash = sha256(p_token) and i.revoked_at is null
                      and i.expires_at > now() and i.use_count < i.max_uses);
end $$;

-- As in 0001, with a place needed for a new account. Older apps do not send an invitation.
drop function public.save_account_keys(bytea, bytea);
create function public.save_account_keys(
    p_public_key bytea, p_wrapped_private_key bytea, p_invite uuid default null, p_token bytea default null
) returns void
language plpgsql security definer set search_path = '' as $$
begin
    if auth.uid() is null then raise exception 'not_signed_in'; end if;
    if not exists (select 1 from public.account_keys k where k.user_id = auth.uid()) then
        -- One new account at a time, so that two people cannot take the last place together.
        perform pg_advisory_xact_lock(hashtextextended('account places', 0));
        -- Another phone of the same user may have been first while this one waited.
        if not exists (select 1 from public.account_keys k where k.user_id = auth.uid())
           and not private.has_place(p_invite, p_token) then
            raise exception 'sync_full';
        end if;
    end if;
    insert into public.account_keys (user_id, public_key, wrapped_private_key)
    values (auth.uid(), p_public_key, p_wrapped_private_key)
    on conflict (user_id) do update
        set wrapped_private_key = excluded.wrapped_private_key,
            recovery_version    = public.account_keys.recovery_version + 1,
            updated_at          = now()
        -- A different key would make everything already stored unreadable.
        where public.account_keys.public_key = excluded.public_key;
    if not found then raise exception 'key_mismatch'; end if;
end $$;

-- As in 0008, with the limit from the table.
create or replace function public.push_records(p_space uuid, p_key_version int, p_items jsonb)
returns table (record_id uuid, saved boolean, rev int, refused boolean)
language plpgsql security definer set search_path = '' as $$
declare
    -- What Postgres needs for each record besides its contents: the other columns and two indexes.
    c_row constant int := 200;
    v_space  public.spaces%rowtype;
    v_item   jsonb;
    v_id     uuid;
    v_data   bytea;
    v_rev    int;
    v_size   int;
    v_owners uuid[];
    v_exists boolean;
begin
    perform private.count_call();
    -- Locking the space puts sequence numbers strictly in order, so a phone asking for
    -- "everything after N" can never miss a change.
    select * into v_space from public.spaces s where s.id = p_space for update;
    if not private.is_member(p_space) then raise exception 'not_a_member'; end if;
    if p_key_version <> v_space.key_version then raise exception 'old_key'; end if;
    if jsonb_array_length(p_items) > 100 then raise exception 'too_many_records'; end if;

    for v_item in select * from jsonb_array_elements(p_items) loop
        v_id   := (v_item ->> 'id')::uuid;
        v_data := decode(v_item ->> 'data', 'hex');
        select r.rev, octet_length(r.ciphertext) + c_row + 16 * coalesce(cardinality(r.owners), 0), r.owners
        into v_rev, v_size, v_owners
        from public.records r where r.space_id = p_space and r.record_id = v_id;
        v_exists := found;
        v_rev  := coalesce(v_rev, 0);
        v_size := coalesce(v_size, 0);
        record_id := v_id; refused := false;

        if v_rev <> (v_item ->> 'base')::int then
            saved := false; rev := v_rev;
            return next;
            continue;
        end if;

        if v_space.kind = 'group' then
            if v_exists then
                if not private.may_change(p_space, v_id, v_owners) then
                    saved := false; rev := v_rev; refused := true;
                    return next;
                    continue;
                end if;
                if v_owners is not null and v_id <> p_space and jsonb_typeof(v_item -> 'owners') = 'array'
                   and jsonb_array_length(v_item -> 'owners') > 0 then
                    select array_agg(distinct o) into v_owners from (
                        select (jsonb_array_elements_text(v_item -> 'owners'))::uuid as o) given;
                    if cardinality(v_owners) > 100 then raise exception 'too_many_owners'; end if;
                end if;
            elsif v_id = p_space then
                -- The group's own record never has owners: it belongs to the admins.
                if not private.is_admin(p_space) then
                    saved := false; rev := 0; refused := true;
                    return next;
                    continue;
                end if;
            elsif jsonb_typeof(v_item -> 'owners') = 'array' then
                select array_agg(distinct o) into v_owners from (
                    select (jsonb_array_elements_text(v_item -> 'owners'))::uuid as o
                    union select auth.uid()
                ) given;
                if cardinality(v_owners) > 100 then raise exception 'too_many_owners'; end if;
            end if;
        end if;

        v_space.last_seq    := v_space.last_seq + 1;
        v_space.total_bytes := v_space.total_bytes + octet_length(v_data) + c_row
                               + 16 * coalesce(cardinality(v_owners), 0) - v_size;
        insert into public.records as r (space_id, record_id, rev, seq, key_version, author_id, ciphertext, owners)
        values (p_space, v_id, v_rev + 1, v_space.last_seq, p_key_version, auth.uid(), v_data, v_owners)
        on conflict on constraint records_pkey do update
            set rev = excluded.rev, seq = excluded.seq, key_version = excluded.key_version,
                author_id = excluded.author_id, ciphertext = excluded.ciphertext, owners = excluded.owners,
                updated_at = now();
        saved := true; rev := v_rev + 1;
        return next;
    end loop;

    -- One limit for everything an account created, set in private.limits.
    if v_space.total_bytes + (select coalesce(sum(s.total_bytes), 0) from public.spaces s
                              where s.created_by = v_space.created_by and s.id <> p_space)
       > (select l.account_bytes from private.limits l) then
        raise exception 'space_full';
    end if;
    update public.spaces s set last_seq = v_space.last_seq, total_bytes = v_space.total_bytes where s.id = p_space;
end $$;

revoke execute on function private.has_place(uuid, bytea) from public, anon, authenticated;
revoke execute on function public.save_account_keys(bytea, bytea, uuid, bytea) from public, anon;
grant execute on function public.save_account_keys(bytea, bytea, uuid, bytea) to authenticated;
-- The only function that works without signing in. It says yes or no, and nothing else, to the daily
-- check on GitHub (.github/workflows/server-room.yml).
revoke execute on function public.has_room() from public;
grant execute on function public.has_room() to anon, authenticated;

commit;
