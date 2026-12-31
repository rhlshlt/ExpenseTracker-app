-- Expense Tracker server, step 13: an invitation always needs its secret.
--
-- Run once in Supabase after 0012_limits.sql. Tested automatically; see backend/supabase/tests.
-- Changes no data, and links that were already sent keep working. There is no undo file, because
-- the earlier check was too weak.

begin;

-- As in 0004, but a missing secret is refused like a wrong one.
create or replace function public.peek_invite(p_id uuid, p_token bytea)
returns table (space_id uuid, wrapped_keyring bytea)
language plpgsql security definer set search_path = '' as $$
declare v_invite public.invites%rowtype;
begin
    -- Counted, so that guessing is slow even though a guess has no real chance.
    perform private.count_call();
    select * into v_invite from public.invites i where i.id = p_id;
    if not found or v_invite.token_hash is distinct from sha256(p_token) or v_invite.revoked_at is not null
       or v_invite.expires_at < now() or v_invite.use_count >= v_invite.max_uses then
        raise exception 'invite_not_valid';
    end if;
    return query select v_invite.space_id, v_invite.wrapped_keyring;
end $$;

create or replace function public.accept_invite(p_id uuid, p_token bytea)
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
    if v_invite.token_hash is distinct from sha256(p_token) or v_invite.revoked_at is not null or v_invite.expires_at < now() then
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

commit;
