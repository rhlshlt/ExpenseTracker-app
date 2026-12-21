-- Expense Tracker server, step 5: leaving a group, removing people, and a new group key afterwards.
--
-- Run once in Supabase after 0004_invites.sql. Tested automatically; see backend/supabase/tests.
--
-- Someone who leaves or is removed can no longer fetch anything, which the rules from step 2 already
-- ensure. On top of that the group gets a new key, so that a copy of the old key opens nothing saved
-- afterwards. The server cannot make that key: it never sees group keys. The next phone of a
-- remaining member that syncs makes it, locks it for every member with their public key, and sends
-- the locked copies here.

begin;

alter table public.spaces add column needs_new_key boolean not null default false;

-- Each locked copy holds every key the group ever had, so that newer members can read older records.
-- That is 32 bytes for each key, and at most 100 keys.
alter table public.space_keys drop constraint space_keys_wrapped_key_check;
alter table public.space_keys add constraint space_keys_wrapped_key_check check (octet_length(wrapped_key) between 32 and 4096);
alter table public.invites drop constraint invites_wrapped_keyring_check;
alter table public.invites add constraint invites_wrapped_keyring_check check (octet_length(wrapped_keyring) between 28 and 8192);

-- As in 0003, and also says when a group needs a new key.
drop function public.my_spaces();
create function public.my_spaces()
returns table (id uuid, kind text, key_version int, last_seq bigint, server_time bigint, needs_new_key boolean)
language sql stable security invoker set search_path = '' as $$
    select s.id, s.kind, s.key_version, s.last_seq, (extract(epoch from now()) * 1000)::bigint, s.needs_new_key
    from public.spaces s;
$$;

-- After someone is gone: their copy of the key goes, open invitations stop, and the group asks for a
-- new key. Call with the group locked.
create function private.lock_out(p_space uuid, p_user uuid) returns void
language sql security definer set search_path = '' as $$
    delete from public.space_keys where space_id = p_space and user_id = p_user;
    update public.invites set revoked_at = now() where space_id = p_space and revoked_at is null;
    update public.spaces set needs_new_key = key_version < 100 where id = p_space;
$$;

-- The public keys of everyone in a group, to lock a new group key for each of them.
create function public.space_public_keys(p_space uuid)
returns table (user_id uuid, public_key bytea)
language plpgsql security definer set search_path = '' as $$
begin
    perform private.count_call();
    if not private.is_member(p_space) then raise exception 'not_a_member'; end if;
    return query
        select m.user_id, k.public_key from public.space_members m join public.account_keys k on k.user_id = m.user_id
        where m.space_id = p_space and m.status = 'active' order by m.user_id;
end $$;

