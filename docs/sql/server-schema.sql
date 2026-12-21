-- Server database (Supabase Postgres): the original design.
--
-- What really runs is in backend/supabase/migrations, which differs where building it showed a simpler
-- way. For example, the server keeps only the newest version of each record.
--
-- STATUS: reviewed but NOT YET RUN. There is no Postgres on the development PC.
-- It must be run and tested against a real Supabase project in roadmap phase 4.
--
-- The server stores encrypted blobs and decides who may fetch them. It never sees
-- amounts, titles, merchants, group names or receipts.
--
-- A "space" is one sync unit: a user's personal data, or one group.
-- Phones can read tables directly (limited by row level security), but can only
-- change data through the functions below.

create schema if not exists private;
grant usage on schema private to authenticated;

------------------------------------------------------------------------- tables

create table public.account_keys (          -- one row per user; sign-in itself is in auth.users
    user_id              uuid primary key references auth.users (id) on delete cascade,
    public_key           bytea not null,
    wrapped_private_key  bytea not null,    -- can only be opened with the recovery code
    recovery_version     int not null default 1,
    updated_at           timestamptz not null default now()
);

create table public.devices (
    id            uuid primary key,
    user_id       uuid not null references auth.users (id) on delete cascade,
    push_token    text,
    app_version   text,
    last_seen_at  timestamptz not null default now()
);
create index devices_user on public.devices (user_id);

create table public.spaces (
    id               uuid primary key,
    kind             text not null check (kind in ('personal', 'group')),
    created_by       uuid references auth.users (id) on delete set null,
    key_version      int not null default 1,
    rotation_needed  boolean not null default false,
    last_seq         bigint not null default 0,
    created_at       timestamptz not null default now()
);

create table public.space_members (
    space_id   uuid not null references public.spaces (id) on delete cascade,
    user_id    uuid not null references auth.users (id) on delete cascade,
    role       text not null default 'member' check (role in ('admin', 'member')),
    status     text not null default 'active' check (status in ('active', 'left', 'removed')),
    joined_at  timestamptz not null default now(),
    ended_at   timestamptz,
    primary key (space_id, user_id)
);
create index space_members_user on public.space_members (user_id, status);

create table public.space_keys (            -- each group key, locked separately for each member
    space_id     uuid not null references public.spaces (id) on delete cascade,
    key_version  int not null,
    user_id      uuid not null references auth.users (id) on delete cascade,
    wrapped_key  bytea not null,
    primary key (space_id, key_version, user_id)
);

create table public.invites (
    id               uuid primary key,
    space_id         uuid not null references public.spaces (id) on delete cascade,
    token_hash       bytea not null,
    wrapped_keyring  bytea not null,        -- group keys, locked with the secret in the link
    created_by       uuid references auth.users (id) on delete set null,
    expires_at       timestamptz not null,
    max_uses         int not null default 10 check (max_uses between 1 and 50),
    use_count        int not null default 0,
    revoked_at       timestamptz
);
create index invites_space on public.invites (space_id);

create table public.record_versions (       -- add-only list of encrypted documents
    space_id     uuid not null references public.spaces (id) on delete cascade,
    record_id    uuid not null,
    rev          int not null,
    seq          bigint not null,
    op_id        uuid not null,
    key_version  int not null,
    author_id    uuid references auth.users (id) on delete set null,
    is_deleted   boolean not null default false,
    ciphertext   bytea not null check (octet_length(ciphertext) <= 65536),
    created_at   timestamptz not null default now(),
    primary key (space_id, record_id, rev),
    unique (space_id, seq),
    unique (space_id, op_id)
);

create table public.attachments (           -- encrypted receipt photos held for a limited time
    id            uuid primary key,
    space_id      uuid not null references public.spaces (id) on delete cascade,
    uploaded_by   uuid references auth.users (id) on delete set null,
    size_bytes    int not null check (size_bytes between 1 and 1048576),
    state         text not null default 'pending' check (state in ('pending', 'available', 'expired', 'requested')),
    created_at    timestamptz not null default now(),
    expires_at    timestamptz not null default now() + interval '90 days'
);
create index attachments_space on public.attachments (space_id);
create index attachments_expiry on public.attachments (expires_at) where state in ('pending', 'available');

------------------------------------------------------------------ access helpers

