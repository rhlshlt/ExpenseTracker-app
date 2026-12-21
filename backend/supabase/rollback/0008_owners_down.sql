-- Undoes 0008_owners.sql. Only if 0008 must be taken back; records keep their contents.
-- Phones with Version 2 then see every refusal disappear: everyone may change everything again.

begin;

lock table public.spaces, public.records in share row exclusive mode;

drop function public.set_role(uuid, uuid, text);
drop function public.set_owners(uuid, jsonb);
drop function public.records_without_owners(uuid);
drop function public.push_records(uuid, int, jsonb);
drop function private.may_change(uuid, uuid, uuid[]);

-- As in 0007.
create function public.push_records(p_space uuid, p_key_version int, p_items jsonb)
returns table (record_id uuid, saved boolean, rev int)
language plpgsql security definer set search_path = '' as $$
declare
    -- What Postgres needs for each record besides its contents: the other columns and two indexes.
    c_row constant int := 200;
    v_space public.spaces%rowtype;
    v_item  jsonb;
    v_id    uuid;
    v_data  bytea;
    v_rev   int;
    v_size  int;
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
        select r.rev, octet_length(r.ciphertext) + c_row into v_rev, v_size
        from public.records r where r.space_id = p_space and r.record_id = v_id;
        v_rev  := coalesce(v_rev, 0);
        v_size := coalesce(v_size, 0);

        if v_rev <> (v_item ->> 'base')::int then
            record_id := v_id; saved := false; rev := v_rev;
            return next;
            continue;
        end if;

        v_space.last_seq    := v_space.last_seq + 1;
        v_space.total_bytes := v_space.total_bytes + octet_length(v_data) + c_row - v_size;
        insert into public.records as r (space_id, record_id, rev, seq, key_version, author_id, ciphertext)
        values (p_space, v_id, v_rev + 1, v_space.last_seq, p_key_version, auth.uid(), v_data)
        on conflict on constraint records_pkey do update
            set rev = excluded.rev, seq = excluded.seq, key_version = excluded.key_version,
                author_id = excluded.author_id, ciphertext = excluded.ciphertext, updated_at = now();
        record_id := v_id; saved := true; rev := v_rev + 1;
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

-- As in 0005.
drop function public.my_spaces();
create function public.my_spaces()
returns table (id uuid, kind text, key_version int, last_seq bigint, server_time bigint, needs_new_key boolean)
language sql stable security invoker set search_path = '' as $$
    select s.id, s.kind, s.key_version, s.last_seq, (extract(epoch from now()) * 1000)::bigint, s.needs_new_key
    from public.spaces s;
$$;

alter table public.records drop column owners;
update public.spaces s set total_bytes =
    (select coalesce(sum(octet_length(r.ciphertext) + 200), 0) from public.records r where r.space_id = s.id);

revoke execute on function public.push_records(uuid, int, jsonb) from public, anon;
revoke execute on function public.my_spaces() from public, anon;
grant execute on function public.push_records(uuid, int, jsonb) to authenticated;
grant execute on function public.my_spaces() to authenticated;

commit;
