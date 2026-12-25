do $$
declare
    asha  constant uuid := '00000000-0000-4000-8000-00000000000a';
    bilal constant uuid := '00000000-0000-4000-8000-00000000000b';
    chen  constant uuid := '00000000-0000-4000-8000-00000000000c';
    trip  constant uuid := '00000000-0000-4000-8000-000000000001';
    solo  constant uuid := '00000000-0000-4000-8000-000000000002';
    doc   constant uuid := '00000000-0000-4000-8000-000000000003';
    made  constant text := 'select public.create_group_space(%L, ''\x' || repeat('11', 40) || ''')';
    push  constant text := 'select * from public.push_records(%L, 1, %L)';
    item  constant text := format('[{"id": "%s", "base": 0, "data": "%s"}]', doc, repeat('aa', 40));
    r     record;
    seen  int;
begin
    insert into auth.users (id) values (asha), (bilal), (chen);
    perform expect('creating a group', attempt('authenticated', asha, format(made, trip)), 'ok');
    perform expect('creating a second group', attempt('authenticated', asha, format(made, solo)), 'ok');
    perform expect('taking over an existing group', attempt('authenticated', bilal, format(made, trip)), '%spaces_pkey%');
    perform expect('creating without signing in', attempt('anon', null, format(made, gen_random_uuid())), 'permission denied%');
    perform expect('saving in a group', attempt('authenticated', asha, format(push, trip, item)), 'ok');

    -- Only what somebody is a member of
    perform set_config('test.user', asha::text, true);
    set local role authenticated;
    select count(*) into seen from public.my_spaces();
    select * into r from public.my_spaces() where id = trip;
    reset role;
    if seen <> 2 then raise exception 'the owner sees % spaces', seen; end if;
    if (r.kind, r.key_version, r.last_seq) is distinct from ('group', 1, 1::bigint) then raise exception 'wrong group: %', r; end if;
    if abs(r.server_time - extract(epoch from now()) * 1000) > 5000 then raise exception 'wrong time: %', r.server_time; end if;
    perform set_config('test.user', bilal::text, true);
    set local role authenticated;
    select (select count(*) from public.my_spaces()) + (select count(*) from public.records) into seen;
    reset role;
    if seen <> 0 then raise exception 'a stranger sees % rows of a group', seen; end if;
    perform expect('a stranger saving in a group', attempt('authenticated', bilal, format(push, trip, item)), 'not_a_member');
    perform expect('listing without signing in', attempt('anon', null, 'select * from public.my_spaces()'), 'permission denied%');

    -- Members, former members
    insert into public.space_members (space_id, user_id, joined_at) values (trip, bilal, now() + interval '1 hour'), (trip, chen, now() + interval '2 hours');
    insert into public.space_keys (space_id, key_version, user_id, wrapped_key) values (trip, 1, bilal, decode(repeat('22', 40), 'hex'));
    perform set_config('test.user', bilal::text, true);
    set local role authenticated;
    select count(*) into seen from public.space_keys;
    reset role;
    if seen <> 1 then raise exception 'a member sees % keys instead of their own', seen; end if;
    update public.space_members set status = 'removed' where space_id = trip and user_id = bilal;
    perform set_config('test.user', bilal::text, true);
    set local role authenticated;
    select (select count(*) from public.my_spaces()) + (select count(*) from public.records) + (select count(*) from public.space_keys) into seen;
    reset role;
    if seen <> 0 then raise exception 'a removed member still sees % rows', seen; end if;
    update public.space_members set status = 'active' where space_id = trip and user_id = bilal;

    -- Limits
    perform expect('going around the counter', attempt('authenticated', asha, 'delete from private.usage'), 'permission denied%');
    perform expect('calling the counter', attempt('authenticated', asha, 'select private.count_call()'), 'permission denied%');
    update private.usage set calls = 120, minute = date_trunc('minute', now()) where user_id = asha;
    perform expect('too many calls', attempt('authenticated', asha, format(push, trip, '[]')), 'too_many_requests');
    perform expect('another user is not affected', attempt('authenticated', bilal, format(push, trip, '[]')), 'ok');
    update private.usage set minute = minute - interval '1 minute' where user_id = asha;
    perform expect('a minute later', attempt('authenticated', asha, format(push, trip, '[]')), 'ok');

    update public.spaces set total_bytes = 6 * 1024 * 1024 where id = solo;
    update public.spaces set total_bytes = 45 * 1024 * 1024 / 10 where id = trip;
    perform expect('too much in all spaces together', attempt('authenticated', asha, format(push, trip, '[]')), 'space_full');
    update public.spaces set total_bytes = 0;
    -- A tiny record counts with the space its row takes, so that many of them cannot fill the server.
    update public.spaces set total_bytes = 10 * 1024 * 1024 - 100 where id = trip;
    perform expect('a tiny record in a full group', attempt('authenticated', asha, format(push, trip, replace(item, doc::text, gen_random_uuid()::text))), 'space_full');
    update public.spaces set total_bytes = 0;

    insert into public.spaces (id, kind, created_by) select gen_random_uuid(), 'group', chen from generate_series(1, 50);
    perform expect('too many groups', attempt('authenticated', chen, format(made, gen_random_uuid())), 'too_many_groups');

    -- Deleting an account
    perform expect('deleting the admin''s account', attempt('authenticated', asha, 'select public.delete_my_account()'), 'ok');
    if exists (select 1 from public.spaces where id = solo) then raise exception 'a group without people was left behind'; end if;
    if not exists (select 1 from public.records where space_id = trip) then raise exception 'the others lost their group'; end if;
    if (select array_agg(user_id order by user_id) from public.space_members where space_id = trip and role = 'admin')
       is distinct from array[bilal] then
        raise exception 'the group did not get the right new admin';
    end if;

    delete from auth.users;
    delete from public.spaces;
end $$;
