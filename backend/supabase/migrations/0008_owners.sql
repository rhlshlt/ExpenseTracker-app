-- Expense Tracker server, step 8 (Version 2, phase 1): who may change a group's records, and roles.
--
-- Run once in Supabase after 0007_storage.sql. Tested automatically; see backend/supabase/tests.
-- Undo with rollback/0008_owners_down.sql (kept outside migrations/, so it never runs by accident).
--
-- The server cannot read records, so the phone that creates an expense says which accounts own it:
-- whoever added it and whoever paid. Only they may change or delete it afterwards. The server learns
-- which accounts own which record, never what is in it. Records without owners stay open to every
-- member: records saved before this step, people and group lists, and anything an older app saves.
--
-- The group's own record (same ID as the group: name, icon, settings) may only be changed by admins.

begin;

-- Nobody can save while the function is replaced.
lock table public.spaces, public.records in share row exclusive mode;

alter table public.records add column owners uuid[];
alter table public.records add constraint records_owners_check
    check (owners is null or cardinality(owners) between 1 and 100);

-- True if the caller may change a record that already exists. Call with the space locked.
create function private.may_change(p_space uuid, p_record uuid, p_owners uuid[]) returns boolean
language sql stable security definer set search_path = '' as $$
    select case
        -- The group's name and settings.
        when p_record = p_space then private.is_admin(p_space)
        when p_owners is null then true
        when (select auth.uid()) = any (p_owners)
             and private.is_member(p_space) then true
        -- Nobody who owns it is still in the group: the admins look after it.
        when not exists (select 1 from public.space_members m
                         where m.space_id = p_space and m.status = 'active' and m.user_id = any (p_owners))
            then private.is_admin(p_space)
        else false
    end;
$$;

-- As in 0007. Each item may carry "owners": a list of user IDs. For a new record the caller is always
-- added. For a record that has owners, someone who may change it may also replace them, as when the
-- people who paid change. Records without owners keep none; only set_owners gives them some. A refused change comes back with saved = false and refused = true;
-- older apps do not read "refused" and treat it like a change somebody else made first.
drop function public.push_records(uuid, int, jsonb);
create function public.push_records(p_space uuid, p_key_version int, p_items jsonb)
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

    -- Protects the free 500 MB: 50 MB for one space, and 100 MB for all spaces one user created.
    if v_space.total_bytes > 50 * 1024 * 1024
       or v_space.total_bytes + (select coalesce(sum(s.total_bytes), 0) from public.spaces s
                                 where s.created_by = v_space.created_by and s.id <> p_space) > 100 * 1024 * 1024 then
        raise exception 'space_full';
    end if;
    update public.spaces s set last_seq = v_space.last_seq, total_bytes = v_space.total_bytes where s.id = p_space;
end $$;

-- Group records that nobody owns yet. Lets an admin's phone fill in owners from the group's history.
create function public.records_without_owners(p_space uuid)
returns setof uuid
language plpgsql stable security definer set search_path = '' as $$
begin
    perform private.count_call();
    if not private.is_admin(p_space) then raise exception 'not_an_admin'; end if;
    return query select r.record_id from public.records r
                 where r.space_id = p_space and r.owners is null and r.record_id <> p_space
                 order by r.record_id;
end $$;

-- Sets the owners of up to 100 records: [{"id": uuid, "owners": [uuid, ...]}, ...]. A record without
-- owners only an admin may give them. Otherwise only someone who may change the record. Returns the
-- records that were changed.
create function public.set_owners(p_space uuid, p_items jsonb)
returns setof uuid
language plpgsql security definer set search_path = '' as $$
declare
    v_item   jsonb;
    v_id     uuid;
    v_now    uuid[];
    v_new    uuid[];
begin
    perform private.count_call();
    perform 1 from public.spaces s where s.id = p_space and s.kind = 'group' for update;
    if not found or not private.is_member(p_space) then raise exception 'not_a_member'; end if;
    if jsonb_typeof(p_items) <> 'array' or jsonb_array_length(p_items) > 100 then raise exception 'too_many_records'; end if;

    for v_item in select * from jsonb_array_elements(p_items) loop
        v_id := (v_item ->> 'id')::uuid;
        select r.owners into v_now from public.records r where r.space_id = p_space and r.record_id = v_id;
        if not found or v_id = p_space then continue; end if;
        if v_now is null and not private.is_admin(p_space) then continue; end if;
        if v_now is not null and not private.may_change(p_space, v_id, v_now) then continue; end if;
        select array_agg(distinct o) into v_new from (
            select (jsonb_array_elements_text(v_item -> 'owners'))::uuid as o) given;
        if v_new is null or cardinality(v_new) > 100 then raise exception 'not_owners'; end if;
        update public.records r set owners = v_new where r.space_id = p_space and r.record_id = v_id;
        update public.spaces s set total_bytes = s.total_bytes
            + 16 * (cardinality(v_new) - coalesce(cardinality(v_now), 0)) where s.id = p_space;
        return next v_id;
    end loop;
end $$;

-- Makes a member an admin, or an admin a member. A group always keeps an admin.
create function public.set_role(p_space uuid, p_user uuid, p_role text) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform private.count_call();
    perform 1 from public.spaces s where s.id = p_space and s.kind = 'group' for update;
    if not found or not private.is_admin(p_space) then raise exception 'not_an_admin'; end if;
    if p_role not in ('admin', 'member') then raise exception 'not_a_role'; end if;
    update public.space_members m set role = p_role
    where m.space_id = p_space and m.user_id = p_user and m.status = 'active';
    if not found then raise exception 'not_a_member'; end if;
    if not exists (select 1 from public.space_members m
                   where m.space_id = p_space and m.status = 'active' and m.role = 'admin') then
        raise exception 'last_admin';
    end if;
end $$;

-- As in 0005, and also says whether the user is an admin, so the app can show what they may change.
drop function public.my_spaces();
create function public.my_spaces()
returns table (id uuid, kind text, key_version int, last_seq bigint, server_time bigint, needs_new_key boolean, role text)
language sql stable security invoker set search_path = '' as $$
    select s.id, s.kind, s.key_version, s.last_seq, (extract(epoch from now()) * 1000)::bigint, s.needs_new_key,
           (select m.role from public.space_members m where m.space_id = s.id and m.user_id = (select auth.uid()))
    from public.spaces s;
$$;

revoke execute on function private.may_change(uuid, uuid, uuid[]) from public;
revoke execute on function public.push_records(uuid, int, jsonb) from public, anon;
revoke execute on function public.records_without_owners(uuid) from public, anon;
revoke execute on function public.set_owners(uuid, jsonb) from public, anon;
revoke execute on function public.set_role(uuid, uuid, text) from public, anon;
revoke execute on function public.my_spaces() from public, anon;
grant execute on function private.may_change(uuid, uuid, uuid[]) to authenticated;
grant execute on function public.push_records(uuid, int, jsonb) to authenticated;
grant execute on function public.records_without_owners(uuid) to authenticated;
grant execute on function public.set_owners(uuid, jsonb) to authenticated;
grant execute on function public.set_role(uuid, uuid, text) to authenticated;
grant execute on function public.my_spaces() to authenticated;

commit;
