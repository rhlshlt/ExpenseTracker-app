-- The parts of Supabase that the migrations rely on, for a plain Postgres.
create role anon nologin;
create role authenticated nologin;
create role service_role nologin bypassrls;

create schema auth;
create table auth.users (id uuid primary key, email text);
create function auth.uid() returns uuid language sql stable as
    $$ select coalesce(nullif(current_setting('test.user', true), ''),
                       nullif(current_setting('request.jwt.claims', true), '')::json ->> 'sub')::uuid $$;
grant usage on schema auth to anon, authenticated;
grant execute on function auth.uid() to anon, authenticated;
grant usage on schema public to anon, authenticated;

-- Runs a command as a given user and returns the error, or 'ok'.
create function public.attempt(p_role text, p_user uuid, p_command text) returns text
language plpgsql as $$
begin
    perform set_config('test.user', coalesce(p_user::text, ''), true);
    execute format('set local role %I', p_role);
    execute p_command;
    reset role;
    return 'ok';
exception when others then
    reset role;
    return sqlerrm;
end $$;

create function public.expect(p_what text, p_found text, p_wanted text) returns void
language plpgsql as $$
begin
    if p_found is distinct from p_wanted and p_found not like p_wanted then
        raise exception '%: expected "%", found "%"', p_what, p_wanted, p_found;
    end if;
end $$;
