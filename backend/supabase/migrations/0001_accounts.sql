-- Expense Tracker server, step 1: accounts.
--
-- Run once in Supabase: SQL Editor > New query > paste everything > Run.
-- Tested automatically on every change; see backend/supabase/tests.

begin;

-- One row per user. The private key is locked with the recovery code before it leaves the phone,
-- so nobody can use it from here. Sign-in itself is handled by Supabase in auth.users.
create table public.account_keys (
    user_id              uuid primary key references auth.users (id) on delete cascade,
    public_key           bytea not null check (octet_length(public_key) between 32 and 1024),
    wrapped_private_key  bytea not null check (octet_length(wrapped_private_key) between 32 and 2048),
    recovery_version     int not null default 1,
    updated_at           timestamptz not null default now()
);

alter table public.account_keys enable row level security;

-- People can read only their own row, and can change it only through the function below.
revoke all on public.account_keys from anon, authenticated;
grant select on public.account_keys to authenticated;
create policy own_keys on public.account_keys for select to authenticated
    using (user_id = (select auth.uid()));

-- Saves the keys of a new account, or the same key locked with a new recovery code.
create function public.save_account_keys(p_public_key bytea, p_wrapped_private_key bytea) returns void
language plpgsql security definer set search_path = '' as $$
begin
    if auth.uid() is null then raise exception 'not_signed_in'; end if;
    insert into public.account_keys (user_id, public_key, wrapped_private_key)
    values (auth.uid(), p_public_key, p_wrapped_private_key)
    on conflict (user_id) do update
        set wrapped_private_key = excluded.wrapped_private_key,
            recovery_version    = public.account_keys.recovery_version + 1,
            updated_at          = now()
        -- A different key would make everything already stored unreadable.
        where public.account_keys.public_key = excluded.public_key;
    if not found then raise exception 'key_mismatch'; end if;
end $$;

-- Deletes the signed-in user. Everything that belongs to them goes with it.
create function public.delete_my_account() returns void
language plpgsql security definer set search_path = '' as $$
begin
    if auth.uid() is null then raise exception 'not_signed_in'; end if;
    delete from auth.users where id = auth.uid();
end $$;

-- Postgres lets everyone run new functions, so close that and allow only signed-in users.
revoke execute on function public.save_account_keys(bytea, bytea) from public, anon;
revoke execute on function public.delete_my_account() from public, anon;
grant execute on function public.save_account_keys(bytea, bytea) to authenticated;
grant execute on function public.delete_my_account() to authenticated;

commit;
