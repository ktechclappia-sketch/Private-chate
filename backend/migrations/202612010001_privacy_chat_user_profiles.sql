begin;

alter table privacy_chat.people
  add column if not exists full_name text,
  add column if not exists mobile text;

create or replace function privacy_chat.register_self(p_full_name text, p_mobile text)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
  me uuid := (select auth.uid());
  account_email text;
  full_name_value text := nullif(trim(coalesce(p_full_name,'')),'');
  mobile_value text := regexp_replace(trim(coalesce(p_mobile,'')),'[[:space:]()-]','','g');
  is_complete boolean;
begin
  if me is null then raise exception 'Sign in required' using errcode='42501'; end if;
  select lower(u.email) into account_email
    from auth.users u where u.id=me and u.email_confirmed_at is not null;
  if account_email is null then raise exception 'Verify your email first' using errcode='42501'; end if;

  if full_name_value is not null and length(full_name_value) not between 2 and 100 then
    raise exception 'Full name must contain 2 to 100 characters' using errcode='22023';
  end if;
  if mobile_value <> '' and mobile_value !~ '^\+?[0-9]{10,15}$' then
    raise exception 'Enter a valid mobile number' using errcode='22023';
  end if;

  insert into privacy_chat.people(id,full_name,mobile)
    values(me,full_name_value,nullif(mobile_value,''))
  on conflict(id) do update set
    full_name=coalesce(excluded.full_name,privacy_chat.people.full_name),
    mobile=coalesce(excluded.mobile,privacy_chat.people.mobile);

  select full_name is not null and mobile is not null into is_complete
    from privacy_chat.people where id=me;
  return jsonb_build_object('complete',coalesce(is_complete,false));
end
$$;
revoke all on function privacy_chat.register_self(text,text) from public,anon;
grant execute on function privacy_chat.register_self(text,text) to authenticated;

create or replace function public.privacy_register_self(p_full_name text, p_mobile text)
returns jsonb language sql security invoker set search_path = ''
as $$ select privacy_chat.register_self(p_full_name,p_mobile) $$;
revoke all on function public.privacy_register_self(text,text) from public,anon;
grant execute on function public.privacy_register_self(text,text) to authenticated;

create or replace function privacy_chat.admin_users()
returns jsonb language plpgsql stable security definer set search_path = ''
as $$
declare result jsonb;
begin
  if not exists (
    select 1 from auth.users u
    join privacy_chat.admin_emails a on a.email=lower(u.email)
    left join privacy_chat.people p on p.id=u.id
    where u.id=(select auth.uid()) and u.email_confirmed_at is not null and coalesce(p.enabled,true)
  ) then raise exception 'Admin required' using errcode='42501'; end if;

  with app_users as (
    select id from privacy_chat.people
    union
    select id from auth.users where raw_user_meta_data->>'registration_app'='privacy_chat'
  ), user_rows as (
    select u.id,u.email,p.full_name,p.mobile,u.created_at,
      s.starts_at as start,s.ends_at as "end",
      u.email_confirmed_at is not null as email_confirmed,
      coalesce(p.enabled,true) as enabled,coalesce(p.free_testing,false) as free_testing,
      a.email is not null as is_admin,
      case when p.enabled=false then 'Deactivated'
        when u.email_confirmed_at is null then 'Inactive'
        when a.email is not null then 'Admin free'
        when p.free_testing then 'Free testing'
        when s.ends_at<=now() then 'Expired'
        when s.starts_at<=now() and now()<s.ends_at then 'Active'
        else 'Inactive' end as status
    from app_users x
    join auth.users u on u.id=x.id
    left join privacy_chat.people p on p.id=u.id
    left join public.privacy_subscriptions s on s.user_id=u.id
    left join privacy_chat.admin_emails a on a.email=lower(u.email)
  )
  select coalesce(jsonb_agg(to_jsonb(user_rows) order by lower(email),id),'[]'::jsonb)
    into result from user_rows;
  return result;
end
$$;
revoke all on function privacy_chat.admin_users() from public,anon;
grant execute on function privacy_chat.admin_users() to authenticated;

create or replace function public.privacy_admin_users()
returns jsonb language sql security invoker set search_path = ''
as $$ select privacy_chat.admin_users() $$;
revoke all on function public.privacy_admin_users() from public,anon;
grant execute on function public.privacy_admin_users() to authenticated;

commit;
