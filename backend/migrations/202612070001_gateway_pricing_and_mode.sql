begin;

alter table public.privacy_payments
  drop constraint if exists privacy_payments_amount_paise_check,
  add constraint privacy_payments_positive_amount check (amount_paise between 100 and 10000000);

alter table public.privacy_gateway_orders
  add column gateway_mode text check (gateway_mode in ('test','live')),
  drop constraint if exists privacy_gateway_orders_amount_paise_check,
  add constraint privacy_gateway_orders_positive_amount check (amount_paise between 100 and 10000000);

create or replace function public.privacy_create_gateway_order(p_user_id uuid, p_mode text)
returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare v_order public.privacy_gateway_orders%rowtype;
        v_amount integer;
begin
  if p_user_id is null then raise exception 'Signed-in user required' using errcode='42501'; end if;
  if p_mode is null or p_mode not in ('test','live') then
    raise exception 'Invalid Razorpay mode' using errcode='22023';
  end if;
  perform pg_advisory_xact_lock(hashtextextended(p_user_id::text, 0));

  if not exists (
    select 1 from auth.users u join privacy_chat.people p on p.id=u.id
    where u.id=p_user_id and u.email_confirmed_at is not null and p.enabled
      and not exists (select 1 from privacy_chat.admin_emails a where a.email=lower(u.email))
  ) then raise exception 'Verified, active customer account required' using errcode='42501'; end if;

  if exists (select 1 from public.privacy_payments p where p.user_id=p_user_id and p.status='pending') then
    raise exception 'A manual payment proof is already awaiting review' using errcode='22023';
  end if;

  select monthly_amount_paise - discount_paise into strict v_amount
    from privacy_chat.subscription_pricing where id=1;

  select * into v_order from public.privacy_gateway_orders
  where user_id=p_user_id and gateway_mode=p_mode and amount_paise=v_amount
    and status in ('creating','created')
    and created_at > now() - interval '45 minutes'
  order by created_at desc limit 1 for update;

  if found then
    if v_order.checkout_url is null then
      raise exception 'Payment link is being prepared; please try again shortly' using errcode='22023';
    end if;
    return jsonb_build_object('id',v_order.id,'checkout_url',v_order.checkout_url,'amount_paise',v_order.amount_paise,'reused',true);
  end if;

  insert into public.privacy_gateway_orders(user_id, gateway_mode, amount_paise) values(p_user_id, p_mode, v_amount) returning * into v_order;
  return jsonb_build_object('id',v_order.id,'amount_paise',v_order.amount_paise,'reused',false);
end
$$;
revoke all on function public.privacy_create_gateway_order(uuid,text) from public, anon, authenticated;
grant execute on function public.privacy_create_gateway_order(uuid,text) to service_role;

create or replace function public.privacy_capture_gateway_order(
  p_order_id uuid,p_link_id text,p_gateway_payment_id text,p_amount_paise integer,p_currency text,p_mode text
)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare v_order public.privacy_gateway_orders%rowtype; v_payment uuid;
begin
  select * into v_order from public.privacy_gateway_orders where id=p_order_id for update;
  if not found then raise exception 'Gateway order not found' using errcode='22023'; end if;
  if p_mode is null or p_mode not in ('test','live')
     or (v_order.gateway_mode is not null and v_order.gateway_mode <> p_mode) then
    raise exception 'Payment mode does not match the order' using errcode='22023';
  end if;
  if v_order.status='paid' then
    if v_order.gateway_payment_id=p_gateway_payment_id and v_order.gateway_link_id=p_link_id then
      return jsonb_build_object('status','already_processed');
    end if;
    raise exception 'Gateway order was already paid with a different payment' using errcode='23505';
  end if;
  if v_order.provider <> 'razorpay' or v_order.status <> 'created'
     or v_order.gateway_link_id is distinct from p_link_id
     or p_gateway_payment_id is null or p_gateway_payment_id !~ '^pay_[A-Za-z0-9]+$'
     or p_amount_paise is distinct from v_order.amount_paise or p_currency is distinct from 'INR' then
    raise exception 'Payment details do not match the open order' using errcode='22023';
  end if;
  -- Record verified QA events without granting paid access or adding to collection.
  if p_mode='test' then
    update public.privacy_gateway_orders
      set status='paid',gateway_payment_id=p_gateway_payment_id,paid_at=now()
      where id=p_order_id;
    return jsonb_build_object('status','test_payment_verified');
  end if;
  perform pg_advisory_xact_lock(hashtextextended(v_order.user_id::text, 1));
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
revoke all on function public.privacy_capture_gateway_order(uuid,text,text,integer,text,text) from public, anon, authenticated;
grant execute on function public.privacy_capture_gateway_order(uuid,text,text,integer,text,text) to service_role;

commit;
