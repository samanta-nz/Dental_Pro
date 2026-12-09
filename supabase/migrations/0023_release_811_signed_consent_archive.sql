begin;

-- Keep the captured document intact across retries and devices. Tombstone and sync
-- bookkeeping may change through existing policies. Legacy document types are unaffected.
create or replace function public.dp_preserve_signed_consent()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if old.doc_type = 'SIGNED_CONSENT'
    and (new.sync_id, new.owner_id, new.patient_sync_id, new.doc_type,
         new.title, new.notes, new.file_id, new.created_at)
        is distinct from
        (old.sync_id, old.owner_id, old.patient_sync_id, old.doc_type,
         old.title, old.notes, old.file_id, old.created_at)
  then
    raise exception 'A signed consent archive cannot be edited'
      using errcode = '23514';
  end if;
  return new;
end;
$$;

drop trigger if exists dp_preserve_signed_consent on public.patient_documents;
create trigger dp_preserve_signed_consent
before update on public.patient_documents
for each row execute function public.dp_preserve_signed_consent();

commit;
