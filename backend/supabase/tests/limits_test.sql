-- Limits on accounts and space (0012).
do $$
declare
    asha   constant uuid := '00000000-0000-4000-8000-00000000000a';
    bilal  constant uuid := '00000000-0000-4000-8000-00000000000b';
    chen   constant uuid := '00000000-0000-4000-8000-00000000000c';
    dev    constant uuid := '00000000-0000-4000-8000-00000000000d';
    trip   constant uuid := '00000000-0000-4000-8000-000000000001';
    invite constant uuid := '00000000-0000-4000-8000-000000000002';
    token  constant text := repeat('ab', 32);
    save   constant text := 'select public.save_account_keys(''\x' || repeat('11', 40) || ''', ''\x' || repeat('aa', 60) || ''')';
    guest  constant text := 'select public.save_account_keys(''\x' || repeat('11', 40) || ''', ''\x' || repeat('aa', 60) || ''', %L, %L)';
    push   constant text := 'select * from public.push_records(%L, 1, ''[]'')';
    normal private.limits%rowtype;
begin
    select * into normal from private.limits;
    if (normal.accounts, normal.invited_accounts) is distinct from (100, 150) then raise exception 'wrong limits: %', normal; end if;
    if exists (select 1 from public.account_keys) then raise exception 'another test left accounts behind'; end if;
    insert into auth.users (id) values (asha), (bilal), (chen), (dev);
    update private.limits set accounts = 1, invited_accounts = 2;

    -- The last place
    perform expect('the last place', attempt('authenticated', asha, save), 'ok');
    perform expect('one too many', attempt('authenticated', bilal, save), 'sync_full');
    if exists (select 1 from public.account_keys where user_id = bilal) then raise exception 'a refused account was saved'; end if;
    perform expect('a new code for an existing account', attempt('authenticated', asha, save), 'ok');

    -- Places kept for guests
    perform expect('creating a group', attempt('authenticated', asha,
        format('select public.create_group_space(%L, ''\x%s'')', trip, repeat('11', 40))), 'ok');
    perform expect('inviting', attempt('authenticated', asha, format('select public.create_invite(%L, %L, ''\x%s'', ''\x%s'', 10)',
        invite, trip, encode(sha256(decode(token, 'hex')), 'hex'), repeat('cd', 40))), 'ok');
    perform expect('a wrong token', attempt('authenticated', bilal, format(guest, invite, '\x' || repeat('ac', 32))), 'sync_full');
    perform expect('no token', attempt('authenticated', bilal, format(guest, invite, null)), 'sync_full');
    perform expect('no such invitation', attempt('authenticated', bilal, format(guest, gen_random_uuid(), '\x' || token)), 'sync_full');
    update public.invites set revoked_at = now() where id = invite;
    perform expect('a stopped invitation', attempt('authenticated', bilal, format(guest, invite, '\x' || token)), 'sync_full');
    update public.invites set revoked_at = null, expires_at = now() - interval '1 second' where id = invite;
    perform expect('an expired invitation', attempt('authenticated', bilal, format(guest, invite, '\x' || token)), 'sync_full');
    update public.invites set expires_at = now() + interval '1 day', use_count = 10 where id = invite;
    perform expect('a used up invitation', attempt('authenticated', bilal, format(guest, invite, '\x' || token)), 'sync_full');
    update public.invites set use_count = 0 where id = invite;
    perform expect('a guest', attempt('authenticated', bilal, format(guest, invite, '\x' || token)), 'ok');
    if (select use_count from public.invites where id = invite) <> 0 then raise exception 'taking a place used the invitation'; end if;
    perform expect('one guest too many', attempt('authenticated', chen, format(guest, invite, '\x' || token)), 'sync_full');

    -- Deleting an account gives its place back
    perform expect('deleting an account', attempt('authenticated', bilal, 'select public.delete_my_account()'), 'ok');
    perform expect('the place that became free', attempt('authenticated', chen, format(guest, invite, '\x' || token)), 'ok');

    -- A database that is nearly full takes nobody new, but serves everyone it has
    update private.limits set accounts = 100, invited_accounts = 150, stop_bytes = 0;
    perform expect('a new account in a full database', attempt('authenticated', dev, save), 'sync_full');
    perform expect('a guest in a full database', attempt('authenticated', dev, format(guest, invite, '\x' || token)), 'sync_full');
    perform expect('an existing account in a full database', attempt('authenticated', asha, save), 'ok');
    perform expect('saving in a full database', attempt('authenticated', asha, format(push, trip)), 'ok');
    if public.has_room() then raise exception 'a full database says it has room'; end if;
    update private.limits set stop_bytes = normal.stop_bytes;
    if not public.has_room() then raise exception 'an empty database says it is full'; end if;

    -- The space limit follows the table
    update public.spaces set total_bytes = 2000 where id = trip;
    update private.limits set account_bytes = 1999;
    perform expect('more than the limit', attempt('authenticated', asha, format(push, trip)), 'space_full');
    update private.limits set account_bytes = 2000;
    perform expect('exactly the limit', attempt('authenticated', asha, format(push, trip)), 'ok');

    -- Nobody sees or changes the limits; only yes or no is public
    perform expect('reading the limits', attempt('authenticated', asha, 'select * from private.limits'), 'permission denied%');
    perform expect('changing the limits', attempt('authenticated', asha, 'update private.limits set accounts = 9999, invited_accounts = 9999'), 'permission denied%');
    perform expect('asking for a place directly', attempt('authenticated', asha, 'select private.has_place(null, null)'), 'permission denied%');
    perform expect('a new account without signing in', attempt('anon', null, save), 'permission denied%');
    perform expect('asking for room without signing in', attempt('anon', null, 'select public.has_room()'), 'ok');

    update private.limits set accounts = normal.accounts, invited_accounts = normal.invited_accounts,
        account_bytes = normal.account_bytes, stop_bytes = normal.stop_bytes;
    delete from public.spaces;
    delete from auth.users;
end $$;
