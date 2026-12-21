do $$
declare
    asha   constant uuid := '00000000-0000-4000-8000-00000000000a';
    bilal  constant uuid := '00000000-0000-4000-8000-00000000000b';
    chen   constant uuid := '00000000-0000-4000-8000-00000000000c';
    dev    constant uuid := '00000000-0000-4000-8000-00000000000d';
    trip   constant uuid := '00000000-0000-4000-8000-000000000001';
    solo   constant uuid := '00000000-0000-4000-8000-000000000002';
    doc    constant uuid := '00000000-0000-4000-8000-000000000003';
    invite constant uuid := '00000000-0000-4000-8000-000000000004';
    made   constant text := 'select public.create_group_space(%L, ''\x' || repeat('11', 40) || ''')';
    push   constant text := 'select * from public.push_records(%L, %s, %L)';
    item   constant text := format('[{"id": "%s", "base": 0, "data": "%s"}]', doc, repeat('aa', 40));
    rotate constant text := 'select public.rotate_space_key(%L, %s, %L)';
    remove constant text := 'select public.remove_member(%L, %L)';
    leave  constant text := 'select public.leave_space(%L)';
    keys   text;
    r      record;
    seen   int;
begin
    insert into auth.users (id) values (asha), (bilal), (chen), (dev);
    insert into public.account_keys (user_id, public_key, wrapped_private_key)
    select u, decode(repeat('5' || right(u::text, 1), 40), 'hex'), decode(repeat('66', 40), 'hex') from unnest(array[asha, bilal, chen, dev]) u;
    perform expect('creating a group', attempt('authenticated', asha, format(made, trip)), 'ok');
    insert into public.space_members (space_id, user_id, joined_at)
    values (trip, bilal, now() + interval '1 hour'), (trip, chen, now() + interval '2 hours');
    insert into public.space_keys (space_id, key_version, user_id, wrapped_key)
    values (trip, 1, bilal, decode(repeat('22', 40), 'hex')), (trip, 1, chen, decode(repeat('33', 40), 'hex'));
    insert into public.invites (id, space_id, token_hash, wrapped_keyring) values (invite, trip, sha256('x'), decode(repeat('cd', 40), 'hex'));

    -- Public keys, for members only
    perform set_config('test.user', bilal::text, true);
    select count(*) into seen from public.space_public_keys(trip);
    if seen <> 3 then raise exception 'a member sees % public keys', seen; end if;
    perform expect('a stranger asking for public keys', attempt('authenticated', dev, format('select * from public.space_public_keys(%L)', trip)), 'not_a_member');
    perform expect('public keys without signing in', attempt('anon', null, format('select * from public.space_public_keys(%L)', trip)), 'permission denied%');

    -- Nothing to replace yet
    keys := format('[{"user": "%s", "key": "%s"}, {"user": "%s", "key": "%s"}, {"user": "%s", "key": "%s"}]',
                   asha, repeat('a2', 70), bilal, repeat('b2', 70), chen, repeat('c2', 70));
    perform expect('a new key nobody asked for', attempt('authenticated', bilal, format(rotate, trip, 2, keys)), 'old_key');

    -- Only the admin removes, and not themselves
    perform expect('a member removing someone', attempt('authenticated', bilal, format(remove, trip, chen)), 'not_an_admin');
    perform expect('a stranger removing someone', attempt('authenticated', dev, format(remove, trip, chen)), 'not_an_admin');
    perform expect('the admin removing themselves', attempt('authenticated', asha, format(remove, trip, asha)), 'not_allowed');
    perform expect('removing', attempt('authenticated', asha, format(remove, trip, chen)), 'ok');
    perform expect('removing again', attempt('authenticated', asha, format(remove, trip, chen)), 'ok');
    if (select status from public.space_members where space_id = trip and user_id = chen) <> 'removed' then raise exception 'not removed'; end if;
    if exists (select 1 from public.space_keys where user_id = chen) then raise exception 'a removed member kept their key'; end if;
    if (select revoked_at is null from public.invites where id = invite) then raise exception 'invitations still work after removing'; end if;
    if not (select needs_new_key from public.spaces where id = trip) then raise exception 'no new key asked for'; end if;
    perform set_config('test.user', bilal::text, true);
    select * into r from public.my_spaces() where id = trip;
    if (r.key_version, r.needs_new_key) is distinct from (1, true) then raise exception 'members are not told about the new key: %', r; end if;
    perform set_config('test.user', chen::text, true);
    set local role authenticated;
    select (select count(*) from public.my_spaces()) + (select count(*) from public.records)
         + (select count(*) from public.space_keys) + (select count(*) from public.space_members) into seen;
    reset role;
    if seen <> 0 then raise exception 'a removed member still sees % rows', seen; end if;
    perform expect('a removed member replacing the key', attempt('authenticated', chen, format(rotate, trip, 2, keys)), 'not_a_member');

    -- The new key must reach exactly the members who are left
    perform expect('a key for a removed member', attempt('authenticated', bilal, format(rotate, trip, 2, keys)), 'members_changed');
    perform expect('a member left out', attempt('authenticated', bilal, format(rotate, trip, 2,
        format('[{"user": "%s", "key": "%s"}]', asha, repeat('a2', 70)))), 'members_changed');
    perform expect('the same member twice', attempt('authenticated', bilal, format(rotate, trip, 2,
        format('[{"user": "%s", "key": "%s"}, {"user": "%s", "key": "%s"}]', asha, repeat('a2', 70), asha, repeat('a2', 70)))), 'members_changed');
    keys := format('[{"user": "%s", "key": "%s"}, {"user": "%s", "key": "%s"}]', asha, repeat('a2', 70), bilal, repeat('b2', 70));
    perform expect('skipping a version', attempt('authenticated', bilal, format(rotate, trip, 3, keys)), 'old_key');
    perform expect('a key that is too big', attempt('authenticated', bilal, format(rotate, trip, 2,
        format('[{"user": "%s", "key": "%s"}, {"user": "%s", "key": "%s"}]', asha, repeat('a2', 4100), bilal, repeat('b2', 70)))), '%check constraint%');
    perform expect('saving with the key that is about to change', attempt('authenticated', bilal, format(push, trip, 1, item)), 'ok');
    perform expect('a new key', attempt('authenticated', bilal, format(rotate, trip, 2, keys)), 'ok');
    perform expect('the same new key from a second phone', attempt('authenticated', asha, format(rotate, trip, 2, keys)), 'old_key');
    select key_version, needs_new_key into r from public.spaces where id = trip;
    if (r.key_version, r.needs_new_key) is distinct from (2, false) then raise exception 'wrong group after a new key: %', r; end if;
    if (select string_agg(user_id::text || key_version, ',' order by user_id) from public.space_keys where space_id = trip)
       is distinct from asha::text || '2,' || bilal::text || '2' then
        raise exception 'wrong locked keys after a new key';
    end if;
    perform expect('saving with the old key', attempt('authenticated', bilal,
        format(push, trip, 1, format('[{"id": "%s", "base": 1, "data": "%s"}]', doc, repeat('bb', 40)))), 'old_key');
    perform expect('saving with the new key', attempt('authenticated', bilal,
        format(push, trip, 2, format('[{"id": "%s", "base": 1, "data": "%s"}]', doc, repeat('bb', 40)))), 'ok');
    perform expect('saving all keys after joining', attempt('authenticated', bilal,
        format('select public.save_my_space_key(%L, ''\x%s'')', trip, repeat('b3', 2000))), 'ok');

    -- Leaving: the admin goes, and the longest-standing member takes over
    perform expect('a stranger leaving', attempt('authenticated', dev, format(leave, trip)), 'ok');
    perform expect('the admin leaving', attempt('authenticated', asha, format(leave, trip)), 'ok');
    perform expect('leaving again', attempt('authenticated', asha, format(leave, trip)), 'ok');
    select string_agg(user_id::text || status || role, ',' order by user_id) into keys from public.space_members where space_id = trip;
    if keys is distinct from asha::text || 'leftmember,' || bilal::text || 'activeadmin,' || chen::text || 'removedmember' then
        raise exception 'wrong members after leaving: %', keys;
    end if;
    if exists (select 1 from public.space_keys where user_id = asha) then raise exception 'someone who left kept their key'; end if;
    if not (select needs_new_key from public.spaces where id = trip) then raise exception 'leaving asks for no new key'; end if;
    perform expect('someone who left saving', attempt('authenticated', asha,
        format(push, trip, 2, format('[{"id": "%s", "base": 2, "data": "%s"}]', doc, repeat('cc', 40)))), 'not_a_member');

    -- The last one to leave takes everything with them
    perform expect('the last member leaving', attempt('authenticated', bilal, format(leave, trip)), 'ok');
    if exists (select 1 from public.spaces where id = trip) or exists (select 1 from public.records where space_id = trip) then
        raise exception 'an empty group was kept';
    end if;

    -- No more than 100 keys: removing still works, without asking for a key
    perform expect('creating a second group', attempt('authenticated', asha, format(made, solo)), 'ok');
    insert into public.space_members (space_id, user_id) values (solo, bilal);
    update public.spaces set key_version = 100 where id = solo;
    perform expect('removing in a group with 100 keys', attempt('authenticated', asha, format(remove, solo, bilal)), 'ok');
    if (select needs_new_key from public.spaces where id = solo) then raise exception 'asked for key number 101'; end if;

    delete from auth.users;
    delete from public.spaces;
end $$;
