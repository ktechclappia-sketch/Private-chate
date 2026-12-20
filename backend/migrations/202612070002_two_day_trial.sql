begin;

create table privacy_chat.trial_claims (
  user_id uuid primary key references auth.users(id) on delete cascade,
  claimed_at timestamptz not null default now()
);
alter table privacy_chat.trial_claims enable row level security;
revoke all on privacy_chat.trial_claims from public, anon, authenticated;

create function public.privacy_claim_trial()
returns boolean
language plpgsql security definer set search_path = ''
as $$
declare
  v_user uuid := (select auth.uid());
  v_start timestamptz := now();
begin
  if not exists (
    select 1 from auth.users u join privacy_chat.people p on p.id=u.id
    where u.id=v_user and u.email_confirmed_at is not null and p.enabled
      and not exists (select 1 from privacy_chat.admin_emails a where a.email=lower(u.email))
  ) then
    raise exception 'Verified, active customer account required' using errcode='42501';
  end if;

  perform pg_advisory_xact_lock(hashtextextended(v_user::text, 1));
  if exists (select 1 from privacy_chat.trial_claims where user_id=v_user) then
    return false;
  end if;
  insert into public.privacy_subscriptions(user_id, starts_at, ends_at)
    values(v_user, v_start, v_start+interval '48 hours')
    on conflict(user_id) do nothing;
  if not found then
    return false;
  end if;
  insert into privacy_chat.trial_claims(user_id, claimed_at) values(v_user, v_start);
  return true;
end
$$;
revoke all on function public.privacy_claim_trial() from public, anon, authenticated;
grant execute on function public.privacy_claim_trial() to authenticated;

commit;
