-- Expense Tracker server, step 10: two functions from steps 8 and 9 may write.
--
-- Run once in Supabase after 0009_invites.sql. Tested automatically; see backend/supabase/tests.
--
-- records_without_owners and open_invites count each call against the limit on calls, which writes
-- a row. They were marked STABLE, and Supabase runs STABLE functions in a read-only transaction, so
-- it refused every call: "The server refused" on the People screen, and no owners for older records.
-- Nothing else changes.

begin;

alter function public.records_without_owners(uuid) volatile;
alter function public.open_invites(uuid) volatile;

commit;
