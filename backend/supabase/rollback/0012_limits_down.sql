-- Undoes 0012_limits.sql. Accounts are then no longer limited, and each may use 100 MB again.

begin;

drop function public.save_account_keys(bytea, bytea, uuid, bytea);
drop function private.has_place(uuid, bytea);
drop function public.has_room();

-- As in 0001.
create function public.save_account_keys(p_public_key bytea, p_wrapped_private_key bytea) returns void
language plpgsql security definer set search_path = '' as $$
begin
    if auth.uid() is null then raise exception 'not_signed_in'; end if;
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

-- As in 0008.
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

    -- Protects the free 500 MB: 50 MB for one space, and 100 MB for all spaces one user created.
    if v_space.total_bytes > 50 * 1024 * 1024
       or v_space.total_bytes + (select coalesce(sum(s.total_bytes), 0) from public.spaces s
                                 where s.created_by = v_space.created_by and s.id <> p_space) > 100 * 1024 * 1024 then
        raise exception 'space_full';
    end if;
    update public.spaces s set last_seq = v_space.last_seq, total_bytes = v_space.total_bytes where s.id = p_space;
end $$;

drop table private.limits;

revoke execute on function public.save_account_keys(bytea, bytea) from public, anon;
grant execute on function public.save_account_keys(bytea, bytea) to authenticated;

commit;
