-- Expense Tracker server, step 11 (Version 2, phase 5): adding a phone from a phone the user already has.
--
-- Run once in Supabase after 0010_read_write.sql. Tested automatically; see backend/supabase/tests.
-- Undo with rollback/0011_key_transfers_down.sql.
--
-- The new phone makes a one-time key pair and shows its public half as a QR code. The old phone scans
-- it and sends the account key locked with it. The server only passes the locked key on: it cannot
-- open it, and because the public key travels from screen to camera, it cannot swap in its own.
-- A transfer works only within one Google account, only once, and for 10 minutes.

begin;

create table public.key_transfers (
    id          uuid primary key,
    user_id     uuid not null references auth.users (id) on delete cascade,
    public_key  bytea not null check (octet_length(public_key) between 32 and 1024),
    locked_key  bytea check (octet_length(locked_key) between 28 and 4096),
    expires_at  timestamptz not null default now() + interval '10 minutes'
);

-- Only the functions below touch it.
alter table public.key_transfers enable row level security;
revoke all on public.key_transfers from anon, authenticated;

-- The new phone starts. Any earlier transfer of this user ends, and so do expired ones of anybody.
create function public.start_transfer(p_id uuid, p_public_key bytea) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform private.count_call();
    delete from public.key_transfers t where t.user_id = auth.uid() or t.expires_at < now();
    insert into public.key_transfers (id, user_id, public_key) values (p_id, auth.uid(), p_public_key);
end $$;

-- The old phone, signed in to the same account, hands over the locked key.
create function public.complete_transfer(p_id uuid, p_locked_key bytea) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform private.count_call();
    update public.key_transfers t set locked_key = p_locked_key
    where t.id = p_id and t.user_id = auth.uid() and t.locked_key is null and t.expires_at > now();
    if not found then raise exception 'transfer_not_valid'; end if;
end $$;

-- The new phone asks. Null while it is still waiting; the locked key once, after which it is gone.
create function public.take_transfer(p_id uuid) returns bytea
language plpgsql security definer set search_path = '' as $$
declare
    v_row public.key_transfers%rowtype;
begin
    perform private.count_call();
    select * into v_row from public.key_transfers t
    where t.id = p_id and t.user_id = auth.uid() and t.expires_at > now() for update;
    if not found then raise exception 'transfer_not_valid'; end if;
    if v_row.locked_key is null then return null; end if;
    delete from public.key_transfers t where t.id = p_id;
    return v_row.locked_key;
end $$;

revoke execute on function public.start_transfer(uuid, bytea) from public, anon;
revoke execute on function public.complete_transfer(uuid, bytea) from public, anon;
revoke execute on function public.take_transfer(uuid) from public, anon;
grant execute on function public.start_transfer(uuid, bytea) to authenticated;
grant execute on function public.complete_transfer(uuid, bytea) to authenticated;
grant execute on function public.take_transfer(uuid) to authenticated;

commit;
