-- Who may change which group record (0008): owners, the group's own record, admins, roles.

create function pg_temp.push_as(p_user uuid, p_space uuid, p_items text)
returns table (record_id uuid, saved boolean, rev int, refused boolean)
language plpgsql as $$
begin
    perform set_config('test.user', p_user::text, true);
    set local role authenticated;
    return query select * from public.push_records(p_space, 1, p_items::jsonb);
    reset role;
end $$;

create function pg_temp.owners_as(p_user uuid, p_space uuid, p_items text) returns int
language plpgsql as $$
declare v_count int;
begin
    perform set_config('test.user', p_user::text, true);
    set local role authenticated;
    select count(*) into v_count from public.set_owners(p_space, p_items::jsonb);
    reset role;
    return v_count;
end $$;

do $$
declare
    asha   constant uuid := '00000000-0000-4000-8000-00000000000a';
    bilal  constant uuid := '00000000-0000-4000-8000-00000000000b';
    chen   constant uuid := '00000000-0000-4000-8000-00000000000c';
    dev    constant uuid := '00000000-0000-4000-8000-00000000000d';
    trip   constant uuid := '00000000-0000-4000-8000-000000000001';
    dinner constant uuid := '00000000-0000-4000-8000-000000000011';
    person constant uuid := '00000000-0000-4000-8000-000000000012';
    made   constant text := 'select public.create_group_space(%L, ''\x' || repeat('11', 40) || ''')';
    data   constant text := repeat('aa', 40);
    r      record;
    seen   int;
begin
    insert into auth.users (id) values (asha), (bilal), (chen), (dev);
    perform expect('creating a group', attempt('authenticated', asha, format(made, trip)), 'ok');
    insert into public.space_members (space_id, user_id, joined_at)
    values (trip, bilal, now() + interval '1 hour'), (trip, chen, now() + interval '2 hours');

    -- A new expense belongs to whoever saved it and the owners they name
    select * into r from pg_temp.push_as(bilal, trip,
        format('[{"id": "%s", "base": 0, "data": "%s", "owners": ["%s", "%s"]}]', dinner, data, chen, chen));
    if not r.saved or r.refused then raise exception 'saving a new expense: %', r; end if;
    if (select owners from public.records where record_id = dinner) is distinct from array[bilal, chen]
       and (select owners from public.records where record_id = dinner) is distinct from array[chen, bilal] then
        raise exception 'wrong owners: %', (select owners from public.records where record_id = dinner);
    end if;

    -- Owners may change it; the admin, who does not own it, may not
    select * into r from pg_temp.push_as(chen, trip, format('[{"id": "%s", "base": 1, "data": "%s"}]', dinner, data));
    if not r.saved or r.rev <> 2 then raise exception 'an owner changing it: %', r; end if;
    select * into r from pg_temp.push_as(asha, trip, format('[{"id": "%s", "base": 2, "data": "%s"}]', dinner, data));
    if r.saved or not r.refused or r.rev <> 2 then raise exception 'the admin changing an expense they do not own: %', r; end if;
    if (select rev from public.records where record_id = dinner) <> 2 then raise exception 'a refused change was saved'; end if;
    perform expect('a stranger changing it', attempt('authenticated', dev,
        format('select * from public.push_records(%L, 1, %L)', trip, format('[{"id": "%s", "base": 2, "data": "%s"}]', dinner, data))),
        'not_a_member');

    -- An owner replaces the owners when the people who paid change; the rest keep theirs
    select * into r from pg_temp.push_as(chen, trip,
        format('[{"id": "%s", "base": 2, "data": "%s", "owners": ["%s"]}]', dinner, data, chen));
    if not r.saved or (select owners from public.records where record_id = dinner) <> array[chen] then
        raise exception 'replacing the owners: %', (select owners from public.records where record_id = dinner);
    end if;
    select * into r from pg_temp.push_as(bilal, trip, format('[{"id": "%s", "base": 3, "data": "%s"}]', dinner, data));
    if r.saved or not r.refused then raise exception 'a former owner changing it: %', r; end if;
    select * into r from pg_temp.push_as(chen, trip,
        format('[{"id": "%s", "base": 3, "data": "%s", "owners": ["%s", "%s"]}]', dinner, data, bilal, chen));
    if not r.saved or cardinality((select owners from public.records where record_id = dinner)) <> 2 then
        raise exception 'adding an owner back: %', r;
    end if;

    -- Somebody else's change first is still an ordinary conflict, not a refusal
    select * into r from pg_temp.push_as(bilal, trip, format('[{"id": "%s", "base": 1, "data": "%s"}]', dinner, data));
    if r.saved or r.refused or r.rev <> 4 then raise exception 'an old version: %', r; end if;

    -- Records saved without owners, as older apps and lists of people do, stay open to everyone
    select * into r from pg_temp.push_as(chen, trip, format('[{"id": "%s", "base": 0, "data": "%s"}]', person, data));
    if not r.saved or (select owners from public.records where record_id = person) is not null then
        raise exception 'a record without owners: %', r;
    end if;
    select * into r from pg_temp.push_as(bilal, trip, format('[{"id": "%s", "base": 1, "data": "%s"}]', person, data));
    if not r.saved then raise exception 'changing an open record: %', r; end if;

    -- The group's own record: only admins
    select * into r from pg_temp.push_as(bilal, trip, format('[{"id": "%s", "base": 0, "data": "%s"}]', trip, data));
    if r.saved or not r.refused then raise exception 'a member creating the group record: %', r; end if;
    select * into r from pg_temp.push_as(asha, trip, format('[{"id": "%s", "base": 0, "data": "%s", "owners": ["%s"]}]', trip, data, bilal));
    if not r.saved then raise exception 'the admin creating the group record: %', r; end if;
    if (select owners from public.records where record_id = trip) is not null then raise exception 'the group record got owners'; end if;
    select * into r from pg_temp.push_as(bilal, trip, format('[{"id": "%s", "base": 1, "data": "%s"}]', trip, data));
    if r.saved or not r.refused then raise exception 'a member renaming the group: %', r; end if;
    select * into r from pg_temp.push_as(asha, trip, format('[{"id": "%s", "base": 1, "data": "%s"}]', trip, data));
    if not r.saved then raise exception 'the admin renaming the group: %', r; end if;

    -- Filling in owners from history: admins only, and only where there are none
    perform expect('a member listing records without owners',
        attempt('authenticated', bilal, format('select * from public.records_without_owners(%L)', trip)), 'not_an_admin');
    perform set_config('test.user', asha::text, true);
    set local role authenticated;
    select count(*) into seen from public.records_without_owners(trip);
    reset role;
    if seen <> 1 then raise exception 'records without owners: %', seen; end if;
    if pg_temp.owners_as(bilal, trip, format('[{"id": "%s", "owners": ["%s"]}]', person, bilal)) <> 0 then
        raise exception 'a member gave owners to an open record';
    end if;
    if pg_temp.owners_as(asha, trip, format('[{"id": "%s", "owners": ["%s"]}, {"id": "%s", "owners": ["%s"]}]', person, bilal, trip, bilal)) <> 1 then
        raise exception 'the admin could not fill in owners, or gave the group record owners';
    end if;
    if pg_temp.owners_as(chen, trip, format('[{"id": "%s", "owners": ["%s"]}]', person, chen)) <> 0 then
        raise exception 'someone who does not own a record changed its owners';
    end if;
    -- An owner adds someone, as when a guest who paid joins
    if pg_temp.owners_as(bilal, trip, format('[{"id": "%s", "owners": ["%s", "%s"]}]', person, bilal, chen)) <> 1 then
        raise exception 'an owner could not add an owner';
    end if;
    perform expect('owners that are not accounts',
        attempt('authenticated', bilal, format('select * from public.set_owners(%L, %L)', trip, format('[{"id": "%s", "owners": ["x"]}]', person))),
        '%invalid input syntax for type uuid%');
    perform expect('no owners at all',
        attempt('authenticated', bilal, format('select * from public.set_owners(%L, %L)', trip, format('[{"id": "%s", "owners": []}]', person))),
        'not_owners');
    perform expect('setting owners without signing in',
        attempt('anon', null, format('select * from public.set_owners(%L, %L)', trip, '[]')), 'permission denied%');

    -- The storage count includes the owners
    if (select total_bytes from public.spaces where id = trip) <>
       (select sum(octet_length(ciphertext) + 200 + 16 * coalesce(cardinality(owners), 0)) from public.records where space_id = trip) then
        raise exception 'storage counted wrongly';
    end if;

    -- When nobody who owns it is left, the admins look after it
    update public.space_members set status = 'removed' where space_id = trip and user_id in (bilal, chen);
    select * into r from pg_temp.push_as(asha, trip, format('[{"id": "%s", "base": 4, "data": "%s"}]', dinner, data));
    if not r.saved then raise exception 'the admin could not change a record whose owners all left: %', r; end if;
    update public.space_members set status = 'active' where space_id = trip and user_id in (bilal, chen);

    -- Roles
    perform set_config('test.user', bilal::text, true);
    select * into r from public.my_spaces() where id = trip;
    if r.role <> 'member' then raise exception 'a member is told they are %', r.role; end if;
    perform expect('a member making someone admin', attempt('authenticated', bilal, format('select public.set_role(%L, %L, %L)', trip, bilal, 'admin')), 'not_an_admin');
    perform expect('a role that does not exist', attempt('authenticated', asha, format('select public.set_role(%L, %L, %L)', trip, bilal, 'owner')), 'not_a_role');
    perform expect('making a stranger admin', attempt('authenticated', asha, format('select public.set_role(%L, %L, %L)', trip, dev, 'admin')), 'not_a_member');
    perform expect('making a member admin', attempt('authenticated', asha, format('select public.set_role(%L, %L, %L)', trip, bilal, 'admin')), 'ok');
    perform expect('the first admin stepping down', attempt('authenticated', asha, format('select public.set_role(%L, %L, %L)', trip, asha, 'member')), 'ok');
    perform expect('a former admin', attempt('authenticated', asha, format('select public.set_role(%L, %L, %L)', trip, asha, 'admin')), 'not_an_admin');
    perform expect('the last admin stepping down', attempt('authenticated', bilal, format('select public.set_role(%L, %L, %L)', trip, bilal, 'member')), 'last_admin');
    perform set_config('test.user', bilal::text, true);
    select * into r from public.my_spaces() where id = trip;
    if r.role <> 'admin' then raise exception 'a new admin is told they are %', r.role; end if;
    select * into r from pg_temp.push_as(asha, trip, format('[{"id": "%s", "base": 2, "data": "%s"}]', trip, data));
    if r.saved then raise exception 'a former admin renamed the group'; end if;

    delete from auth.users;
    delete from public.spaces;
end $$;
