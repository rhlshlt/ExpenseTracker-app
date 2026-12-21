-- Expense Tracker server, step 4: invitations to groups.
--
-- Run once in Supabase after 0003_groups.sql. Tested automatically; see backend/supabase/tests.
--
-- An invitation link holds a secret that never reaches the server. The phones derive two values
-- from it: a token, of which the server keeps only a fingerprint, and a key that opens the locked
-- group key stored here. So the server can check an invitation but cannot open the group.

begin;

create table public.invites (
    id               uuid primary key,
    space_id         uuid not null references public.spaces (id) on delete cascade,
    token_hash       bytea not null check (octet_length(token_hash) = 32),
    wrapped_keyring  bytea not null check (octet_length(wrapped_keyring) between 28 and 4096),
    created_by       uuid references auth.users (id) on delete set null,
    created_at       timestamptz not null default now(),
    expires_at       timestamptz not null default now() + interval '7 days',
    max_uses         int not null default 10 check (max_uses between 1 and 50),
    use_count        int not null default 0,
    revoked_at       timestamptz
);
create index invites_space on public.invites (space_id);

-- Only the functions below touch invitations.
alter table public.invites enable row level security;
revoke all on public.invites from anon, authenticated;

create function private.is_admin(p_space uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (select 1 from public.space_members
                   where space_id = p_space and user_id = (select auth.uid()) and status = 'active' and role = 'admin');
$$;

create function public.create_invite(p_id uuid, p_space uuid, p_token_hash bytea, p_wrapped_keyring bytea, p_max_uses int)
returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform private.count_call();
    perform 1 from public.spaces s where s.id = p_space and s.kind = 'group' for update;
    if not found or not private.is_admin(p_space) then raise exception 'not_an_admin'; end if;
    if (select count(*) from public.invites i where i.space_id = p_space and i.revoked_at is null and i.expires_at > now()) >= 20 then
        raise exception 'too_many_invites';
    end if;
    insert into public.invites (id, space_id, token_hash, wrapped_keyring, created_by, max_uses)
    values (p_id, p_space, p_token_hash, p_wrapped_keyring, auth.uid(), p_max_uses);
end $$;

-- Stops every invitation of a group at once.
create function public.revoke_invites(p_space uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform private.count_call();
    if not private.is_admin(p_space) then raise exception 'not_an_admin'; end if;
    update public.invites set revoked_at = now() where space_id = p_space and revoked_at is null;
end $$;

-- The invitation behind a link, without joining yet, so the phone can show which group it is.
-- Every failure gives the same error, so nobody can learn which invitations exist.
create function public.peek_invite(p_id uuid, p_token bytea)
returns table (space_id uuid, wrapped_keyring bytea)
language plpgsql security definer set search_path = '' as $$
declare v_invite public.invites%rowtype;
begin
    -- Counted, so that guessing is slow even though a guess has no real chance.
    perform private.count_call();
    select * into v_invite from public.invites i where i.id = p_id;
    if not found or v_invite.token_hash <> sha256(p_token) or v_invite.revoked_at is not null
       or v_invite.expires_at < now() or v_invite.use_count >= v_invite.max_uses then
        raise exception 'invite_not_valid';
    end if;
    return query select v_invite.space_id, v_invite.wrapped_keyring;
end $$;

create function public.accept_invite(p_id uuid, p_token bytea)
returns table (space_id uuid, wrapped_keyring bytea)
language plpgsql security definer set search_path = '' as $$
declare
    v_space  uuid;
    v_invite public.invites%rowtype;
begin
    perform private.count_call();
    select i.space_id into v_space from public.invites i where i.id = p_id;
    if v_space is null then raise exception 'invite_not_valid'; end if;
    -- The same order of locks as when saving, so the two can never wait for each other.
    perform 1 from public.spaces s where s.id = v_space for update;
    select * into v_invite from public.invites i where i.id = p_id for update;
    if v_invite.token_hash <> sha256(p_token) or v_invite.revoked_at is not null or v_invite.expires_at < now() then
        raise exception 'invite_not_valid';
    end if;

    -- Someone who is already in the group may use the link again without using it up.
    if not exists (select 1 from public.space_members m
                   where m.space_id = v_space and m.user_id = auth.uid() and m.status = 'active') then
        if v_invite.use_count >= v_invite.max_uses then raise exception 'invite_not_valid'; end if;
        insert into public.space_members as m (space_id, user_id) values (v_space, auth.uid())
        on conflict on constraint space_members_pkey
            do update set status = 'active', role = 'member', joined_at = now();
        update public.invites i set use_count = i.use_count + 1 where i.id = p_id;
    end if;
    return query select v_space, v_invite.wrapped_keyring;
end $$;

-- After joining, a phone keeps the group key locked with its own account key, for the user's other phones.
create function public.save_my_space_key(p_space uuid, p_wrapped_key bytea) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform private.count_call();
    if not private.is_member(p_space) then raise exception 'not_a_member'; end if;
    if octet_length(p_wrapped_key) not between 32 and 1024 then raise exception 'not_a_key'; end if;
    insert into public.space_keys (space_id, key_version, user_id, wrapped_key)
    select p_space, s.key_version, auth.uid(), p_wrapped_key from public.spaces s where s.id = p_space
    on conflict (space_id, key_version, user_id) do update set wrapped_key = excluded.wrapped_key;
end $$;

revoke execute on function private.is_admin(uuid) from public;
grant execute on function private.is_admin(uuid) to authenticated;
revoke execute on function public.create_invite(uuid, uuid, bytea, bytea, int) from public, anon;
revoke execute on function public.revoke_invites(uuid) from public, anon;
revoke execute on function public.peek_invite(uuid, bytea) from public, anon;
revoke execute on function public.accept_invite(uuid, bytea) from public, anon;
revoke execute on function public.save_my_space_key(uuid, bytea) from public, anon;
grant execute on function public.create_invite(uuid, uuid, bytea, bytea, int) to authenticated;
grant execute on function public.revoke_invites(uuid) to authenticated;
grant execute on function public.peek_invite(uuid, bytea) to authenticated;
grant execute on function public.accept_invite(uuid, bytea) to authenticated;
grant execute on function public.save_my_space_key(uuid, bytea) to authenticated;

commit;
