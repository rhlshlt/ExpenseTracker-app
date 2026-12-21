-- Expense Tracker server, step 6: push messages when something changes in a group.
--
-- Run once in Supabase after 0005_members.sql. Tested automatically; see backend/supabase/tests.
--
-- A push message says only which group changed. Each phone then syncs and writes the notification
-- itself, from data the server cannot read. The sending is done by the Edge Function in
-- backend/supabase/functions/notify, which alone may read the push addresses below.

begin;

-- The push address of each phone, given by Firebase. One user may have several phones.
create table public.push_tokens (
    token       text primary key check (length(token) between 20 and 4096),
    user_id     uuid not null references auth.users (id) on delete cascade,
    updated_at  timestamptz not null default now()
);
create index push_tokens_user on public.push_tokens (user_id);

-- When each group last caused push messages, so that a busy group does not send dozens.
create table private.push_sent (
    space_id  uuid primary key references public.spaces (id) on delete cascade,
    sent_at   timestamptz not null
);

alter table public.push_tokens enable row level security;
alter table private.push_sent enable row level security;
revoke all on public.push_tokens from anon, authenticated;
revoke all on private.push_sent from public, anon, authenticated;

-- A phone says where it can be reached. An address that moved to another account follows it.
create function public.save_push_token(p_token text) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform private.count_call();
    insert into public.push_tokens as t (token, user_id) values (p_token, auth.uid())
    on conflict (token) do update set user_id = excluded.user_id, updated_at = now();
    -- Phones that were replaced long ago: at most 10 for each user.
    delete from public.push_tokens t where t.user_id = auth.uid() and t.token not in (
        select n.token from public.push_tokens n where n.user_id = auth.uid() order by n.updated_at desc limit 10);
end $$;

-- After signing out.
create function public.forget_push_token(p_token text) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform private.count_call();
    delete from public.push_tokens t where t.token = p_token and t.user_id = auth.uid();
end $$;

-- For the Edge Function only: the phones of everyone else in a group that [p_user] changed. Empty
-- if they are not a member, and if the group already caused push messages in the last 30 seconds.
create function public.push_targets(p_space uuid, p_user uuid) returns table (token text)
language plpgsql security definer set search_path = '' as $$
begin
    if not exists (select 1 from public.space_members m join public.spaces s on s.id = m.space_id
                   where m.space_id = p_space and m.user_id = p_user and m.status = 'active' and s.kind = 'group') then
        return;
    end if;
    insert into private.push_sent as p (space_id, sent_at) values (p_space, now())
    on conflict (space_id) do update set sent_at = now() where p.sent_at < now() - interval '30 seconds';
    if not found then return; end if;
    return query
        select t.token from public.push_tokens t join public.space_members m on m.user_id = t.user_id
        where m.space_id = p_space and m.status = 'active' and m.user_id <> p_user;
end $$;

-- For the Edge Function only: addresses that Firebase says no longer exist.
create function public.drop_push_tokens(p_tokens text[]) returns void
language sql security definer set search_path = '' as $$
    delete from public.push_tokens where token = any (p_tokens);
$$;

revoke execute on function public.save_push_token(text) from public, anon;
revoke execute on function public.forget_push_token(text) from public, anon;
revoke execute on function public.push_targets(uuid, uuid) from public, anon, authenticated;
revoke execute on function public.drop_push_tokens(text[]) from public, anon, authenticated;
grant execute on function public.save_push_token(text) to authenticated;
grant execute on function public.forget_push_token(text) to authenticated;
grant execute on function public.push_targets(uuid, uuid) to service_role;
grant execute on function public.drop_push_tokens(text[]) to service_role;

commit;
