-- Expense Tracker server, step 2: encrypted sync.
--
-- Run once in Supabase after 0001_accounts.sql. Tested automatically; see backend/supabase/tests.
--
-- The server stores locked documents and decides who may fetch them. It cannot read amounts,
-- descriptions, accounts or categories. A "space" is one sync unit: a user's personal data now,
-- and each group later.

begin;

create schema if not exists private;
revoke all on schema private from public;
grant usage on schema private to authenticated;

create table public.spaces (
    id           uuid primary key,
    kind         text not null check (kind in ('personal', 'group')),
    created_by   uuid references auth.users (id) on delete set null,
    key_version  int not null default 1,
    last_seq     bigint not null default 0,
    total_bytes  bigint not null default 0,
    created_at   timestamptz not null default now()
);
-- Two phones signing in at the same moment must not end up with two personal spaces.
create unique index spaces_one_personal on public.spaces (created_by) where kind = 'personal';

create table public.space_members (
    space_id   uuid not null references public.spaces (id) on delete cascade,
    user_id    uuid not null references auth.users (id) on delete cascade,
    role       text not null default 'member' check (role in ('admin', 'member')),
    status     text not null default 'active' check (status in ('active', 'left', 'removed')),
    joined_at  timestamptz not null default now(),
    primary key (space_id, user_id)
);
create index space_members_user on public.space_members (user_id, status);

-- The key of each space, locked separately for each member with their public key.
create table public.space_keys (
    space_id     uuid not null references public.spaces (id) on delete cascade,
    key_version  int not null,
    user_id      uuid not null references auth.users (id) on delete cascade,
    wrapped_key  bytea not null check (octet_length(wrapped_key) between 32 and 1024),
    primary key (space_id, key_version, user_id)
);

-- The newest locked version of every document. Replacing it erases the one before.
create table public.records (
    space_id     uuid not null references public.spaces (id) on delete cascade,
    record_id    uuid not null,
    rev          int not null,
    seq          bigint not null,
    key_version  int not null,
    author_id    uuid references auth.users (id) on delete set null,
    ciphertext   bytea not null check (octet_length(ciphertext) between 28 and 65536),
    updated_at   timestamptz not null default now(),
    primary key (space_id, record_id),
    unique (space_id, seq)
);

create function private.is_member(p_space uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (select 1 from public.space_members
                   where space_id = p_space and user_id = (select auth.uid()) and status = 'active');
$$;

-- Reading is limited to members. Every change goes through a function below.
alter table public.spaces        enable row level security;
alter table public.space_members enable row level security;
alter table public.space_keys    enable row level security;
alter table public.records       enable row level security;
revoke all on public.spaces, public.space_members, public.space_keys, public.records from anon, authenticated;
grant select on public.spaces, public.space_members, public.space_keys, public.records to authenticated;

create policy member_spaces  on public.spaces        for select to authenticated using ((select private.is_member(id)));
create policy member_list    on public.space_members for select to authenticated using ((select private.is_member(space_id)));
create policy member_records on public.records       for select to authenticated using ((select private.is_member(space_id)));
create policy own_space_keys on public.space_keys    for select to authenticated
    using (user_id = (select auth.uid()) and (select private.is_member(space_id)));

create function public.create_personal_space(p_id uuid, p_wrapped_key bytea) returns void
language plpgsql security definer set search_path = '' as $$
begin
    if auth.uid() is null then raise exception 'not_signed_in'; end if;
    insert into public.spaces (id, kind, created_by) values (p_id, 'personal', auth.uid());
    insert into public.space_members (space_id, user_id, role) values (p_id, auth.uid(), 'admin');
    insert into public.space_keys (space_id, key_version, user_id, wrapped_key)
    values (p_id, 1, auth.uid(), p_wrapped_key);
end $$;

-- Saves up to 100 documents: [{"id": uuid, "base": last known revision, "data": hex}, ...].
-- A document that somebody changed in the meantime is not saved and comes back with saved = false.
-- The phone then fetches the newer one first and decides.
create function public.push_records(p_space uuid, p_key_version int, p_items jsonb)
returns table (record_id uuid, saved boolean, rev int)
language plpgsql security definer set search_path = '' as $$
declare
    v_space public.spaces%rowtype;
    v_item  jsonb;
    v_id    uuid;
    v_data  bytea;
    v_rev   int;
    v_size  int;
begin
    -- Locking the space puts sequence numbers strictly in order, so a phone asking for
    -- "everything after N" can never miss a change.
    select * into v_space from public.spaces s where s.id = p_space for update;
    if not private.is_member(p_space) then raise exception 'not_a_member'; end if;
    if p_key_version <> v_space.key_version then raise exception 'old_key'; end if;
    if jsonb_array_length(p_items) > 100 then raise exception 'too_many_records'; end if;

    for v_item in select * from jsonb_array_elements(p_items) loop
        v_id   := (v_item ->> 'id')::uuid;
        v_data := decode(v_item ->> 'data', 'hex');
        select r.rev, octet_length(r.ciphertext) into v_rev, v_size
        from public.records r where r.space_id = p_space and r.record_id = v_id;
        v_rev  := coalesce(v_rev, 0);
        v_size := coalesce(v_size, 0);

        if v_rev <> (v_item ->> 'base')::int then
            record_id := v_id; saved := false; rev := v_rev;
            return next;
            continue;
        end if;

        v_space.last_seq    := v_space.last_seq + 1;
        v_space.total_bytes := v_space.total_bytes + octet_length(v_data) - v_size;
        insert into public.records as r (space_id, record_id, rev, seq, key_version, author_id, ciphertext)
        values (p_space, v_id, v_rev + 1, v_space.last_seq, p_key_version, auth.uid(), v_data)
        on conflict on constraint records_pkey do update
            set rev = excluded.rev, seq = excluded.seq, key_version = excluded.key_version,
                author_id = excluded.author_id, ciphertext = excluded.ciphertext, updated_at = now();
        record_id := v_id; saved := true; rev := v_rev + 1;
        return next;
    end loop;

    -- About 30,000 entries. Protects the free 500 MB from one runaway phone.
    if v_space.total_bytes > 50 * 1024 * 1024 then raise exception 'space_full'; end if;
    update public.spaces s set last_seq = v_space.last_seq, total_bytes = v_space.total_bytes where s.id = p_space;
end $$;

-- Now also removes the personal data.
create or replace function public.delete_my_account() returns void
language plpgsql security definer set search_path = '' as $$
begin
    if auth.uid() is null then raise exception 'not_signed_in'; end if;
    delete from public.spaces where created_by = auth.uid() and kind = 'personal';
    delete from auth.users where id = auth.uid();
end $$;

revoke execute on function private.is_member(uuid) from public;
revoke execute on function public.create_personal_space(uuid, bytea) from public, anon;
revoke execute on function public.push_records(uuid, int, jsonb) from public, anon;
grant execute on function private.is_member(uuid) to authenticated;
grant execute on function public.create_personal_space(uuid, bytea) to authenticated;
grant execute on function public.push_records(uuid, int, jsonb) to authenticated;

commit;
