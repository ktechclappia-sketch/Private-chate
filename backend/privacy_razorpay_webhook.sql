begin;

create table if not exists public.privacy_gateway_orders (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  provider text not null default 'razorpay' check (provider = 'razorpay'),
  amount_paise integer not null default 10000 check (amount_paise = 10000),
  status text not null default 'creating' check (status in ('creating','created','paid','failed')),
  gateway_link_id text unique,
  gateway_payment_id text unique,
  checkout_url text,
  created_at timestamptz not null default now(),
  paid_at timestamptz
);
create index if not exists privacy_gateway_orders_user_recent
  on public.privacy_gateway_orders(user_id, created_at desc);
alter table public.privacy_gateway_orders enable row level security;
revoke all on public.privacy_gateway_orders from public, anon, authenticated;
grant all on public.privacy_gateway_orders to service_role;

create or replace function public.privacy_create_gateway_order(p_user_id uuid)
returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare v_order public.privacy_gateway_orders%rowtype;
begin
  if p_user_id is null then raise exception 'Signed-in user required' using errcode='42501'; end if;
  perform pg_advisory_xact_lock(hashtextextended(p_user_id::text, 0));

  if not exists (
    select 1 from auth.users u join privacy_chat.people p on p.id=u.id
    where u.id=p_user_id and u.email_confirmed_at is not null and p.enabled
      and not exists (select 1 from privacy_chat.admin_emails a where a.email=lower(u.email))
  ) then raise exception 'Verified, active customer account required' using errcode='42501'; end if;

  if exists (select 1 from public.privacy_payments p where p.user_id=p_user_id and p.status='pending') then
    raise exception 'A manual payment proof is already awaiting review' using errcode='22023';
  end if;

  select * into v_order from public.privacy_gateway_orders
  where user_id=p_user_id and status in ('creating','created')
    and created_at > now() - interval '45 minutes'
  order by created_at desc limit 1 for update;

  if found then
    if v_order.checkout_url is null then
      raise exception 'Payment link is being prepared; please try again shortly' using errcode='22023';
    end if;
    return jsonb_build_object('id',v_order.id,'checkout_url',v_order.checkout_url,'reused',true);
  end if;

  insert into public.privacy_gateway_orders(user_id) values(p_user_id) returning * into v_order;
  return jsonb_build_object('id',v_order.id,'amount_paise',v_order.amount_paise,'reused',false);
end
$$;
revoke all on function public.privacy_create_gateway_order(uuid) from public, anon, authenticated;
grant execute on function public.privacy_create_gateway_order(uuid) to service_role;

create or replace function public.privacy_attach_gateway_link(p_order_id uuid,p_link_id text,p_checkout_url text)
returns void language plpgsql security definer set search_path = ''
as $$
begin
  if p_link_id is null or p_link_id !~ '^plink_[A-Za-z0-9]+$'
     or p_checkout_url is null or p_checkout_url !~ '^https://rzp\.io/' then
    raise exception 'Invalid Razorpay payment link data' using errcode='22023';
  end if;
  update public.privacy_gateway_orders
     set status='created',gateway_link_id=p_link_id,checkout_url=p_checkout_url
   where id=p_order_id and status='creating' and provider='razorpay';
  if not found then raise exception 'Gateway order not found or no longer open' using errcode='22023'; end if;
end
$$;
revoke all on function public.privacy_attach_gateway_link(uuid,text,text) from public, anon, authenticated;
grant execute on function public.privacy_attach_gateway_link(uuid,text,text) to service_role;

create or replace function public.privacy_fail_gateway_order(p_order_id uuid)
returns void language sql security definer set search_path = ''
as $$ update public.privacy_gateway_orders set status='failed' where id=p_order_id and status='creating' $$;
revoke all on function public.privacy_fail_gateway_order(uuid) from public, anon, authenticated;
grant execute on function public.privacy_fail_gateway_order(uuid) to service_role;

create or replace function public.privacy_capture_gateway_order(
  p_order_id uuid,p_link_id text,p_gateway_payment_id text,p_amount_paise integer,p_currency text
)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare v_order public.privacy_gateway_orders%rowtype; v_payment uuid;
begin
  select * into v_order from public.privacy_gateway_orders where id=p_order_id for update;
  if not found then raise exception 'Gateway order not found' using errcode='22023'; end if;
  if v_order.status='paid' then
    if v_order.gateway_payment_id=p_gateway_payment_id and v_order.gateway_link_id=p_link_id then
      return jsonb_build_object('status','already_processed');
    end if;
    raise exception 'Gateway order was already paid with a different payment' using errcode='23505';
  end if;
  if v_order.provider <> 'razorpay' or v_order.status <> 'created'
     or v_order.gateway_link_id is distinct from p_link_id
     or p_gateway_payment_id is null or p_gateway_payment_id !~ '^pay_[A-Za-z0-9]+$'
     or p_amount_paise <> v_order.amount_paise or p_currency <> 'INR' then
    raise exception 'Payment details do not match the open order' using errcode='22023';
  end if;
  insert into public.privacy_payments(user_id,amount_paise,upi_reference,status)
  values(v_order.user_id,v_order.amount_paise,p_gateway_payment_id,'pending')
  returning id into v_payment;
  perform public.privacy_approve_payment(v_payment);
  update public.privacy_gateway_orders
     set status='paid',gateway_payment_id=p_gateway_payment_id,paid_at=now()
   where id=p_order_id;
  return jsonb_build_object('status','activated','payment_id',v_payment);
end
$$;
revoke all on function public.privacy_capture_gateway_order(uuid,text,text,integer,text) from public, anon, authenticated;
grant execute on function public.privacy_capture_gateway_order(uuid,text,text,integer,text) to service_role;

commit;
