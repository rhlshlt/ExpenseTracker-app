do $$
declare
    asha  constant uuid := '00000000-0000-4000-8000-00000000000a';
    bilal constant uuid := '00000000-0000-4000-8000-00000000000b';
    space constant uuid := '00000000-0000-4000-8000-000000000001';
    doc   constant uuid := '00000000-0000-4000-8000-000000000002';
    made  constant text := format('select public.create_personal_space(%L, ''\x%s'')', space, repeat('11', 40));
    push  constant text := 'select * from public.push_records(%L, %s, %L)';
    item  constant text := '[{"id": "%s", "base": %s, "data": "%s"}]';
    v1    constant text := repeat('aa', 40);
    v2    constant text := repeat('bb', 50);
    r     record;
    seen  int;
begin
    insert into auth.users (id) values (asha), (bilal);
    perform expect('creating a space', attempt('authenticated', asha, made), 'ok');
    perform expect('a second personal space', attempt('authenticated', asha,
        format('select public.create_personal_space(%L, ''\x%s'')', gen_random_uuid(), repeat('11', 40))), '%spaces_one_personal%');

    -- Saving, and refusing to overwrite something newer
    perform set_config('test.user', asha::text, true);
    select * into r from public.push_records(space, 1, format(item, doc, 0, v1)::jsonb);
    if (r.saved, r.rev) is distinct from (true, 1) then raise exception 'first save failed: %', r; end if;
    select * into r from public.push_records(space, 1, format(item, doc, 0, v2)::jsonb);
    if (r.saved, r.rev) is distinct from (false, 1) then raise exception 'an old edit was accepted: %', r; end if;
    select * into r from public.push_records(space, 1, format(item, doc, 1, v2)::jsonb);
    if (r.saved, r.rev) is distinct from (true, 2) then raise exception 'second save failed: %', r; end if;
    if (select (encode(ciphertext, 'hex'), rev, seq) is distinct from (v2, 2, 2::bigint) from public.records where record_id = doc) then
        raise exception 'the newest version was not stored';
    end if;
    if (select (last_seq, total_bytes) is distinct from (2::bigint, 250::bigint) from public.spaces where id = space) then
        raise exception 'the space counters are wrong';
    end if;

    perform expect('an outdated key', attempt('authenticated', asha, format(push, space, 2, format(item, doc, 2, v1))), 'old_key');
    perform expect('a huge document', attempt('authenticated', asha, format(push, space, 1, format(item, doc, 2, repeat('aa', 65537)))), '%check constraint%');

    -- A stranger
    perform expect('a stranger saving', attempt('authenticated', bilal, format(push, space, 1, format(item, doc, 2, v1))), 'not_a_member');
    perform expect('saving to a space that does not exist', attempt('authenticated', bilal, format(push, gen_random_uuid(), 1, '[]')), 'not_a_member');
    perform set_config('test.user', bilal::text, true);
    set local role authenticated;
    select (select count(*) from public.spaces) + (select count(*) from public.space_members)
         + (select count(*) from public.space_keys) + (select count(*) from public.records) into seen;
    reset role;
    if seen <> 0 then raise exception 'a stranger can see % rows', seen; end if;
    perform set_config('test.user', asha::text, true);
    set local role authenticated;
    select count(*) into seen from public.records;
    reset role;
    if seen <> 1 then raise exception 'the owner cannot read their own records'; end if;

    -- Going around the functions
    perform expect('joining by hand', attempt('authenticated', bilal,
        format('insert into public.space_members (space_id, user_id) values (%L, %L)', space, bilal)), 'permission denied%');
    perform expect('changing a record directly', attempt('authenticated', asha, 'update public.records set rev = 9'), 'permission denied%');
    perform expect('deleting records directly', attempt('authenticated', asha, 'delete from public.records'), 'permission denied%');
    perform expect('reading without signing in', attempt('anon', null, 'select * from public.records'), 'permission denied%');
    perform expect('saving without signing in', attempt('anon', null, format(push, space, 1, '[]')), 'permission denied%');

    -- A member who was removed
    update public.space_members set status = 'removed' where space_id = space;
    perform expect('a removed member saving', attempt('authenticated', asha, format(push, space, 1, format(item, doc, 2, v1))), 'not_a_member');
    update public.space_members set status = 'active' where space_id = space;

    perform expect('deleting the account', attempt('authenticated', asha, 'select public.delete_my_account()'), 'ok');
    if exists (select 1 from public.spaces) or exists (select 1 from public.records) then
        raise exception 'personal data was left behind';
    end if;
    delete from auth.users;
end $$;
