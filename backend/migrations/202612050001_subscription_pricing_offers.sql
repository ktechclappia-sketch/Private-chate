begin;
create table if not exists privacy_chat.subscription_pricing (
 id smallint primary key default 1 check (id=1),
 monthly_amount_paise integer not null default 10000 check (monthly_amount_paise between 100 and 10000000),
 discount_paise integer not null default 0 check (discount_paise >= 0 and discount_paise <= monthly_amount_paise-100),
 offer_title text not null default '' check (length(offer_title)<=80),
 updated_by uuid references auth.users(id) on delete set null,
 updated_at timestamptz not null default now()
);
alter table privacy_chat.subscription_pricing enable row level security;
revoke all on privacy_chat.subscription_pricing from public,anon,authenticated;
insert into privacy_chat.subscription_pricing(id,monthly_amount_paise,discount_paise,offer_title)
 values(1,10000,0,'') on conflict(id) do nothing;

alter table privacy_chat.payment_requests drop constraint if exists payment_requests_amount_paise_check;
alter table privacy_chat.payment_requests add column if not exists base_amount_paise integer;
alter table privacy_chat.payment_requests add column if not exists discount_paise integer;
alter table privacy_chat.payment_requests add column if not exists offer_title text;
update privacy_chat.payment_requests set base_amount_paise=amount_paise where base_amount_paise is null;
update privacy_chat.payment_requests set discount_paise=0 where discount_paise is null;
update privacy_chat.payment_requests set offer_title='' where offer_title is null;
alter table privacy_chat.payment_requests alter column base_amount_paise set default 10000;
alter table privacy_chat.payment_requests alter column base_amount_paise set not null;
alter table privacy_chat.payment_requests alter column discount_paise set default 0;
alter table privacy_chat.payment_requests alter column discount_paise set not null;
alter table privacy_chat.payment_requests alter column offer_title set default '';
alter table privacy_chat.payment_requests alter column offer_title set not null;
do $$ begin
 if not exists(select 1 from pg_constraint where conrelid='privacy_chat.payment_requests'::regclass and conname='payment_requests_amount_snapshot_check') then
  alter table privacy_chat.payment_requests add constraint payment_requests_amount_snapshot_check
   check(amount_paise=base_amount_paise-discount_paise and amount_paise>=100
     and base_amount_paise between 100 and 10000000
     and discount_paise between 0 and base_amount_paise-100
     and length(offer_title)<=80);
 end if;
end $$;


create or replace function privacy_chat.payment_request_action(op text,args jsonb)
returns jsonb language plpgsql security definer set search_path=''
as $payment_request$
declare
 me uuid := (select auth.uid());
 mail text;
 is_admin boolean;
 target uuid;
 request_id uuid;
 reason_text text;
 utr text;
 object_path text;
 request_row privacy_chat.payment_requests%rowtype;
 new_payment uuid;
 result jsonb;
 enabled boolean;
 pricing_row privacy_chat.subscription_pricing%rowtype;
 base_price integer;
 discount_price integer;
 final_price integer;
 offer_name text;
