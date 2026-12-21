-- Undoes 0009_invites.sql. Open invitations keep working; personal ones become ordinary links for
-- one person.

begin;

drop function public.open_invites(uuid);
drop function public.revoke_invite(uuid, uuid);
drop function public.create_invite(uuid, uuid, bytea, bytea, int, uuid);

-- As in 0004.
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

alter table public.invites drop column for_member;

revoke execute on function public.create_invite(uuid, uuid, bytea, bytea, int) from public, anon;
grant execute on function public.create_invite(uuid, uuid, bytea, bytea, int) to authenticated;

commit;
