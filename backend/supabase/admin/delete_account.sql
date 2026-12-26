-- Deletes one account for somebody who asked for it by email and cannot use the app. It does the same
-- as "Delete account" in the app. Do not use "Delete user" in the Supabase dashboard instead: that
-- leaves the person's own encrypted entries behind.
--
-- This cannot be undone. Only for a request sent from the account's own address.
-- Supabase: SQL Editor > New query > paste everything > write the address between the quotes > Run.
-- Do not save the query afterwards, because it contains the address.

do $$
declare
    v_email constant text := 'WRITE-THE-ADDRESS-HERE';
    v_users uuid[];
begin
    select array_agg(u.id) into v_users from auth.users u where lower(u.email) = lower(trim(v_email));
    if coalesce(cardinality(v_users), 0) <> 1 then
        raise exception 'Found % accounts with this address. Nothing was deleted.', coalesce(cardinality(v_users), 0);
    end if;
    -- Act as this person until the end of this block, as the app does.
    perform set_config('request.jwt.claims', json_build_object('sub', v_users[1])::text, true);
    if auth.uid() is distinct from v_users[1] then
        raise exception 'Could not act as this account. Nothing was deleted.';
    end if;
    perform public.delete_my_account();
end $$;
