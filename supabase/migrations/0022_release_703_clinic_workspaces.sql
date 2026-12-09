-- Dental Pro 7.0.3. Additive migration for staff access, reservation checks and linked receipts.
begin;

alter table public.staff_members add column if not exists access_policy text not null default '';
alter table public.staff_members add column if not exists account_user_id text not null default '';
alter table public.audit_events add column if not exists actor_staff_sync_id text not null default '';
alter table public.appointments add column if not exists planned_treatment_sync_ids text not null default '';
alter table public.appointments add column if not exists doctor_sync_id text not null default '';
alter table public.payments add column if not exists installment_sync_id text not null default '';
alter table public.payments add column if not exists settled_at bigint;
alter table public.expense_payments add column if not exists cheque_status text not null default 'PENDING';
alter table public.party_accounts add column if not exists staff_sync_id text not null default '';
alter table public.clinic_expenses add column if not exists due_date bigint;
alter table public.clinic_settings add column if not exists opening_minute integer not null default 0;
alter table public.clinic_settings add column if not exists closing_minute integer not null default 1440;

create unique index if not exists staff_active_google_identity
  on public.staff_members(account_user_id)
  where account_user_id <> '' and not is_deleted;

create unique index if not exists payment_one_receipt_per_installment
  on public.payments(owner_id, installment_sync_id)
  where installment_sync_id <> '' and not is_deleted;

create unique index if not exists party_one_active_payroll_account
  on public.party_accounts(owner_id, staff_sync_id)
  where staff_sync_id <> '' and not is_deleted;

create schema if not exists dental_private;
revoke all on schema dental_private from public, anon, authenticated;
grant usage on schema dental_private to authenticated;

create table if not exists dental_private.staff_invites (
  code uuid primary key default pg_catalog.gen_random_uuid(),
  owner_id text not null,
  staff_sync_id text not null,
  email text not null,
  expires_at timestamptz not null default (now() + interval '48 hours'),
  unique(owner_id, staff_sync_id)
);
alter table dental_private.staff_invites enable row level security;
revoke all on dental_private.staff_invites from public, anon, authenticated;

-- One membership per Google identity. Role labels do not imply owner privileges.
create or replace function dental_private.staff_permission(
  clinic text, module_bit integer, action_index integer
) returns boolean language plpgsql stable security definer set search_path = '' as $$
declare
  uid text := auth.uid()::text;
  policy text;
  masks integer[];
begin
  if uid is null or clinic is null or module_bit not between 0 and 10 or action_index not between 1 and 5 then
    return false;
  end if;
  if uid = clinic then
    return true;
  end if;
  select s.access_policy into policy from public.staff_members s
  where s.owner_id = clinic and s.account_user_id = uid and not s.is_deleted;
  if not found or policy !~ '^[0-9]{1,4}(,[0-9]{1,4}){4}$' then
    return false;
  end if;
  masks := pg_catalog.string_to_array(policy, ',')::integer[];
  if exists(select from pg_catalog.unnest(masks) m where m > 2047) then
    return false;
  end if;
  return (masks[1] & (1 << module_bit)) <> 0 and (masks[action_index] & (1 << module_bit)) <> 0;
end;
$$;
revoke all on function dental_private.staff_permission(text,integer,integer) from public, anon;
grant execute on function dental_private.staff_permission(text,integer,integer) to authenticated;

create or replace function dental_private.table_module(table_name text)
returns integer language sql immutable set search_path = '' as $$
  select case table_name
    when 'patients' then 0 when 'patient_documents' then 0
    when 'appointments' then 1 when 'app_calendar_events' then 1
    when 'treatments' then 2 when 'treatment_stages' then 2 when 'prescriptions' then 2
    when 'drug_templates' then 2 when 'treatment_templates' then 2
    when 'payments' then 3 when 'installments' then 3
    when 'vendors' then 3 when 'vendor_invoices' then 3
    when 'personal_transactions' then 3 when 'personal_sub_accounts' then 3
    when 'fixed_incomes' then 3 when 'children_expenses' then 3
    when 'clinic_expenses' then 4 when 'expense_payments' then 4 when 'party_accounts' then 4
    when 'lab_orders' then 5 when 'lab_services' then 5
    when 'equipment_maintenance' then 6
    when 'bank_accounts' then 8 when 'unregistered_bank_sms' then 8
    else -1 end
