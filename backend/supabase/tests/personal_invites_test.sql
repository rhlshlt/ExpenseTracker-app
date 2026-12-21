-- Personal invitations and stopping one link (0009).

do $$
declare
    asha   constant uuid := '00000000-0000-4000-8000-00000000000a';
    bilal  constant uuid := '00000000-0000-4000-8000-00000000000b';
    chen   constant uuid := '00000000-0000-4000-8000-00000000000c';
    dev    constant uuid := '00000000-0000-4000-8000-00000000000d';
    trip   constant uuid := '00000000-0000-4000-8000-000000000001';
    priya  constant uuid := '00000000-0000-4000-8000-0000000000f1';
    first_ constant uuid := '00000000-0000-4000-8000-000000000101';
    second constant uuid := '00000000-0000-4000-8000-000000000102';
    anyone constant uuid := '00000000-0000-4000-8000-000000000103';
    made   constant text := 'select public.create_group_space(%L, ''\x' || repeat('11', 40) || ''')';
    ring   constant bytea := decode(repeat('cd', 40), 'hex');
    seen   int;
    r      record;
begin
    insert into auth.users (id) values (asha), (bilal), (chen), (dev);
    perform expect('creating a group', attempt('authenticated', asha, format(made, trip)), 'ok');
    insert into public.space_members (space_id, user_id) values (trip, bilal);

    -- Only admins invite, personally or not
    perform expect('a member inviting someone personally', attempt('authenticated', bilal,
        format('select public.create_invite(%L, %L, %L, %L, 10, %L)', first_, trip, sha256('a'), ring, priya)), 'not_an_admin');

    -- A personal invitation works once, and a new one for the same person stops the older one
    perform set_config('test.user', asha::text, true);
    set local role authenticated;
    perform public.create_invite(first_, trip, sha256('a'), ring, 10, priya);
    perform public.create_invite(anyone, trip, sha256('c'), ring, 10);
    reset role;
    if (select max_uses from public.invites where id = first_) <> 1 then raise exception 'a personal invitation works more than once'; end if;
    perform set_config('test.user', asha::text, true);
    set local role authenticated;
    perform public.create_invite(second, trip, sha256('b'), ring, 10, priya);
    reset role;
    if (select revoked_at is null from public.invites where id = first_) then raise exception 'the older personal invitation still works'; end if;
    if (select revoked_at is not null from public.invites where id = anyone) then raise exception 'another invitation was stopped'; end if;

    -- Open invitations: admins only, and only those that still work
    perform expect('a member listing invitations', attempt('authenticated', bilal, format('select * from public.open_invites(%L)', trip)), 'not_an_admin');
    perform set_config('test.user', asha::text, true);
    set local role authenticated;
    select count(*) into seen from public.open_invites(trip);
    select * into r from public.open_invites(trip) o where o.id = second;
    reset role;
    if seen <> 2 then raise exception 'open invitations: %', seen; end if;
    if r.for_member <> priya or r.uses_left <> 1 then raise exception 'the personal invitation is listed as %', r; end if;

    -- Priya joins with it; then it is used up
    perform expect('joining with the personal invitation', attempt('authenticated', chen,
        format('select * from public.accept_invite(%L, %L)', second, 'b')), 'ok');
    perform expect('someone else with the same link', attempt('authenticated', dev,
        format('select * from public.accept_invite(%L, %L)', second, 'b')), 'invite_not_valid');
    perform set_config('test.user', asha::text, true);
    set local role authenticated;
    select count(*) into seen from public.open_invites(trip);
    reset role;
    if seen <> 1 then raise exception 'a used invitation is still listed'; end if;

    -- Stopping one link leaves the rest
    perform expect('a member stopping a link', attempt('authenticated', bilal, format('select public.revoke_invite(%L, %L)', trip, anyone)), 'not_an_admin');
    perform expect('stopping one link', attempt('authenticated', asha, format('select public.revoke_invite(%L, %L)', trip, anyone)), 'ok');
    perform expect('joining with a stopped link', attempt('authenticated', dev,
        format('select * from public.accept_invite(%L, %L)', anyone, 'c')), 'invite_not_valid');
    perform expect('listing without signing in', attempt('anon', null, format('select * from public.open_invites(%L)', trip)), 'permission denied%');

    delete from auth.users;
    delete from public.spaces;
end $$;
