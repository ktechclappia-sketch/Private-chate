'use strict';
const BASE='https://plwpjflifvndejidiwqa.supabase.co';
const KEY='sb_publishable_TJMHDU9hFHqenS9g0jPnOw_e9TmQVvj';
const $=id=>document.getElementById(id);
const status=message=>{$('status').textContent=message;};
let session=null, generation=0, busy=false;
const money=paise=>new Intl.NumberFormat('en-IN',{style:'currency',currency:'INR'}).format(Number(paise)/100);
const date=value=>value&&Number.isFinite(Date.parse(value))?new Intl.DateTimeFormat('en-IN',{dateStyle:'medium',timeStyle:'short',timeZone:'Asia/Kolkata'}).format(new Date(value)):'—';
async function api(path,{method='GET',body,bearer}={}){
  const headers={apikey:KEY,'Content-Type':'application/json'};
  if(bearer)headers.Authorization='Bearer '+bearer;
  const response=await fetch(BASE+path,{method,headers,body:body===undefined?undefined:JSON.stringify(body),cache:'no-store',referrerPolicy:'no-referrer',redirect:'error',signal:AbortSignal.timeout(20000)});
  if(!response.ok)throw new Error('Request unavailable ('+response.status+'). Please try again.');
  const text=await response.text();return text?JSON.parse(text):null;
}
function ownPaths(id){
  if(!/^[a-f0-9-]{36}$/i.test(id))throw new Error('Invalid account identity.');
  const filter='&user_id=eq.'+encodeURIComponent(id);
  return {subscription:'/rest/v1/privacy_subscriptions?select=starts_at,ends_at'+filter,
    payments:'/rest/v1/privacy_payments?select=amount_paise,status,created_at,reviewed_at'+filter+'&order=created_at.desc&limit=50'};
}
function clear(){
  session=null;generation++;busy=false;
  $('portal').hidden=true;$('logout').hidden=true;$('login').hidden=false;
  for(const id of ['profile','subscription','payments','devices','renewal'])$(id).replaceChildren();
  $('password').value='';$('login-form').querySelector('button').disabled=false;
}
function list(id,items,format,empty){
  const target=$(id);target.replaceChildren();
  const rows=Array.isArray(items)?items:[];
  for(const row of rows){const li=document.createElement('li');li.textContent=format(row);target.append(li);}
  if(!rows.length){const li=document.createElement('li');li.textContent=empty;target.append(li);}
}
async function token(expected){
  if(!session||generation!==expected)throw new Error('Sign in required.');
  if(Number(session.expires_at)*1000<Date.now()+60000){
    const fresh=await api('/auth/v1/token?grant_type=refresh_token',{method:'POST',body:{refresh_token:session.refresh_token}});
    if(generation!==expected||!fresh?.access_token)throw new Error('Sign in again.');
    session=fresh;
  }
  return session.access_token;
}
async function refresh(){
  const expected=generation;
  const bearer=await token(expected);
  const user=await api('/auth/v1/user',{bearer});
  if(generation!==expected)return;
  const paths=ownPaths(user.id);
  $('profile').textContent=[user.user_metadata?.full_name,user.email].filter(Boolean).join(' · ');
  const data=await Promise.allSettled([api(paths.subscription,{bearer}),api(paths.payments,{bearer}),api('/rest/v1/rpc/privacy_chat_list_devices',{method:'POST',body:{},bearer})]);
  if(generation!==expected)return;
  const [subscription,payments,devices]=data;
  const s=subscription.status==='fulfilled'?subscription.value?.[0]:null;
  $('subscription').textContent=subscription.status==='rejected'?'Subscription details unavailable.':s?'Start: '+date(s.starts_at)+' · End: '+date(s.ends_at):'No subscription found.';
  list('payments',payments.status==='fulfilled'?payments.value:[],p=>money(p.amount_paise)+' · '+p.status+' · '+date(p.created_at),payments.status==='rejected'?'Payment history unavailable.':'No payments found.');
  list('devices',devices.status==='fulfilled'?devices.value:[],d=>[d.device_name,d.platform,'Last active '+date(d.last_seen_at)].filter(Boolean).join(' · '),devices.status==='rejected'?'Device list unavailable.':'No registered devices.');
}
async function renew(){
  const expected=generation,bearer=await token(expected);
  const r=await api('/rest/v1/rpc/privacy_request_renewal',{method:'POST',body:{},bearer});
  if(generation!==expected)return;
  $('renewal').textContent='Request status: '+(r?.status||'requested')+'. Complete payment or submit proof in the Android app. Do not pay twice.';
}
async function action(work){
  if(busy)return;busy=true;const expected=generation;
  try{status('Working…');await work();if(generation===expected)status('');}
  catch(e){if(generation===expected)status(e.message||'Request failed.');}
  finally{if(generation===expected)busy=false;}
}
function init(){
  $('login-form').addEventListener('submit',event=>{
    event.preventDefault();if(busy)return;
    const email=$('email').value.trim(),password=$('password').value;
    $('password').value='';
    action(async()=>{
      const expected=generation;
      const fresh=await api('/auth/v1/token?grant_type=password',{method:'POST',body:{email,password}});
      if(generation!==expected)return;
      if(!fresh?.access_token||!fresh?.refresh_token||!fresh.user?.id)throw new Error('Sign in failed.');
      session=fresh;$('login').hidden=true;$('portal').hidden=false;$('logout').hidden=false;
      await refresh();
    });
  });
  $('refresh').addEventListener('click',()=>action(refresh));
  $('renew').addEventListener('click',()=>action(renew));
  $('logout').addEventListener('click',()=>{
    const bearer=session?.access_token;clear();status('Signed out.');
    if(bearer)api('/auth/v1/logout?scope=local',{method:'POST',body:{},bearer}).catch(()=>{});
  });
}
if(typeof document!=='undefined')init();
if(typeof module!=='undefined')module.exports={ownPaths,money,date};
