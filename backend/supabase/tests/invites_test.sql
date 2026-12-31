do $$
declare
    asha   constant uuid := '00000000-0000-4000-8000-00000000000a';
    bilal  constant uuid := '00000000-0000-4000-8000-00000000000b';
    chen   constant uuid := '00000000-0000-4000-8000-00000000000c';
    dev    constant uuid := '00000000-0000-4000-8000-00000000000d';
    trip   constant uuid := '00000000-0000-4000-8000-000000000001';
    invite constant uuid := '00000000-0000-4000-8000-000000000002';
    token  constant text := repeat('ab', 32);
    ring   constant text := repeat('cd', 40);
    make   constant text := 'select public.create_invite(%L, %L, ''\x%s'', ''\x%s'', %s)';
    peek   constant text := 'select * from public.peek_invite(%L, ''\x%s'')';
    accept constant text := 'select * from public.accept_invite(%L, ''\x%s'')';
    save   constant text := 'select public.save_my_space_key(%L, ''\x%s'')';
    r      record;
    seen   int;
begin
    insert into auth.users (id) values (asha), (bilal), (chen), (dev);
    perform expect('creating a group', attempt('authenticated', asha,
        format('select public.create_group_space(%L, ''\x%s'')', trip, repeat('11', 40))), 'ok');
    perform expect('a stranger inviting', attempt('authenticated', bilal,
        format(make, gen_random_uuid(), trip, encode(sha256(decode(token, 'hex')), 'hex'), ring, 10)), 'not_an_admin');
    perform expect('inviting', attempt('authenticated', asha,
        format(make, invite, trip, encode(sha256(decode(token, 'hex')), 'hex'), ring, 2)), 'ok');

    -- Nobody reads invitations directly
    perform expect('reading invitations', attempt('authenticated', asha, 'select * from public.invites'), 'permission denied%');
    perform expect('peeking without signing in', attempt('anon', null, format(peek, invite, token)), 'permission denied%');

    -- Looking does not join
    perform set_config('test.user', bilal::text, true);
    select * into r from public.peek_invite(invite, decode(token, 'hex'));
    if (r.space_id, encode(r.wrapped_keyring, 'hex')) is distinct from (trip, ring) then raise exception 'wrong invitation: %', r; end if;
    if exists (select 1 from public.space_members where user_id = bilal) then raise exception 'looking joined the group'; end if;
    perform expect('a wrong token', attempt('authenticated', bilal, format(peek, invite, repeat('ac', 32))), 'invite_not_valid');
    perform expect('an invitation that does not exist', attempt('authenticated', bilal, format(peek, gen_random_uuid(), token)), 'invite_not_valid');
    perform expect('joining with a wrong token', attempt('authenticated', bilal, format(accept, invite, repeat('ac', 32))), 'invite_not_valid');
    perform expect('looking without a token', attempt('authenticated', bilal, format('select * from public.peek_invite(%L, null)', invite)), 'invite_not_valid');
    perform expect('joining without a token', attempt('authenticated', bilal, format('select * from public.accept_invite(%L, null)', invite)), 'invite_not_valid');
    if exists (select 1 from public.space_members where user_id = bilal) then raise exception 'joined without the right token'; end if;
    perform expect('saving a key before joining', attempt('authenticated', bilal, format(save, trip, repeat('22', 40))), 'not_a_member');

    -- Joining
    perform expect('joining', attempt('authenticated', bilal, format(accept, invite, token)), 'ok');
    perform expect('joining again', attempt('authenticated', bilal, format(accept, invite, token)), 'ok');
    perform expect('saving the key', attempt('authenticated', bilal, format(save, trip, repeat('22', 40))), 'ok');
    perform expect('saving something that is not a key', attempt('authenticated', bilal, format(save, trip, '22')), 'not_a_key');
    if (select (role, status) is distinct from ('member', 'active') from public.space_members where space_id = trip and user_id = bilal) then
        raise exception 'the new member was not added correctly';
    end if;
    if (select use_count from public.invites where id = invite) <> 1 then raise exception 'joining twice used the invitation twice'; end if;
    perform set_config('test.user', bilal::text, true);
    set local role authenticated;
    select count(*) into seen from public.space_keys;
    reset role;
    if seen <> 1 then raise exception 'the new member sees % keys', seen; end if;
    perform expect('a member who is not an admin inviting', attempt('authenticated', bilal,
        format(make, gen_random_uuid(), trip, encode(sha256(decode(token, 'hex')), 'hex'), ring, 10)), 'not_an_admin');
    perform expect('a member who is not an admin stopping invitations', attempt('authenticated', bilal,
        format('select public.revoke_invites(%L)', trip)), 'not_an_admin');

    -- Used up, expired, stopped
    perform expect('the second person', attempt('authenticated', chen, format(accept, invite, token)), 'ok');
    perform expect('one person too many', attempt('authenticated', dev, format(accept, invite, token)), 'invite_not_valid');
    perform expect('looking at a used-up invitation', attempt('authenticated', dev, format(peek, invite, token)), 'invite_not_valid');
    update public.invites set max_uses = 10, expires_at = now() - interval '1 second';
    perform expect('an expired invitation', attempt('authenticated', dev, format(accept, invite, token)), 'invite_not_valid');
    update public.invites set expires_at = now() + interval '1 day';
    perform expect('stopping invitations', attempt('authenticated', asha, format('select public.revoke_invites(%L)', trip)), 'ok');
    perform expect('a stopped invitation', attempt('authenticated', dev, format(accept, invite, token)), 'invite_not_valid');

    -- Someone who was removed needs a new invitation, and comes back as a member
    update public.invites set revoked_at = null;
    update public.space_members set status = 'removed' where user_id = chen;
    perform expect('a removed member', attempt('authenticated', chen, format(accept, invite, token)), 'ok');
    if (select (role, status) is distinct from ('member', 'active') from public.space_members where space_id = trip and user_id = chen) then
        raise exception 'a removed member did not come back correctly';
    end if;

    -- Limits
    perform expect('too many uses', attempt('authenticated', asha,
        format(make, gen_random_uuid(), trip, encode(sha256(decode(token, 'hex')), 'hex'), ring, 500)), '%check constraint%');
    perform set_config('test.user', asha::text, true);
    -- One is still open from above, so 19 more reach the limit of 20.
    for i in 1..19 loop
        perform public.create_invite(gen_random_uuid(), trip, sha256(decode(token, 'hex')), decode(ring, 'hex'), 10);
        update private.usage set calls = 0;
    end loop;
    perform expect('too many invitations', attempt('authenticated', asha,
        format(make, gen_random_uuid(), trip, encode(sha256(decode(token, 'hex')), 'hex'), ring, 10)), 'too_many_invites');
    -- Failed calls leave no count behind, so this user may not have one yet.
    insert into private.usage (user_id, minute, calls) values (dev, date_trunc('minute', now()), 120)
    on conflict (user_id) do update set calls = 120, minute = excluded.minute;
    perform expect('guessing too often', attempt('authenticated', dev, format(peek, invite, token)), 'too_many_requests');

    delete from auth.users;
    delete from public.spaces;
end $$;