$$;
revoke all on function dental_private.table_module(text) from public, anon;
grant execute on function dental_private.table_module(text) to authenticated;

-- PostgREST merge uses INSERT ... ON CONFLICT also for an edit.
create or replace function dental_private.staff_may_upsert(clinic text, tbl text, key text)
returns boolean language plpgsql stable security definer set search_path = '' as $$
declare
  bit integer := dental_private.table_module(tbl);
  existing boolean;
begin
  if dental_private.staff_permission(clinic,bit,2) then return true; end if;
  if not (dental_private.staff_permission(clinic,bit,3) or dental_private.staff_permission(clinic,bit,4)) then
    return false;
  end if;
  execute format('select exists(select 1 from public.%I where owner_id=$1 and sync_id=$2)',tbl)
    into existing using clinic,key;
  return existing;
end
$$;
revoke all on function dental_private.staff_may_upsert(text,text,text) from public, anon;
grant execute on function dental_private.staff_may_upsert(text,text,text) to authenticated;

create or replace function dental_private.check_staff_cancellation()
returns trigger language plpgsql security invoker set search_path = '' as $$
declare
  old_row jsonb := to_jsonb(old);
  new_row jsonb := to_jsonb(new);
  bit integer := dental_private.table_module(tg_table_name);
  cancel boolean := ((new_row->>'is_deleted')::boolean is true and
    (old_row->>'is_deleted')::boolean is distinct from true) or
    (tg_table_name = 'appointments' and new_row->>'status' = 'CANCELED' and
      old_row->>'status' is distinct from 'CANCELED');
begin
  -- Bank balance and ledger projections run under their server-owned trigger functions.
  if current_user <> 'authenticated' or auth.uid()::text = old.owner_id then return new; end if;
  if cancel and not dental_private.staff_permission(old.owner_id,bit,4) then
    raise exception 'Cancellation requires delete permission' using errcode = '42501';
  end if;
  if not dental_private.staff_permission(old.owner_id,bit,3) and
    (not cancel or (old_row - array['is_deleted','is_archived','status','updated_at'])
      is distinct from (new_row - array['is_deleted','is_archived','status','updated_at'])) then
    raise exception 'Editing requires edit permission' using errcode = '42501';
  end if;
  return new;
end
$$;
revoke all on function dental_private.check_staff_cancellation() from public, anon, authenticated;

do $$
declare t text; bit integer;
begin
  foreach t in array array['patients','patient_documents','appointments','app_calendar_events','treatments',
    'treatment_stages','prescriptions','drug_templates','treatment_templates','payments','installments',
    'vendors','vendor_invoices','personal_transactions','personal_sub_accounts','fixed_incomes','children_expenses',
    'clinic_expenses','expense_payments','party_accounts','lab_orders','lab_services','equipment_maintenance',
    'bank_accounts','unregistered_bank_sms']
  loop
    bit := dental_private.table_module(t);
    execute format('drop policy if exists dp_staff_read on public.%I',t);
    execute format('drop policy if exists dp_staff_insert on public.%I',t);
    execute format('drop policy if exists dp_staff_update on public.%I',t);
    execute format('drop policy if exists dp_staff_delete on public.%I',t);
    execute format('create policy dp_staff_read on public.%I for select to authenticated using (dental_private.staff_permission(owner_id,%s,1))',t,bit);
    execute format('create policy dp_staff_insert on public.%I for insert to authenticated with check (dental_private.staff_may_upsert(owner_id,%L,sync_id))',t,t);
    execute format('create policy dp_staff_update on public.%I for update to authenticated using (dental_private.staff_permission(owner_id,%s,3) or dental_private.staff_permission(owner_id,%s,4)) with check (dental_private.staff_permission(owner_id,%s,3) or dental_private.staff_permission(owner_id,%s,4))',t,bit,bit,bit,bit);
    execute format('create policy dp_staff_delete on public.%I for delete to authenticated using (dental_private.staff_permission(owner_id,%s,4))',t,bit);
    execute format('drop trigger if exists dp_staff_cancel on public.%I',t);
    execute format('create trigger dp_staff_cancel before update on public.%I for each row execute function dental_private.check_staff_cancellation()',t);
  end loop;
