-- Privacy Chat retention policy.
-- Run daily at 00:15 Asia/Kolkata (18:45 UTC).
-- Photos are stored in privacy_chat.messages.photo, so deleting a message also removes its attached photo.
-- Accounts, rooms, members, active sessions, subscriptions, payment rows, and payment proof screenshots remain untouched.
-- Users must export a ZIP backup from the app before the daily cleanup.

create extension if not exists pg_cron with schema pg_catalog;

grant usage on schema cron to postgres;
grant all privileges on all tables in schema cron to postgres;

do $$
declare
  existing_job bigint;
begin
  select jobid into existing_job
  from cron.job
  where jobname = 'privacy-chat-daily-message-cleanup';

  if existing_job is not null then
    perform cron.unschedule(existing_job);
  end if;
end
$$;

select cron.schedule(
  'privacy-chat-daily-message-cleanup',
  '45 18 * * *',
  $job$
    delete from privacy_chat.messages
    where sent_at < (
      date_trunc('day', now() at time zone 'Asia/Kolkata')
      at time zone 'Asia/Kolkata'
    );
  $job$
);
