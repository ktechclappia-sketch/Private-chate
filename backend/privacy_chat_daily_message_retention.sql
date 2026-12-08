-- Automatic daily deletion was canceled.
-- This retirement migration deactivates the old job if it exists. It never deletes messages.
do $$
declare
  existing_job bigint;
begin
  select jobid into existing_job
  from cron.job
  where jobname = 'privacy-chat-daily-message-cleanup'
  order by jobid desc
  limit 1;

  if existing_job is not null then
    perform cron.alter_job(job_id := existing_job, active := false);
  end if;
end
$$;