end
$$;

drop policy if exists dp_read_own_staff on public.staff_members;
create policy dp_read_own_staff on public.staff_members for select to authenticated
  using (account_user_id = (select auth.uid()::text) and not is_deleted);

create or replace function dental_private.enforce_verified_staff_link()
returns trigger language plpgsql set search_path = '' as $$
begin
  if current_user = 'authenticated' and new.account_user_id <>
    (case when tg_op = 'INSERT' then '' else old.account_user_id end) then
    raise exception 'Use a verified invitation or revoke access' using errcode='42501';
  end if;
  return new;
end
$$;
revoke all on function dental_private.enforce_verified_staff_link() from public, anon, authenticated;
drop trigger if exists dp_verified_staff_link on public.staff_members;
create trigger dp_verified_staff_link before insert or update on public.staff_members
  for each row execute function dental_private.enforce_verified_staff_link();

drop policy if exists dp_read_visible_tombstones on public.sync_tombstones;
create policy dp_read_visible_tombstones on public.sync_tombstones for select to authenticated
  using (dental_private.staff_permission(owner_id,dental_private.table_module(collection_table),1)
    or collection_table = 'financial_ledger' and dental_private.staff_permission(owner_id,8,1));

drop policy if exists dp_read_staff_ledger on public.financial_ledger;
create policy dp_read_staff_ledger on public.financial_ledger for select to authenticated
  using (
    dental_private.staff_permission(owner_id,8,1)
    or source_type = 'PATIENT_PAYMENT' and dental_private.staff_permission(owner_id,3,1)
    or source_type = 'EXPENSE_PAYMENT' and dental_private.staff_permission(owner_id,4,1)
  );

drop policy if exists dp_create_staff_audit on public.audit_events;
create policy dp_create_staff_audit on public.audit_events for insert to authenticated
  with check (exists(select from public.staff_members s
    where s.owner_id = audit_events.owner_id and s.sync_id = audit_events.actor_staff_sync_id
      and s.account_user_id = (select auth.uid()::text) and not s.is_deleted));

create or replace function public.get_clinic_workspace()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare
  uid text := auth.uid()::text;
  actor public.staff_members%rowtype;
  clinic public.clinic_settings%rowtype;
begin
  if uid is null then raise exception 'Sign-in required' using errcode='42501'; end if;
  select s.* into actor from public.staff_members s where s.account_user_id=uid and not s.is_deleted;
  if not found then return jsonb_build_object('ownerId',uid); end if;
  select c.* into clinic from public.clinic_settings c where c.owner_id=actor.owner_id and not c.is_deleted
    order by c.updated_at desc limit 1;
  return jsonb_build_object(
    'ownerId', actor.owner_id,
    'staff', jsonb_build_object('syncId',actor.sync_id,'fullName',actor.full_name,'role',actor.role,'accessPolicy',actor.access_policy),
    'settings', jsonb_build_object('clinicName',clinic.clinic_name,'doctorName',clinic.doctor_name,
      'workingDays',clinic.working_days,'openingMinute',clinic.opening_minute,'closingMinute',clinic.closing_minute,
      'activeDoctorSyncId',clinic.active_doctor_sync_id)
  );
end
$$;

create or replace function public.create_clinic_invitation(p_staff_sync_id text, p_email text)
returns text language plpgsql security definer set search_path = '' as $$
declare
  uid text := auth.uid()::text;
  email text := lower(btrim(p_email));
  code uuid;
begin
  if uid is null or email is null or length(email) > 254 or email !~ '^[^@[:space:]]+@[^@[:space:]]+[.][^@[:space:]]+$'
    or not exists(select from public.staff_members where owner_id=uid and sync_id=p_staff_sync_id and not is_deleted) then
    raise exception 'A valid staff profile and email are required' using errcode='42501';
  end if;
  insert into dental_private.staff_invites(owner_id,staff_sync_id,email)
  values(uid,p_staff_sync_id,email)
  on conflict(owner_id,staff_sync_id) do update set email=excluded.email,code=excluded.code,expires_at=excluded.expires_at
  returning staff_invites.code into code;
  return code::text;
end
$$;

