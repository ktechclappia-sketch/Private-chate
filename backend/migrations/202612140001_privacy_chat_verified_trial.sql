begin;

-- Grant a single trial to newly verified Privacy Chat accounts.
-- Other apps sharing auth.users, existing trials, and paid terms are preserved.
create function privacy_chat.start_verified_trial()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  verified_at timestamptz := new.email_confirmed_at;
begin
  if verified_at is null
     or new.raw_user_meta_data->>'registration_app' is distinct from 'privacy_chat'
     or exists (select 1 from privacy_chat.admin_emails a where lower(a.email) = lower(new.email))
  then
    return new;
  end if;

  if tg_op = 'UPDATE' then
    if old.email_confirmed_at is not null then
      return new;
    end if;
  end if;

  perform pg_advisory_xact_lock(hashtextextended(new.id::text, 1));

  if exists (select 1 from privacy_chat.trial_claims where user_id = new.id)
     or exists (select 1 from public.privacy_subscriptions where user_id = new.id)
  then
    return new;
  end if;

  insert into public.privacy_subscriptions(user_id, starts_at, ends_at)
  values (new.id, verified_at, verified_at + interval '24 hours')
  on conflict (user_id) do nothing;

  if found then
    insert into privacy_chat.trial_claims(user_id, claimed_at)
    values (new.id, verified_at)
    on conflict (user_id) do nothing;
  end if;

  return new;
end
$$;

revoke all on function privacy_chat.start_verified_trial() from public, anon, authenticated;

create trigger privacy_chat_trial_on_confirmation
after insert or update of email_confirmed_at on auth.users
for each row execute function privacy_chat.start_verified_trial();

commit;
