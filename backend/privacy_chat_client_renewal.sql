begin;

create or replace function privacy_chat.request_renewal()
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  me uuid := (select auth.uid());
  mail text;
  admin_user boolean;
  enabled boolean;
  existing_id uuid;
  existing_status text;
  existing_reason text;
  existing_note text;
  new_id uuid;
begin
  if me is null then
    raise exception 'Sign in required' using errcode='42501';
  end if;

  select lower(u.email)
    into mail
    from auth.users u
   where u.id = me
     and u.email_confirmed_at is not null;

  if mail is null then
    raise exception 'Verify your email first' using errcode='42501';
  end if;

  select exists (
    select 1
      from privacy_chat.admin_emails a
     where a.email = mail
  ) into admin_user;

  if admin_user then
    raise exception 'Admin accounts use free testing access' using errcode='42501';
  end if;

  select p.enabled
    into enabled
    from privacy_chat.people p
   where p.id = me
   for update;

  if not found or enabled is distinct from true then
    raise exception 'Account deactivated' using errcode='42501';
  end if;

  if exists (
    select 1
      from public.privacy_payments p
     where p.user_id = me
       and p.status = 'pending'
  ) then
    select r.id, r.status, r.reason, r.admin_note
      into existing_id, existing_status, existing_reason, existing_note
      from privacy_chat.payment_requests r
     where r.user_id = me
       and r.status = 'pending'
     order by r.created_at desc
     limit 1;

    if found then
      return jsonb_build_object(
        'id', existing_id,
        'status', existing_status,
        'reason', existing_reason,
        'admin_note', existing_note
      );
    end if;

    raise exception 'A payment is already awaiting Admin review' using errcode='22023';
  end if;

  select r.id, r.status, r.reason, r.admin_note
    into existing_id, existing_status, existing_reason, existing_note
    from privacy_chat.payment_requests r
   where r.user_id = me
     and r.status in ('requested', 'rejected')
   order by r.created_at desc
   limit 1;

  if found then
    return jsonb_build_object(
      'id', existing_id,
      'status', existing_status,
      'reason', existing_reason,
      'admin_note', existing_note
    );
  end if;

  insert into privacy_chat.payment_requests(user_id, created_by, reason, amount_paise)
  values(me, me, 'Monthly subscription renewal', 10000)
  returning id into new_id;

  return jsonb_build_object(
    'id', new_id,
    'status', 'requested',
    'reason', 'Monthly subscription renewal'
  );
end;
$$;

revoke all on function privacy_chat.request_renewal() from public, anon;
grant execute on function privacy_chat.request_renewal() to authenticated;

create or replace function public.privacy_request_renewal()
returns jsonb
language sql
security invoker
set search_path = ''
as $$
  select privacy_chat.request_renewal()
$$;

revoke all on function public.privacy_request_renewal() from public, anon;
grant execute on function public.privacy_request_renewal() to authenticated;

commit;
