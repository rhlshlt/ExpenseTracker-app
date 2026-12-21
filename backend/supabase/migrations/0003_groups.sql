-- Expense Tracker server, step 3: groups, and limits against misuse.
--
-- Run once in Supabase after 0002_sync.sql. Tested automatically; see backend/supabase/tests.
--
-- A group is a space like the personal one, with its own key. Inviting and removing people comes in
-- later steps, so for now every group has one member.

begin;

-- How often each user called a saving function within the current minute.
create table private.usage (
    user_id  uuid primary key references auth.users (id) on delete cascade,
    minute   timestamptz not null,
    calls    int not null
);

create function private.count_call() returns void
language plpgsql security definer set search_path = '' as $$
declare v_calls int;
begin
    if auth.uid() is null then raise exception 'not_signed_in'; end if;
    insert into private.usage as u (user_id, minute, calls) values (auth.uid(), date_trunc('minute', now()), 1)
    on conflict (user_id) do update
        set calls = case when u.minute = excluded.minute then u.calls + 1 else 1 end, minute = excluded.minute
    returning calls into v_calls;
    -- One call saves up to 100 documents, so even a full upload stays far below this.
    if v_calls > 120 then raise exception 'too_many_requests'; end if;
end $$;

-- Everything the user is a member of, in one request: a phone sees at once which spaces changed. The
-- time lets phones with a wrong clock correct the times of their edits.
create function public.my_spaces()
returns table (id uuid, kind text, key_version int, last_seq bigint, server_time bigint)
language sql stable security invoker set search_path = '' as $$
    select s.id, s.kind, s.key_version, s.last_seq, (extract(epoch from now()) * 1000)::bigint
    from public.spaces s;
$$;

create function public.create_group_space(p_id uuid, p_wrapped_key bytea) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform private.count_call();
    -- One at a time for each user, so that the limit cannot be passed by asking many times at once.
    perform pg_advisory_xact_lock(hashtextextended(auth.uid()::text, 0));
    if (select count(*) from public.spaces where created_by = auth.uid() and kind = 'group') >= 50 then
        raise exception 'too_many_groups';
    end if;
    insert into public.spaces (id, kind, created_by) values (p_id, 'group', auth.uid());
    insert into public.space_members (space_id, user_id, role) values (p_id, auth.uid(), 'admin');
    insert into public.space_keys (space_id, key_version, user_id, wrapped_key)
    values (p_id, 1, auth.uid(), p_wrapped_key);
end $$;

-- As in 0002, with a limit on calls and on everything one user's spaces hold together.
create or replace function public.push_records(p_space uuid, p_key_version int, p_items jsonb)
returns table (record_id uuid, saved boolean, rev int)
language plpgsql security definer set search_path = '' as $$
declare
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
        select r.rev, octet_length(r.ciphertext) into v_rev, v_size
        from public.records r where r.space_id = p_space and r.record_id = v_id;
        v_rev  := coalesce(v_rev, 0);
        v_size := coalesce(v_size, 0);

        if v_rev <> (v_item ->> 'base')::int then
            record_id := v_id; saved := false; rev := v_rev;
            return next;
            continue;
        end if;

        v_space.last_seq    := v_space.last_seq + 1;
        v_space.total_bytes := v_space.total_bytes + octet_length(v_data) - v_size;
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

-- Groups with other people in them go on without the user. Everything else is deleted.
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
        elsif not exists (select 1 from public.space_members m
                          where m.space_id = v_space and m.user_id <> auth.uid()
                            and m.status = 'active' and m.role = 'admin') then
            -- A group always keeps an admin: the longest-standing member takes over.
            update public.space_members m set role = 'admin'
            where m.space_id = v_space and m.user_id = (
                select n.user_id from public.space_members n
                where n.space_id = v_space and n.user_id <> auth.uid() and n.status = 'active'
                order by n.joined_at, n.user_id limit 1);
        end if;
    end loop;
    delete from auth.users where id = auth.uid();
end $$;

revoke all on private.usage from public, anon, authenticated;
revoke execute on function private.count_call() from public;
revoke execute on function public.my_spaces() from public, anon;
revoke execute on function public.create_group_space(uuid, bytea) from public, anon;
grant execute on function public.my_spaces() to authenticated;
grant execute on function public.create_group_space(uuid, bytea) to authenticated;

commit;
