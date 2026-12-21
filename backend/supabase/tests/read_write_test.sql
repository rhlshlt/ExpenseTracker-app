-- Supabase runs functions marked STABLE or IMMUTABLE in a read-only transaction. One that counts its
-- calls writes, and would be refused on the real server although it works here.

do $$
declare v_found text;
begin
    select string_agg(n.nspname || '.' || p.proname, ', ' order by p.proname) into v_found
    from pg_proc p join pg_namespace n on n.oid = p.pronamespace
    where n.nspname in ('public', 'private') and p.provolatile <> 'v'
      and p.prosrc ~* '(count_call|insert |update |delete )';
    if v_found is not null then
        raise exception 'these functions write but are marked stable, so Supabase would refuse them: %', v_found;
    end if;
end $$;

