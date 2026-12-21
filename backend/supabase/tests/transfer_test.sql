-- Adding a phone from a phone the user already has (0011).

create function pg_temp.take_as(p_user uuid, p_id uuid) returns bytea
language plpgsql as $$
declare v_key bytea;
begin
    perform set_config('test.user', p_user::text, true);
    set local role authenticated;
    v_key := public.take_transfer(p_id);
    reset role;
    return v_key;
end $$;

do $$
declare
    asha    constant uuid := '00000000-0000-4000-8000-00000000000a';
    bilal   constant uuid := '00000000-0000-4000-8000-00000000000b';
    first_  constant uuid := '00000000-0000-4000-8000-000000000201';
    second  constant uuid := '00000000-0000-4000-8000-000000000202';
    start   constant text := 'select public.start_transfer(%L, ''\x' || repeat('11', 32) || ''')';
    give    constant text := 'select public.complete_transfer(%L, ''\x' || repeat('22', 40) || ''')';
    v_key   bytea;
begin
    insert into auth.users (id) values (asha), (bilal);

    -- The new phone starts; nothing has arrived yet
    perform expect('starting', attempt('authenticated', asha, format(start, first_)), 'ok');
    if pg_temp.take_as(asha, first_) is not null then raise exception 'a key before it was sent'; end if;

    -- Another account can neither send nor take it
    perform expect('another account sending', attempt('authenticated', bilal, format(give, first_)), 'transfer_not_valid');
    perform expect('another account taking', attempt('authenticated', bilal, format('select public.take_transfer(%L)', first_)), 'transfer_not_valid');

    -- The old phone sends it once; the new phone takes it once
    perform expect('sending', attempt('authenticated', asha, format(give, first_)), 'ok');
    perform expect('sending twice', attempt('authenticated', asha, format(give, first_)), 'transfer_not_valid');
    v_key := pg_temp.take_as(asha, first_);
    if v_key is distinct from decode(repeat('22', 40), 'hex') then raise exception 'wrong key taken: %', v_key; end if;
    perform expect('taking twice', attempt('authenticated', asha, format('select public.take_transfer(%L)', first_)), 'transfer_not_valid');
    if exists (select 1 from public.key_transfers) then raise exception 'a finished transfer was kept'; end if;

    -- A new start ends the older one; an expired one is refused
    perform expect('starting again', attempt('authenticated', asha, format(start, first_)), 'ok');
    perform expect('starting a second', attempt('authenticated', asha, format(start, second)), 'ok');
    perform expect('sending to the older one', attempt('authenticated', asha, format(give, first_)), 'transfer_not_valid');
    update public.key_transfers set expires_at = now() - interval '1 second' where id = second;
    perform expect('sending after 10 minutes', attempt('authenticated', asha, format(give, second)), 'transfer_not_valid');

    -- Nobody reads the table directly, and nothing works without signing in
    perform expect('reading transfers', attempt('authenticated', asha, 'select * from public.key_transfers'), 'permission denied%');
    perform expect('starting without signing in', attempt('anon', null, format(start, second)), 'permission denied%');

    delete from auth.users;
    delete from public.key_transfers;
end $$;
