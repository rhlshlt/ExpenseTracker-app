-- Expense Tracker server, step 9 (Version 2, phase 2): personal invitations and stopping one link.
--
-- Run once in Supabase after 0008_owners.sql. Tested automatically; see backend/supabase/tests.
-- Undo with rollback/0009_invites_down.sql.
--
-- A personal invitation is for one person the group added by name. Who that is travels inside the
-- locked part of the link, which the server cannot open. The server only keeps the member's random
-- ID, never a name, so that a new invitation for the same person can stop the older one, and admins
-- can see which open invitation is for whom.

begin;

alter table public.invites add column for_member uuid;

-- As in 0004, with an optional member. A personal invitation works once.
drop function public.create_invite(uuid, uuid, bytea, bytea, int);
create function public.create_invite(
    p_id uuid, p_space uuid, p_token_hash bytea, p_wrapped_keyring bytea, p_max_uses int, p_for_member uuid default null
) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform private.count_call();
    perform 1 from public.spaces s where s.id = p_space and s.kind = 'group' for update;
    if not found or not private.is_admin(p_space) then raise exception 'not_an_admin'; end if;
    if p_for_member is not null then
        update public.invites i set revoked_at = now()
        where i.space_id = p_space and i.for_member = p_for_member and i.revoked_at is null;
    end if;
    if (select count(*) from public.invites i where i.space_id = p_space and i.revoked_at is null and i.expires_at > now()) >= 20 then
        raise exception 'too_many_invites';
    end if;
    insert into public.invites (id, space_id, token_hash, wrapped_keyring, created_by, max_uses, for_member)
    values (p_id, p_space, p_token_hash, p_wrapped_keyring, auth.uid(),
            case when p_for_member is null then p_max_uses else 1 end, p_for_member);
end $$;

-- Stops one invitation.
create function public.revoke_invite(p_space uuid, p_id uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform private.count_call();
    if not private.is_admin(p_space) then raise exception 'not_an_admin'; end if;
    update public.invites i set revoked_at = now() where i.space_id = p_space and i.id = p_id and i.revoked_at is null;
end $$;

-- The invitations of a group that still work. Admins only.
create function public.open_invites(p_space uuid)
returns table (id uuid, for_member uuid, uses_left int, expires_at timestamptz)
language plpgsql stable security definer set search_path = '' as $$
begin
    perform private.count_call();
    if not private.is_admin(p_space) then raise exception 'not_an_admin'; end if;
    return query
        select i.id, i.for_member, i.max_uses - i.use_count, i.expires_at from public.invites i
        where i.space_id = p_space and i.revoked_at is null and i.expires_at > now() and i.use_count < i.max_uses
        order by i.created_at;
end $$;

revoke execute on function public.create_invite(uuid, uuid, bytea, bytea, int, uuid) from public, anon;
revoke execute on function public.revoke_invite(uuid, uuid) from public, anon;
revoke execute on function public.open_invites(uuid) from public, anon;
grant execute on function public.create_invite(uuid, uuid, bytea, bytea, int, uuid) to authenticated;
grant execute on function public.revoke_invite(uuid, uuid) to authenticated;
grant execute on function public.open_invites(uuid) to authenticated;

commit;
