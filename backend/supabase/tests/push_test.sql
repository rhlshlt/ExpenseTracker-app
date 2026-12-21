do $$
declare
    asha   constant uuid := '00000000-0000-4000-8000-00000000000a';
    bilal  constant uuid := '00000000-0000-4000-8000-00000000000b';
    chen   constant uuid := '00000000-0000-4000-8000-00000000000c';
    trip   constant uuid := '00000000-0000-4000-8000-000000000001';
    save   constant text := 'select public.save_push_token(%L)';
    found_ text;
    seen   int;
begin
    insert into auth.users (id) values (asha), (bilal), (chen);
    perform expect('creating a group', attempt('authenticated', asha,
        format('select public.create_group_space(%L, ''\x%s'')', trip, repeat('11', 40))), 'ok');
    insert into public.space_members (space_id, user_id) values (trip, bilal), (trip, chen);

    -- Saving addresses
    perform expect('saving without signing in', attempt('anon', null, format(save, repeat('x', 30))), 'permission denied%');
    perform expect('saving an address', attempt('authenticated', asha, format(save, 'asha-phone-' || repeat('a', 20))), 'ok');
    perform expect('saving one that is too short', attempt('authenticated', asha, format(save, 'short')), '%check constraint%');
    perform expect('bilal saving', attempt('authenticated', bilal, format(save, 'bilal-phone-' || repeat('b', 20))), 'ok');
    perform expect('chen saving', attempt('authenticated', chen, format(save, 'chen-phone-' || repeat('c', 20))), 'ok');
    perform expect('reading addresses', attempt('authenticated', asha, 'select * from public.push_tokens'), 'permission denied%');
    perform expect('a member asking for targets', attempt('authenticated', asha,
        format('select * from public.push_targets(%L, %L)', trip, asha)), 'permission denied%');

    -- A phone that moves to another account goes with it
    perform expect('bilal taking over an address', attempt('authenticated', bilal, format(save, 'chen-phone-' || repeat('c', 20))), 'ok');
    if (select user_id from public.push_tokens where token like 'chen-phone%') <> bilal then raise exception 'the address did not move'; end if;
    update public.push_tokens set user_id = chen where token like 'chen-phone%';

    -- Everyone else in the group, once in 30 seconds
    select string_agg(token, ',' order by token) into found_ from public.push_targets(trip, asha);
    if found_ is distinct from 'bilal-phone-' || repeat('b', 20) || ',chen-phone-' || repeat('c', 20) then
        raise exception 'wrong targets: %', found_;
    end if;
    select count(*) into seen from public.push_targets(trip, bilal);
    if seen <> 0 then raise exception 'a busy group sent again within 30 seconds'; end if;
    update private.push_sent set sent_at = now() - interval '31 seconds';
    select count(*) into seen from public.push_targets(trip, bilal);
    if seen <> 2 then raise exception 'after 30 seconds % targets', seen; end if;

    -- Nobody outside, and nobody who left
    update private.push_sent set sent_at = now() - interval '1 hour';
    update public.space_members set status = 'left' where user_id = chen;
    select count(*) into seen from public.push_targets(trip, asha);
    if seen <> 1 then raise exception 'someone who left is still told: %', seen; end if;
    update private.push_sent set sent_at = now() - interval '1 hour';
    select count(*) into seen from public.push_targets(trip, chen);
    if seen <> 0 then raise exception 'someone who left can still send'; end if;

    -- Cleaning up
    perform expect('forgetting someone else''s address', attempt('authenticated', asha,
        format('select public.forget_push_token(%L)', 'bilal-phone-' || repeat('b', 20))), 'ok');
    if not exists (select 1 from public.push_tokens where user_id = bilal) then raise exception 'forgot another user''s address'; end if;
    perform expect('forgetting one''s own', attempt('authenticated', bilal,
        format('select public.forget_push_token(%L)', 'bilal-phone-' || repeat('b', 20))), 'ok');
    perform public.drop_push_tokens(array['asha-phone-' || repeat('a', 20)]);
    if exists (select 1 from public.push_tokens where user_id in (asha, bilal)) then raise exception 'addresses not removed'; end if;

    -- No more than 10 phones for each user
    perform set_config('test.user', asha::text, true);
    for i in 1..12 loop
        perform public.save_push_token('asha-phone-' || i || repeat('z', 20));
        update private.usage set calls = 0;
    end loop;
    if (select count(*) from public.push_tokens where user_id = asha) <> 10 then raise exception 'more than 10 phones kept'; end if;

    delete from auth.users;
    delete from public.spaces;
end $$;