create function public.remove_member(p_space uuid, p_user uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform private.count_call();
    perform 1 from public.spaces s where s.id = p_space and s.kind = 'group' for update;
    if not found or not private.is_admin(p_space) then raise exception 'not_an_admin'; end if;
    if p_user = auth.uid() then raise exception 'not_allowed'; end if;
    update public.space_members m set status = 'removed', role = 'member'
    where m.space_id = p_space and m.user_id = p_user and m.status = 'active';
    -- Somebody who is already gone: asking again changes nothing, so a phone may simply retry.
    if found then perform private.lock_out(p_space, p_user); end if;
end $$;

create function public.leave_space(p_space uuid) returns void
language plpgsql security definer set search_path = '' as $$
declare v_was_admin boolean;
begin
    perform private.count_call();
    perform 1 from public.spaces s where s.id = p_space and s.kind = 'group' for update;
    v_was_admin := private.is_admin(p_space);
    update public.space_members m set status = 'left', role = 'member'
    where m.space_id = p_space and m.user_id = auth.uid() and m.status = 'active';
    if not found then return; end if; -- not a member, or left already

    if not exists (select 1 from public.space_members m where m.space_id = p_space and m.status = 'active') then
        -- Nobody is left to read it.
        delete from public.spaces s where s.id = p_space;
        return;
    end if;
    if v_was_admin then
        -- A group always keeps an admin: the longest-standing member takes over.
        update public.space_members m set role = 'admin'
        where m.space_id = p_space and m.user_id = (
            select n.user_id from public.space_members n
            where n.space_id = p_space and n.status = 'active'
            order by n.joined_at, n.user_id limit 1);
    end if;
    perform private.lock_out(p_space, auth.uid());
end $$;

-- Replaces the group key. [{"user": uuid, "key": hex}, ...] must have exactly one locked copy for
-- each member, so nobody is left without the new key.
create function public.rotate_space_key(p_space uuid, p_key_version int, p_keys jsonb) returns void
language plpgsql security definer set search_path = '' as $$
declare v_space public.spaces%rowtype;
begin
    perform private.count_call();
    select * into v_space from public.spaces s where s.id = p_space for update;
    if not private.is_member(p_space) then raise exception 'not_a_member'; end if;
    -- Another phone may have done it a moment ago.
    if not v_space.needs_new_key or p_key_version <> v_space.key_version + 1 then raise exception 'old_key'; end if;
    if jsonb_typeof(p_keys) <> 'array'
       or jsonb_array_length(p_keys) <> (select count(*) from public.space_members m where m.space_id = p_space and m.status = 'active')
       or exists (select 1 from public.space_members m
                  where m.space_id = p_space and m.status = 'active'
                    and not exists (select 1 from jsonb_array_elements(p_keys) k where k ->> 'user' = m.user_id::text)) then
        raise exception 'members_changed';
    end if;

    -- The new copies hold the older keys too, so the old copies are no longer needed.
    delete from public.space_keys k where k.space_id = p_space;
    insert into public.space_keys (space_id, key_version, user_id, wrapped_key)
    select p_space, p_key_version, (k ->> 'user')::uuid, decode(k ->> 'key', 'hex') from jsonb_array_elements(p_keys) k;
    update public.spaces s set key_version = p_key_version, needs_new_key = false where s.id = p_space;
    -- Open invitations hold the old key.
    update public.invites i set revoked_at = now() where i.space_id = p_space and i.revoked_at is null;
end $$;

-- As in 0004, with room for the older keys.
create or replace function public.save_my_space_key(p_space uuid, p_wrapped_key bytea) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform private.count_call();
    if not private.is_member(p_space) then raise exception 'not_a_member'; end if;
    if octet_length(p_wrapped_key) not between 32 and 4096 then raise exception 'not_a_key'; end if;
    insert into public.space_keys (space_id, key_version, user_id, wrapped_key)
    select p_space, s.key_version, auth.uid(), p_wrapped_key from public.spaces s where s.id = p_space
    on conflict (space_id, key_version, user_id) do update set wrapped_key = excluded.wrapped_key;
end $$;

-- As in 0003, and the groups that go on get a new key.
create or replace function public.delete_my_account() returns void
language plpgsql security definer set search_path = '' as $$
declare v_space uuid;
begin
    if auth.uid() is null then raise exception 'not_signed_in'; end if;
    delete from public.spaces where created_by = auth.uid() and kind = 'personal';
    for v_space in
        select m.space_id from public.space_members m where m.user_id = auth.uid() order by m.space_id
    loop
        perform 1 from public.spaces s where s.id = v_space for update;
        if not exists (select 1 from public.space_members m
                       where m.space_id = v_space and m.user_id <> auth.uid() and m.status = 'active') then
            delete from public.spaces s where s.id = v_space;
            continue;
        end if;
        if not exists (select 1 from public.space_members m
                       where m.space_id = v_space and m.user_id <> auth.uid()
                         and m.status = 'active' and m.role = 'admin') then
            update public.space_members m set role = 'admin'
            where m.space_id = v_space and m.user_id = (
                select n.user_id from public.space_members n
                where n.space_id = v_space and n.user_id <> auth.uid() and n.status = 'active'
                order by n.joined_at, n.user_id limit 1);
        end if;
        perform private.lock_out(v_space, auth.uid());
    end loop;
    delete from auth.users where id = auth.uid();
end $$;

revoke execute on function private.lock_out(uuid, uuid) from public;
revoke execute on function public.my_spaces() from public, anon;
revoke execute on function public.space_public_keys(uuid) from public, anon;
revoke execute on function public.remove_member(uuid, uuid) from public, anon;
revoke execute on function public.leave_space(uuid) from public, anon;
revoke execute on function public.rotate_space_key(uuid, int, jsonb) from public, anon;
grant execute on function public.my_spaces() to authenticated;
grant execute on function public.space_public_keys(uuid) to authenticated;
grant execute on function public.remove_member(uuid, uuid) to authenticated;
grant execute on function public.leave_space(uuid) to authenticated;
grant execute on function public.rotate_space_key(uuid, int, jsonb) to authenticated;

commit;