begin
 select lower(email) into mail from auth.users where id=me and email_confirmed_at is not null;
 if mail is null then raise exception 'Verify your email first' using errcode='42501'; end if;
 select exists(select 1 from privacy_chat.admin_emails where email=mail) into is_admin;
 select coalesce(p.enabled,true) into enabled from privacy_chat.people p where p.id=me;
 if enabled is false then raise exception 'Account deactivated' using errcode='42501'; end if;

 if op='pricing_get' then
  select * into pricing_row from privacy_chat.subscription_pricing where id=1;
  if not found then raise exception 'Subscription pricing is not configured'; end if;
  return jsonb_build_object('monthly_amount_paise',pricing_row.monthly_amount_paise,
    'discount_paise',pricing_row.discount_paise,
    'final_amount_paise',pricing_row.monthly_amount_paise-pricing_row.discount_paise,
    'offer_title',pricing_row.offer_title);

 elsif op='set_pricing' then
  if not is_admin then raise exception 'Admin required' using errcode='42501'; end if;
  base_price := (args->>'monthly_amount_paise')::integer;
  discount_price := (args->>'discount_paise')::integer;
  offer_name := trim(coalesce(args->>'offer_title',''));
  if base_price not between 100 and 10000000 then raise exception 'Monthly price must be between ₹1 and ₹100000' using errcode='22023'; end if;
  if discount_price < 0 or discount_price > base_price-100 then raise exception 'Discount must leave at least ₹1 to pay' using errcode='22023'; end if;
  if length(offer_name)>80 then raise exception 'Offer name must be 80 characters or less' using errcode='22023'; end if;
  insert into privacy_chat.subscription_pricing(id,monthly_amount_paise,discount_paise,offer_title,updated_by,updated_at)
   values(1,base_price,discount_price,offer_name,me,now())
   on conflict(id) do update set monthly_amount_paise=excluded.monthly_amount_paise,
    discount_paise=excluded.discount_paise,offer_title=excluded.offer_title,updated_by=excluded.updated_by,updated_at=now()
   returning * into pricing_row;
  return jsonb_build_object('monthly_amount_paise',pricing_row.monthly_amount_paise,
    'discount_paise',pricing_row.discount_paise,
    'final_amount_paise',pricing_row.monthly_amount_paise-pricing_row.discount_paise,
    'offer_title',pricing_row.offer_title);

 elsif op='request_payment' then
  if is_admin then raise exception 'Admin accounts do not need a paid subscription' using errcode='22023'; end if;
  if exists(select 1 from public.privacy_payments p where p.user_id=me and p.status='pending') then
    raise exception 'A payment is already awaiting admin review' using errcode='22023';
  end if;
  select * into request_row from privacy_chat.payment_requests r
   where r.user_id=me and r.status='requested' order by r.created_at desc limit 1;
  if found then return jsonb_build_object('id',request_row.id,'status',request_row.status); end if;
  select * into pricing_row from privacy_chat.subscription_pricing where id=1;
  if not found then raise exception 'Subscription pricing is not configured'; end if;
  base_price:=pricing_row.monthly_amount_paise;discount_price:=pricing_row.discount_paise;
  final_price:=base_price-discount_price;offer_name:=pricing_row.offer_title;
  insert into privacy_chat.payment_requests(user_id,created_by,reason,amount_paise,base_amount_paise,discount_paise,offer_title)
   values(me,me,'Monthly Privacy Chat subscription',final_price,base_price,discount_price,offer_name)
   returning id into request_id;
  return jsonb_build_object('id',request_id,'status','requested','amount_paise',final_price,
   'base_amount_paise',base_price,'discount_paise',discount_price,'offer_title',offer_name);

 elsif op='create_request' then
  if not is_admin then raise exception 'Admin required' using errcode='42501'; end if;
  target := (args->>'user_id')::uuid;
  reason_text := trim(coalesce(args->>'reason',''));
  if length(reason_text) not between 5 and 500 then raise exception 'Add a reason (5–500 characters)' using errcode='22023'; end if;
  if not exists(select 1 from auth.users u left join privacy_chat.people p on p.id=u.id
     where u.id=target and u.email_confirmed_at is not null and coalesce(p.enabled,true)
       and (p.id is not null or u.raw_user_meta_data->>'registration_app'='privacy_chat')
       and not exists(select 1 from privacy_chat.admin_emails a where a.email=lower(u.email))) then
    raise exception 'Privacy Chat user not found or disabled' using errcode='22023';
  end if;
  if exists(select 1 from public.privacy_payments p where p.user_id=target and p.status='pending') then
    raise exception 'This user already has a payment awaiting review' using errcode='22023';
  end if;
  select * into pricing_row from privacy_chat.subscription_pricing where id=1;
  if not found then raise exception 'Subscription pricing is not configured'; end if;
  base_price:=pricing_row.monthly_amount_paise;discount_price:=pricing_row.discount_paise;
  final_price:=base_price-discount_price;offer_name:=pricing_row.offer_title;
  insert into privacy_chat.payment_requests(user_id,created_by,reason,amount_paise,base_amount_paise,discount_paise,offer_title)
   values(target,me,reason_text,final_price,base_price,discount_price,offer_name) returning id into request_id;
  return jsonb_build_object('id',request_id,'status','requested','amount_paise',final_price,
   'base_amount_paise',base_price,'discount_paise',discount_price,'offer_title',offer_name);

 elsif op='my_requests' then
  select coalesce(jsonb_agg(jsonb_build_object('id',r.id,'reason',r.reason,'amount_paise',r.amount_paise,
     'base_amount_paise',r.base_amount_paise,'discount_paise',r.discount_paise,'offer_title',r.offer_title,'status',r.status,'created_at',r.created_at,'submitted_at',r.submitted_at,'reviewed_at',r.reviewed_at,
     'utr_number',r.utr_number,'admin_note',r.admin_note) order by r.created_at desc),'[]'::jsonb)
   into result from privacy_chat.payment_requests r where r.user_id=me;
  return result;

 elsif op='submit_proof' then
  target := me;
  request_id := (args->>'request_id')::uuid;
  utr := trim(coalesce(args->>'utr_number',''));
  object_path := trim(coalesce(args->>'screenshot_path',''));
  if length(utr) not between 8 and 80 or utr !~ '^[A-Za-z0-9/-]{8,80}$' then
    raise exception 'Enter a valid UTR number (8–80 letters or digits)' using errcode='22023';
  end if;
  if object_path !~ ('^'||me::text||'/'||request_id::text||'/[0-9a-f-]{36}\.jpg$') then
    raise exception 'Invalid payment screenshot path' using errcode='22023';
  end if;
  select * into request_row from privacy_chat.payment_requests
   where id=request_id and user_id=me and status in ('requested','rejected') for update;
  if not found then raise exception 'No payment request is awaiting your proof' using errcode='22023'; end if;
  if exists(select 1 from public.privacy_payments p where p.user_id=me and p.status='pending') then
    raise exception 'A payment is already awaiting admin review' using errcode='22023';
  end if;
  -- A rejected attempt may be retried only by its original customer and request.
  if exists(select 1 from public.privacy_payments p
     where lower(p.upi_reference)=lower(utr)
       and (p.status is distinct from 'rejected'
            or p.user_id is distinct from me
            or p.payment_request_id is distinct from request_id)) then
    raise exception 'This UTR number has already been submitted' using errcode='23505';
  end if;
  if not exists(select 1 from storage.objects o where o.bucket_id='privacy-payment-proofs' and o.name=object_path) then
    raise exception 'Payment screenshot upload was not found' using errcode='22023';
  end if;
  insert into public.privacy_payments(user_id,amount_paise,upi_reference,status,payment_request_id)
   values(me,request_row.amount_paise,utr,'pending',request_id) returning id into new_payment;
  update privacy_chat.payment_requests set status='pending',utr_number=utr,screenshot_path=object_path,
    submitted_at=now(),reviewed_at=null,reviewed_by=null,admin_note=null where id=request_id;
  return jsonb_build_object('id',new_payment,'status','pending');

 elsif op='admin_pending' then
  if not is_admin then raise exception 'Admin required' using errcode='42501'; end if;
  select coalesce(jsonb_agg(jsonb_build_object('id',p.id,'email',u.email,'reference',p.upi_reference,
     'utr_number',coalesce(r.utr_number,p.upi_reference),'amount',p.amount_paise,'status',p.status,
     'date',p.created_at,'request_reason',r.reason,'screenshot_path',r.screenshot_path,
     'base_amount_paise',r.base_amount_paise,'discount_paise',r.discount_paise,'offer_title',r.offer_title)
     order by p.created_at desc,p.id),'[]'::jsonb)
   into result from public.privacy_payments p join auth.users u on u.id=p.user_id
   left join privacy_chat.payment_requests r on r.id=p.payment_request_id
   where p.status='pending';
  return result;
 else
  raise exception 'Action unavailable' using errcode='22023';
 end if;
end
$payment_request$;

commit;
