do $$
declare
    asha  constant uuid := '00000000-0000-4000-8000-00000000000a';
    bilal constant uuid := '00000000-0000-4000-8000-00000000000b';
    key1  constant text := repeat('11', 40);
    key2  constant text := repeat('22', 40);
    lock1 constant text := repeat('aa', 60);
    lock2 constant text := repeat('bb', 60);
    save  constant text := 'select public.save_account_keys(''\x%s'', ''\x%s'')';
    seen  int;
begin
    insert into auth.users (id) values (asha), (bilal);

    perform expect('saving new keys', attempt('authenticated', asha, format(save, key1, lock1)), 'ok');
    perform expect('a new recovery code', attempt('authenticated', asha, format(save, key1, lock2)), 'ok');
    perform expect('replacing the key itself', attempt('authenticated', asha, format(save, key2, lock2)), 'key_mismatch');
    if (select (recovery_version, encode(wrapped_private_key, 'hex')) is distinct from (2, lock2)
        from public.account_keys where user_id = asha) then
        raise exception 'the new recovery code was not stored correctly';
    end if;
    perform expect('a key that is far too short', attempt('authenticated', bilal, format(save, '11', lock1)), '%check constraint%');

    -- Reading
    perform set_config('test.user', bilal::text, true);
    set local role authenticated;
    select count(*) into seen from public.account_keys;
    reset role;
    if seen <> 0 then raise exception 'a stranger can read somebody else''s keys'; end if;
    perform set_config('test.user', asha::text, true);
    set local role authenticated;
    select count(*) into seen from public.account_keys;
    reset role;
    if seen <> 1 then raise exception 'the owner cannot read their own keys'; end if;
    perform expect('reading without signing in', attempt('anon', null, 'select * from public.account_keys'), 'permission denied%');

    -- Going around the functions
    perform expect('direct insert', attempt('authenticated', bilal,
        format('insert into public.account_keys values (%L, ''\x%s'', ''\x%s'')', bilal, key1, lock1)), 'permission denied%');
    perform expect('direct update', attempt('authenticated', asha, 'update public.account_keys set recovery_version = 9'), 'permission denied%');
    perform expect('direct delete', attempt('authenticated', asha, 'delete from public.account_keys'), 'permission denied%');
    perform expect('saving without signing in', attempt('anon', null, format(save, key1, lock1)), 'permission denied%');
    perform expect('deleting without signing in', attempt('anon', null, 'select public.delete_my_account()'), 'permission denied%');
    perform expect('a session without a user', attempt('authenticated', null, 'select public.delete_my_account()'), 'not_signed_in');

    -- Deleting
    perform expect('deleting an account', attempt('authenticated', asha, 'select public.delete_my_account()'), 'ok');
    if exists (select 1 from public.account_keys where user_id = asha) then raise exception 'keys were left behind'; end if;
    if not exists (select 1 from auth.users where id = bilal) then raise exception 'another account was deleted'; end if;
    delete from auth.users;
end $$;
