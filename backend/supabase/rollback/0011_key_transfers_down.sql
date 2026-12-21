-- Undoes 0011_key_transfers.sql. Phones can then only be added with the recovery code.

begin;

drop function public.take_transfer(uuid);
drop function public.complete_transfer(uuid, bytea);
drop function public.start_transfer(uuid, bytea);
drop table public.key_transfers;

commit;