create or replace function public.accept_clinic_invitation(p_code uuid)
returns boolean language plpgsql security definer set search_path = '' as $$
declare
  uid uuid := auth.uid();
  invitation dental_private.staff_invites%rowtype;
begin
  select * into invitation from dental_private.staff_invites where code=p_code and expires_at > now() for update;
  if not found or uid is null or invitation.owner_id=uid::text or not exists(
    select from auth.users u where u.id=uid and u.email_confirmed_at is not null
      and lower(u.email)=invitation.email
      and (u.raw_app_meta_data->>'provider'='google' or coalesce(u.raw_app_meta_data->'providers','[]'::jsonb) ? 'google')
  ) then raise exception 'Invitation is invalid for this Google account' using errcode='42501'; end if;
  update public.staff_members set account_user_id=uid::text,
    updated_at=greatest(updated_at+1,(extract(epoch from clock_timestamp())*1000)::bigint)
    where sync_id=invitation.staff_sync_id and owner_id=invitation.owner_id
      and not is_deleted and (account_user_id='' or account_user_id=uid::text);
  if not found then raise exception 'Staff account cannot be linked' using errcode='42501'; end if;
  delete from dental_private.staff_invites where code=p_code;
  return true;
end
$$;

create or replace function public.revoke_clinic_staff(p_staff_sync_id text)
returns boolean language plpgsql security definer set search_path = '' as $$
declare uid text := auth.uid()::text;
begin
  update public.staff_members set account_user_id='',
    updated_at=greatest(updated_at+1,(extract(epoch from clock_timestamp())*1000)::bigint)
    where sync_id=p_staff_sync_id and owner_id=uid and not is_deleted;
  if not found then raise exception 'Staff access cannot be changed' using errcode='42501'; end if;
  delete from dental_private.staff_invites where owner_id=uid and staff_sync_id=p_staff_sync_id;
  return true;
end
$$;

revoke all on function public.get_clinic_workspace() from public,anon;
revoke all on function public.create_clinic_invitation(text,text) from public,anon;
revoke all on function public.accept_clinic_invitation(uuid) from public,anon;
revoke all on function public.revoke_clinic_staff(text) from public,anon;
grant execute on function public.get_clinic_workspace(), public.create_clinic_invitation(text,text),
  public.accept_clinic_invitation(uuid), public.revoke_clinic_staff(text) to authenticated;

-- Serialize reservation changes within a clinic. Check legacy rows as well as new rows.
create or replace function dental_private.reserve_clinic_slot()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  if new.is_deleted or new.is_archived or new.is_completed or new.status in ('COMPLETED','CANCELED') then return new; end if;
  if tg_op='UPDATE' and not old.is_deleted and not old.is_archived and not old.is_completed
     and old.status not in ('COMPLETED','CANCELED') and
     row(new.date,new.duration_minutes,new.unit,new.patient_sync_id,new.doctor_sync_id)
       is not distinct from row(old.date,old.duration_minutes,old.unit,old.patient_sync_id,old.doctor_sync_id)
     then return new; end if;
  if new.duration_minutes not between 10 and 480 or new.date not between 0 and 253402300799999 then
    raise exception 'Invalid appointment time' using errcode='22023';
  end if;
  perform pg_advisory_xact_lock(hashtextextended(new.owner_id, 703));
  if exists (
    select from public.appointments a where a.owner_id=new.owner_id and a.sync_id<>new.sync_id
      and not a.is_deleted and not a.is_archived and not a.is_completed and a.status not in ('COMPLETED','CANCELED')
      and a.date < new.date + new.duration_minutes*60000::bigint
      and new.date < a.date + least(480,greatest(10,coalesce(nullif(a.duration_minutes,0),30)))*60000::bigint
      and (coalesce(nullif(a.unit,''),'UNIT_1')=coalesce(nullif(new.unit,''),'UNIT_1')
        or new.patient_sync_id<>'' and a.patient_sync_id=new.patient_sync_id
        or new.doctor_sync_id<>'' and a.doctor_sync_id=new.doctor_sync_id)
  ) then raise exception 'APPOINTMENT_CONFLICT' using errcode='23P01'; end if;
  return new;
