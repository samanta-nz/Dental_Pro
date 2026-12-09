-- Run against a local test database with migration 0023 applied.
begin;

insert into public.patient_documents
  (sync_id, patient_sync_id, owner_id, doc_type, title, notes, file_id, created_at)
values
  ('811-test-consent', '811-test-patient', 'test-owner', 'SIGNED_CONSENT',
   'Synthetic consent', 'Original snapshot', 'test-owner/signature.png', 100),
  ('811-test-legacy', '811-test-patient', 'test-owner', 'CONSENT',
   'Legacy consent', 'Old note', null, 100);

do $$
begin
  begin
    update public.patient_documents set notes = 'changed' where sync_id = '811-test-consent';
    raise exception 'Changed signed text was accepted';
  exception when check_violation then null;
  end;
  begin
    update public.patient_documents set file_id = 'other.png' where sync_id = '811-test-consent';
    raise exception 'Changed signature was accepted';
  exception when check_violation then null;
  end;
  begin
    update public.patient_documents set doc_type = 'CONSENT' where sync_id = '811-test-consent';
    raise exception 'Changed document type was accepted';
  exception when check_violation then null;
  end;
end;
$$;

update public.patient_documents set updated_at = 110 where sync_id = '811-test-consent';
update public.patient_documents set is_deleted = true where sync_id = '811-test-consent';
update public.patient_documents set notes = 'Updated legacy note' where sync_id = '811-test-legacy';

do $$
begin
  if not exists (select from public.patient_documents
    where sync_id = '811-test-consent' and is_deleted and updated_at = 110 and notes = 'Original snapshot'
  ) or not exists (select from public.patient_documents
    where sync_id = '811-test-legacy' and notes = 'Updated legacy note'
  ) then
    raise exception 'Archive bookkeeping or legacy documents changed behavior';
  end if;
end;
$$;

rollback;