create function private.is_member(p_space uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (select 1 from public.space_members
                   where space_id = p_space and user_id = (select auth.uid()) and status = 'active');
$$;

create function private.is_admin(p_space uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (select 1 from public.space_members
                   where space_id = p_space and user_id = (select auth.uid())
                     and status = 'active' and role = 'admin');
$$;

------------------------------------------------------------- row level security

alter table public.account_keys    enable row level security;
alter table public.devices         enable row level security;
alter table public.spaces          enable row level security;
alter table public.space_members   enable row level security;
alter table public.space_keys      enable row level security;
alter table public.invites         enable row level security;
alter table public.record_versions enable row level security;
alter table public.attachments     enable row level security;

-- Reading only. Every write goes through a function.
revoke all on all tables in schema public from anon, authenticated;
grant select on all tables in schema public to authenticated;
revoke select on public.invites from authenticated;

create policy own_keys        on public.account_keys    for select to authenticated using (user_id = (select auth.uid()));
create policy own_devices     on public.devices         for select to authenticated using (user_id = (select auth.uid()));
create policy member_spaces   on public.spaces          for select to authenticated using ((select private.is_member(id)));
create policy member_list     on public.space_members   for select to authenticated using ((select private.is_member(space_id)));
create policy own_space_keys  on public.space_keys      for select to authenticated
    using (user_id = (select auth.uid()) and (select private.is_member(space_id)));
create policy member_records  on public.record_versions for select to authenticated using ((select private.is_member(space_id)));
create policy member_files    on public.attachments     for select to authenticated using ((select private.is_member(space_id)));

---------------------------------------------------------------- write functions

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
        where public.account_keys.public_key = excluded.public_key;   -- a new code must not replace the key itself
    if not found then raise exception 'key_mismatch'; end if;
end $$;

create function public.save_device(p_id uuid, p_push_token text, p_app_version text) returns void
language plpgsql security definer set search_path = '' as $$
begin
    if auth.uid() is null then raise exception 'not_signed_in'; end if;
    insert into public.devices (id, user_id, push_token, app_version)
    values (p_id, auth.uid(), p_push_token, p_app_version)
    on conflict (id) do update
        set user_id = auth.uid(), push_token = excluded.push_token,
            app_version = excluded.app_version, last_seen_at = now();
end $$;

create function public.create_space(p_id uuid, p_kind text, p_wrapped_key bytea) returns void
language plpgsql security definer set search_path = '' as $$
begin
    if auth.uid() is null then raise exception 'not_signed_in'; end if;
    perform pg_advisory_xact_lock(hashtextextended(auth.uid()::text, 0));
    if (select count(*) from public.spaces where created_by = auth.uid()) >= 50 then
        raise exception 'too_many_groups';
    end if;
    if p_kind = 'personal' and exists (select 1 from public.spaces
                                       where created_by = auth.uid() and kind = 'personal') then
        raise exception 'personal_space_exists';
    end if;
    insert into public.spaces (id, kind, created_by) values (p_id, p_kind, auth.uid());
    insert into public.space_members (space_id, user_id, role) values (p_id, auth.uid(), 'admin');
    insert into public.space_keys (space_id, key_version, user_id, wrapped_key)
    values (p_id, 1, auth.uid(), p_wrapped_key);
end $$;

-- Saves one encrypted document.
--   ok       : saved (or already saved by an earlier attempt)
--   conflict : someone else changed it first; fetch their version and decide
--   old_key  : the group key changed; fetch the new one and encrypt again
create function public.push_record(
    p_space uuid, p_record uuid, p_base_rev int, p_op uuid,
    p_key_version int, p_deleted boolean, p_ciphertext bytea
) returns table (status text, rev int, seq bigint)
language plpgsql security definer set search_path = '' as $$
declare
    v_space public.spaces%rowtype;
    v_rev   int;
    v_seq   bigint;
begin
    -- Locking the space makes sequence numbers appear strictly in order,
    -- so a phone reading "everything after N" can never miss a change.
    select * into v_space from public.spaces s where s.id = p_space for update;

    -- Checked after the lock, so someone removed a moment ago cannot still write.
    if not private.is_member(p_space) then raise exception 'not_a_member'; end if;

    select r.rev, r.seq into v_rev, v_seq
    from public.record_versions r where r.space_id = p_space and r.op_id = p_op;
    if found then return query select 'ok'::text, v_rev, v_seq; return; end if;

    select coalesce(max(r.rev), 0) into v_rev
    from public.record_versions r where r.space_id = p_space and r.record_id = p_record;

    if p_key_version <> v_space.key_version then
        return query select 'old_key'::text, v_rev, v_space.last_seq; return;
    end if;
    if p_base_rev <> v_rev then
        return query select 'conflict'::text, v_rev, v_space.last_seq; return;
    end if;

    v_seq := v_space.last_seq + 1;
    insert into public.record_versions
        (space_id, record_id, rev, seq, op_id, key_version, author_id, is_deleted, ciphertext)
    values (p_space, p_record, v_rev + 1, v_seq, p_op, p_key_version, auth.uid(), p_deleted, p_ciphertext);
    update public.spaces s set last_seq = v_seq where s.id = p_space;

    return query select 'ok'::text, v_rev + 1, v_seq;
end $$;

create function public.create_invite(
    p_id uuid, p_space uuid, p_token_hash bytea, p_wrapped_keyring bytea, p_key_version int, p_max_uses int
) returns void
language plpgsql security definer set search_path = '' as $$
declare v_space public.spaces%rowtype;
begin
    select * into v_space from public.spaces where id = p_space for update;
    if not private.is_admin(p_space) then raise exception 'not_an_admin'; end if;
    if v_space.kind <> 'group' then raise exception 'not_a_group'; end if;
    if v_space.key_version <> p_key_version then raise exception 'old_key'; end if;
    insert into public.invites (id, space_id, token_hash, wrapped_keyring, created_by, expires_at, max_uses)
    values (p_id, p_space, p_token_hash, p_wrapped_keyring, auth.uid(), now() + interval '7 days', p_max_uses);
end $$;

create function public.revoke_invite(p_id uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
    update public.invites set revoked_at = now()
    where id = p_id and revoked_at is null and private.is_admin(space_id);
    if not found then raise exception 'invite_not_found'; end if;
end $$;

-- Every failure gives the same error, so nobody can learn which invites exist.
create function public.accept_invite(p_id uuid, p_token bytea)
returns table (space_id uuid, wrapped_keyring bytea)
language plpgsql security definer set search_path = '' as $$
declare
    v_space  uuid;
    v_invite public.invites%rowtype;
    v_active boolean;
begin
    if auth.uid() is null then raise exception 'not_signed_in'; end if;

    -- Lock the space before the invite, in the same order as remove_member.
    select i.space_id into v_space from public.invites i where i.id = p_id;
    if v_space is null then raise exception 'invite_not_valid'; end if;
    perform 1 from public.spaces s where s.id = v_space for update;
    select * into v_invite from public.invites i where i.id = p_id for update;

    if v_invite.token_hash <> sha256(p_token)
       or v_invite.revoked_at is not null or v_invite.expires_at < now() then
        raise exception 'invite_not_valid';
    end if;

    -- Someone already in the group may use the link to get the group keys back.
    select exists (select 1 from public.space_members m
                   where m.space_id = v_space and m.user_id = auth.uid() and m.status = 'active') into v_active;
    if not v_active then
        if v_invite.use_count >= v_invite.max_uses then raise exception 'invite_not_valid'; end if;
        insert into public.space_members as m (space_id, user_id) values (v_space, auth.uid())
        on conflict on constraint space_members_pkey
            do update set status = 'active', role = 'member', joined_at = now(), ended_at = null;
        update public.invites i set use_count = i.use_count + 1 where i.id = p_id;
    end if;

    return query select v_space, v_invite.wrapped_keyring;
end $$;

-- After joining, a phone stores the group keys locked with its own account key.
create function public.save_my_space_key(p_space uuid, p_key_version int, p_wrapped_key bytea) returns void
language plpgsql security definer set search_path = '' as $$
begin
    if not private.is_member(p_space) then raise exception 'not_a_member'; end if;
    insert into public.space_keys (space_id, key_version, user_id, wrapped_key)
    values (p_space, p_key_version, auth.uid(), p_wrapped_key)
    on conflict (space_id, key_version, user_id) do update set wrapped_key = excluded.wrapped_key;
end $$;

-- Changes the group key, and optionally removes a member, in one step.
-- p_keys: {"<user id>": "<locked key as hex>", ...} with exactly one entry per remaining member.
create function public.rotate_space_key(p_space uuid, p_new_version int, p_keys jsonb, p_remove uuid default null)
returns void
language plpgsql security definer set search_path = '' as $$
declare v_space public.spaces%rowtype;
begin
    select * into v_space from public.spaces where id = p_space for update;
    if not private.is_admin(p_space) then raise exception 'not_an_admin'; end if;
    if p_remove = auth.uid() then raise exception 'use_leave_space'; end if;
    if p_new_version <> v_space.key_version + 1 then raise exception 'old_key'; end if;

    if p_remove is not null then
        update public.space_members set status = 'removed', ended_at = now()
        where space_id = p_space and user_id = p_remove and status = 'active';
        if not found then raise exception 'not_a_member'; end if;
    end if;

    if exists (
        select 1
        from (select user_id::text as id from public.space_members
              where space_id = p_space and status = 'active') m
        full join (select jsonb_object_keys(p_keys) as id) k on k.id = m.id
        where m.id is null or k.id is null
    ) then raise exception 'key_list_mismatch'; end if;

    insert into public.space_keys (space_id, key_version, user_id, wrapped_key)
    select p_space, p_new_version, e.key::uuid, decode(e.value, 'hex') from jsonb_each_text(p_keys) e;
    update public.spaces set key_version = p_new_version, rotation_needed = false where id = p_space;
    update public.invites set revoked_at = now() where space_id = p_space and revoked_at is null;
end $$;

create function public.leave_space(p_space uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform 1 from public.spaces where id = p_space and kind = 'group' for update;
    if not found or not private.is_member(p_space) then raise exception 'not_a_member'; end if;
    update public.space_members set status = 'left', ended_at = now()
    where space_id = p_space and user_id = auth.uid();
    -- A group always keeps an admin: the longest-standing member takes over.
    if not exists (select 1 from public.space_members
                   where space_id = p_space and status = 'active' and role = 'admin') then
        update public.space_members set role = 'admin'
        where space_id = p_space and user_id = (
            select user_id from public.space_members
            where space_id = p_space and status = 'active' order by joined_at, user_id limit 1);
    end if;
    update public.spaces set rotation_needed = true where id = p_space;  -- an admin's phone does this next
    update public.invites set revoked_at = now() where space_id = p_space and revoked_at is null;
end $$;

------------------------------------------------------------------- receipt photos

-- Reserves room before an upload. Limits protect the free 1 GB of storage.
create function public.reserve_attachment(p_id uuid, p_space uuid, p_size int) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform 1 from public.spaces where id = p_space for update;
    if not private.is_member(p_space) then raise exception 'not_a_member'; end if;
    if (select coalesce(sum(size_bytes), 0) + p_size from public.attachments
        where space_id = p_space and state in ('pending', 'available')) > 104857600 then
        raise exception 'photo_space_full';
    end if;
    insert into public.attachments as a (id, space_id, uploaded_by, size_bytes)
    values (p_id, p_space, auth.uid(), p_size)
    on conflict (id) do update                                -- sharing an expired photo again
        set state = 'pending', uploaded_by = auth.uid(), size_bytes = excluded.size_bytes,
            expires_at = now() + interval '90 days'
        where a.space_id = excluded.space_id and a.state in ('expired', 'requested');
    if not found then raise exception 'already_uploaded'; end if;
end $$;

create function public.finish_attachment(p_id uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
    update public.attachments a set state = 'available'
    where a.id = p_id and a.state = 'pending' and a.uploaded_by = auth.uid()
      and exists (select 1 from storage.objects o
                  where o.bucket_id = 'receipts' and o.name = a.space_id::text || '/' || a.id::text);
    if not found then raise exception 'upload_not_found'; end if;
end $$;

create function public.request_attachment(p_id uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
    update public.attachments set state = 'requested'
    where id = p_id and state = 'expired' and private.is_member(space_id);
end $$;

insert into storage.buckets (id, name, public, file_size_limit)
values ('receipts', 'receipts', false, 1048576);

-- Files are stored as <space id>/<attachment id>.
create policy receipts_read on storage.objects for select to authenticated
    using (bucket_id = 'receipts' and exists (
        select 1 from public.attachments a
        where a.space_id::text || '/' || a.id::text = objects.name and private.is_member(a.space_id)));

create policy receipts_upload on storage.objects for insert to authenticated
    with check (bucket_id = 'receipts' and exists (
        select 1 from public.attachments a
        where a.space_id::text || '/' || a.id::text = objects.name
          and a.uploaded_by = (select auth.uid()) and a.state = 'pending' and private.is_member(a.space_id)));

---------------------------------------------------------------------- housekeeping

-- Run nightly. Removes replaced versions after 90 days; the newest version always stays.
create function private.prune_old_versions() returns void
language sql security definer set search_path = '' as $$
    delete from public.record_versions r
    where exists (select 1 from public.record_versions n
                  where n.space_id = r.space_id and n.record_id = r.record_id
                    and n.rev > r.rev and n.created_at < now() - interval '90 days');
$$;

-- Expired photos are removed by a nightly Edge Function, not SQL: Supabase requires files to be
-- deleted through its Storage API. The function deletes the file first, then sets state = 'expired'.

-- Account deletion is also an Edge Function. Order matters: leave every group (so each keeps an
-- admin), delete photos and the personal space, then delete the sign-in record. Encrypted group
-- records stay for the other members, without the author.
--
-- Still to add in phase 4: a limit on requests and stored data per user.

------------------------------------------------------------- who may call what

-- Postgres lets everyone run new functions by default, so close that first.
revoke execute on all functions in schema public  from public, anon;
revoke execute on all functions in schema private from public, anon, authenticated;
grant  execute on all functions in schema public  to authenticated;
grant  execute on function private.is_member(uuid), private.is_admin(uuid) to authenticated;

-- Edge Functions (notifications, photo clean-up, account deletion) run as service_role.
grant select, update, delete on public.spaces, public.attachments, public.devices to service_role;
grant select on public.space_members to service_role;

-- Phones listen for changes to a space's last_seq, then fetch what is new.
alter publication supabase_realtime add table public.spaces;