end
$$;
revoke all on function dental_private.reserve_clinic_slot() from public,anon,authenticated;
drop trigger if exists dp_reserve_slot on public.appointments;
create trigger dp_reserve_slot before insert or update on public.appointments
  for each row execute function dental_private.reserve_clinic_slot();

-- Membership controls access to the clinic's media, even after the original uploader leaves.
create or replace function dental_private.staff_media_access(bucket text, object_name text, action_index integer)
returns boolean language plpgsql stable security definer set search_path = '' as $$
declare
  clinic text := split_part(object_name,'/',1);
  category text := split_part(object_name,'/',2);
begin
  if split_part(object_name,'/',3) <> '' and split_part(object_name,'/',4) = '' then
    if bucket = 'patient_media' and category = 'patients' then
      return dental_private.staff_permission(clinic,0,action_index);
    elsif bucket = 'patient_media' and category = 'cheques' then
      return dental_private.staff_permission(clinic,3,action_index);
    elsif bucket = 'clinic_assets' and category = 'vendor-invoices' then
      return dental_private.staff_permission(clinic,3,action_index);
    elsif bucket = 'clinic_assets' and category = 'expense-invoices' then
      return dental_private.staff_permission(clinic,4,action_index);
    end if;
  end if;
  if action_index <> 1 then return false; end if;
  if bucket = 'patient_media' then
    return (dental_private.staff_permission(clinic,0,1) and (
        exists(select from public.patients where owner_id=clinic and not is_deleted
          and (photo_file_id=object_name or signature_file_id=object_name))
        or exists(select from public.patient_documents where owner_id=clinic and not is_deleted and file_id=object_name)))
      or (dental_private.staff_permission(clinic,3,1) and
        exists(select from public.payments where owner_id=clinic and not is_deleted and cheque_photo_file_id=object_name));
  elsif bucket = 'clinic_assets' then
    return (dental_private.staff_permission(clinic,4,1) and
        exists(select from public.clinic_expenses where owner_id=clinic and not is_deleted and invoice_photo_file_id=object_name))
      or (dental_private.staff_permission(clinic,3,1) and (
        exists(select from public.vendor_invoices where owner_id=clinic and not is_deleted and document_file_id=object_name)
        or exists(select from public.vendors where owner_id=clinic and not is_deleted and invoice_photo_file_id=object_name)));
  end if;
  return false;
end
$$;
revoke all on function dental_private.staff_media_access(text,text,integer) from public, anon;
grant execute on function dental_private.staff_media_access(text,text,integer) to authenticated;

drop policy if exists dental_media_read on storage.objects;
create policy dental_media_read on storage.objects for select to authenticated using (
  bucket_id in ('patient_media','clinic_assets') and (
    split_part(name,'/',1)=(select auth.uid()::text) or
    strpos(name,'/')=0 and owner=(select auth.uid()) or
    dental_private.staff_media_access(bucket_id,name,1)));

drop policy if exists dental_media_insert on storage.objects;
create policy dental_media_insert on storage.objects for insert to authenticated with check (
  bucket_id in ('patient_media','clinic_assets') and (
    split_part(name,'/',1)=(select auth.uid()::text) or
    dental_private.staff_media_access(bucket_id,name,2) or
    dental_private.staff_media_access(bucket_id,name,3)));

drop policy if exists dental_media_update on storage.objects;
create policy dental_media_update on storage.objects for update to authenticated using (
  bucket_id in ('patient_media','clinic_assets') and (
    split_part(name,'/',1)=(select auth.uid()::text) or
    dental_private.staff_media_access(bucket_id,name,2) or
    dental_private.staff_media_access(bucket_id,name,3)))
with check (
  bucket_id in ('patient_media','clinic_assets') and (
    split_part(name,'/',1)=(select auth.uid()::text) or
    dental_private.staff_media_access(bucket_id,name,2) or
    dental_private.staff_media_access(bucket_id,name,3)));

drop policy if exists dental_media_delete on storage.objects;
create policy dental_media_delete on storage.objects for delete to authenticated using (
  bucket_id in ('patient_media','clinic_assets') and (
    split_part(name,'/',1)=(select auth.uid()::text) or
    strpos(name,'/')=0 and owner=(select auth.uid())));

notify pgrst, 'reload schema';
commit;
