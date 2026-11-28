'use strict';

const BASE='https://plwpjflifvndejidiwqa.supabase.co';
const KEY='sb_publishable_TJMHDU9hFHqenS9g0jPnOw_e9TmQVvj';
const UPI='9923237174-2@ybl';
const PROOF_BUCKET='privacy-payment-proofs';
const $=id=>document.getElementById(id);
let session=null, busy=false, generation=0, current='overview';
let access=null, payments=[], devices=[], paymentRequests=[];
const money=new Intl.NumberFormat('en-IN',{style:'currency',currency:'INR',maximumFractionDigits:0});
const dateFmt=new Intl.DateTimeFormat('en-IN',{day:'2-digit',month:'short',year:'numeric',timeZone:'Asia/Kolkata'});
const niceDate=v=>v&&Number.isFinite(Date.parse(v))?dateFmt.format(new Date(v)):'—';
function status(target,msg){const node=$(target);if(node)node.textContent=msg||'';}
function add(tag,text,cls){const n=document.createElement(tag);n.textContent=text??'';if(cls)n.className=cls;return n;}
function safeDate(v){return v?niceDate(v):'—';}
function friendlyError(e){return e?.message||'Request failed. Check your connection and retry.';}
async function request(path,method='POST',body=null,token=null,headers={}){
  const h={apikey:KEY,...headers};
  if(body!==null&&!(body instanceof Blob))h['Content-Type']='application/json';
  if(token)h.Authorization='Bearer '+token;
  const r=await fetch(BASE+path,{method,headers:h,body:body===null?undefined:(body instanceof Blob?body:JSON.stringify(body)),cache:'no-store',referrerPolicy:'no-referrer',signal:AbortSignal.timeout(20000)});
  const raw=await r.text();let data=null;
  if(raw){try{data=JSON.parse(raw)}catch{data=raw}}
  if(!r.ok)throw new Error(data?.message||data?.msg||data?.error_description||data?.error||'Request failed ('+r.status+').');
  return data;
}
async function token(expected){
  if(!session||expected!==generation)throw new Error('Sign in again to continue.');
  if(session.expires_at*1000<Date.now()+30000){
    session=await request('/auth/v1/token?grant_type=refresh_token','POST',{refresh_token:session.refresh_token});
    if(expected!==generation)throw new Error('Session ended.');
  }
  return session.access_token;
}
function showSection(id){
  current=id;
  document.querySelectorAll('.section').forEach(s=>s.hidden=s.id!==id);
  document.querySelectorAll('.nav-link').forEach(b=>b.classList.toggle('current',b.dataset.section===id));
}
function pill(value){
  const p=add('span',value,'pill');
  const s=String(value||'').toLowerCase();
  if(s==='approved'||s==='success')p.classList.add('approved');
  else if(s==='rejected')p.classList.add('rejected');
  return p;
}
function drawPayments(target,rows,empty){
  const host=$(target);host.replaceChildren();
  if(!rows.length){host.append(add('p',empty,'empty'));return}
  const wrap=add('div',undefined,'table-wrap'),t=document.createElement('table'),head=t.createTHead().insertRow();
  ['Date','Plan','Amount','UPI reference','Status'].forEach(x=>{const th=add('th',x);th.scope='col';head.append(th)});
  const body=t.createTBody();
  rows.forEach(p=>{const tr=body.insertRow();[safeDate(p.created_at),'Monthly',money.format(Number(p.amount_paise||10000)/100),p.upi_reference||'—',pill(p.status)].forEach((v,i)=>{const td=tr.insertCell();if(v instanceof Node)td.append(v);else td.textContent=v})});
  wrap.append(t);host.append(wrap);
}
function drawDevices(){
  const host=$('devices-list');host.replaceChildren();
  if(!devices.length){host.append(add('p','No devices registered yet. Sign in here to register this browser.','empty'));return}
  const wrap=add('div',undefined,'table-wrap'),t=document.createElement('table'),head=t.createTHead().insertRow();
  ['Device','Type','First seen','Last active'].forEach(x=>{const th=add('th',x);th.scope='col';head.append(th)});
  const body=t.createTBody();
  devices.forEach((d,i)=>{const tr=body.insertRow();[d.device_name||'Device '+(i+1),d.platform||'—',safeDate(d.first_seen_at),safeDate(d.last_seen_at)].forEach(v=>{const td=tr.insertCell();td.textContent=v})});
  wrap.append(t);host.append(wrap);
}
function requestBadge(value){
  const b=add('span',String(value||'requested').toUpperCase(),'badge');
  const s=String(value||'').toLowerCase();
  b.classList.add(s==='approved'?'':s==='pending'?'wait':s==='rejected'?'off':'muted');
  return b;
}
function uuid(){
  if(crypto.randomUUID)return crypto.randomUUID();
  const b=crypto.getRandomValues(new Uint8Array(16));b[6]=(b[6]&15)|64;b[8]=(b[8]&63)|128;
  const h=Array.from(b,x=>x.toString(16).padStart(2,'0')).join('');
  return h.slice(0,8)+'-'+h.slice(8,12)+'-'+h.slice(12,16)+'-'+h.slice(16,20)+'-'+h.slice(20);
}
async function load(expected){
  const bearer=await token(expected);
  const accessData=await request('/rest/v1/rpc/privacy_chat_action','POST',{op:'access',args:{}},bearer);
  if(expected!==generation)return;
  access=accessData||{};
  const uid=session.user.id;
  const [payResult,subResult,deviceResult,requestsResult]=await Promise.all([
    request('/rest/v1/privacy_payments?select=id,amount_paise,upi_reference,status,created_at,reviewed_at&user_id=eq.'+encodeURIComponent(uid)+'&order=created_at.desc','GET',null,bearer),
    request('/rest/v1/privacy_subscriptions?select=starts_at,ends_at&user_id=eq.'+encodeURIComponent(uid),'GET',null,bearer),
    request('/rest/v1/rpc/privacy_chat_list_devices','POST',{},bearer),
    request('/rest/v1/rpc/privacy_payment_request_action','POST',{op:'my_requests',args:{}},bearer)
  ]);
  if(expected!==generation)return;
  payments=Array.isArray(payResult)?payResult:[];
  devices=Array.isArray(deviceResult)?deviceResult:[];
  paymentRequests=Array.isArray(requestsResult)?requestsResult:[];
  const sub=Array.isArray(subResult)&&subResult[0]?subResult[0]:null;
  const enabled=access.enabled!==false, active=access.active===true;
  const label=!enabled?'Deactivated':active?(access.admin?'Admin access':access.free_testing?'Free testing':'Active'):(sub&&Date.parse(sub.ends_at)<=Date.now()?'Expired':'Inactive');
  $('user-email').textContent=session.user.email||'Client';
  $('profile-email').textContent=session.user.email||'—';
  $('profile-email-full').textContent=session.user.email||'—';
  $('start-date').textContent=safeDate(access.start||sub?.starts_at);
  $('end-date').textContent=safeDate(access.end||sub?.ends_at);
  $('overview-status').textContent=label==='Active'?'Subscription active':label+' access';
  $('subscription-status').textContent=label;
  $('subscription-start').textContent=safeDate(access.start||sub?.starts_at);
  $('subscription-end').textContent=safeDate(access.end||sub?.ends_at);
  $('status-badge').textContent=label;
  $('status-badge').className='badge '+(active?'':'muted');
  $('app-access').textContent=label;
  $('app-access').className='badge '+(active?'':'muted');
  $('device-count').textContent=String(devices.length);
  drawPayments('payments-list',payments,'No payments submitted yet.');
  drawPayments('recent-payments',payments.slice(0,3),'No recent payments.');
  drawDevices();
  drawPaymentRequests();
  $('renew-button').disabled=access.admin===true;
  $('renew-button').textContent=access.admin?'Admin free testing access':'Renew subscription';
  status('app-status','Updated '+new Intl.DateTimeFormat('en-IN',{hour:'2-digit',minute:'2-digit',timeZone:'Asia/Kolkata'}).format(new Date())+' IST');
}
function drawPaymentRequests(){
  const host=$('payment-requests');host.replaceChildren();
  if(!paymentRequests.length){
    host.append(add('p','No renewal request yet. Select Renew subscription to start.','empty'));
    return;
  }
  paymentRequests.forEach(r=>{
    const card=add('article',undefined,'request-card');
    const top=add('div',undefined,'request-head');
    top.append(add('h3','Monthly renewal'),requestBadge(r.status));
    card.append(top);
    if(r.reason)card.append(add('p','Reason: '+r.reason,'request-reason'));
    if(r.admin_note)card.append(add('p','Admin note: '+r.admin_note,'request-note'));
    const state=String(r.status||'requested').toLowerCase();
    if(state==='pending'){
      card.append(add('p','UTR '+(r.utr_number||'—')+' · Your payment is awaiting Admin verification.','request-message'));
    }else if(state==='approved'){
      card.append(add('p','Payment approved. Subscription dates are updated above.','request-message'));
    }else{
      if(state==='rejected')card.append(add('p','Correct the details below and resubmit the payment proof.','request-message'));
      card.append(makeProofForm(r));
    }
    host.append(card);
  });
}
function makeProofForm(r){
  const form=document.createElement('form');form.className='proof-form';
  const link=add('a','Pay ₹100 with UPI','primary pay-link');
  link.href='upi://pay?pa='+encodeURIComponent(UPI)+'&pn=KTech%20IT%20Hub&am=100.00&cu=INR&tn=Privacy%20Chat%20Monthly';
  link.rel='noopener';
  const upi=add('div',undefined,'upi-row');upi.append(add('code',UPI));
  const copy=document.createElement('button');copy.type='button';copy.className='text-btn';copy.textContent='Copy';
  copy.addEventListener('click',()=>navigator.clipboard?.writeText(UPI).then(()=>status('payment-status-'+r.id,'UPI ID copied.')).catch(()=>status('payment-status-'+r.id,'Copy the UPI ID shown above.')));
  upi.append(copy);
  const utrLabel=add('label','UPI transaction reference');
  const utr=document.createElement('input');utr.type='text';utr.name='utr';utr.required=true;utr.minLength=8;utr.maxLength=80;utr.autocomplete='off';utr.pattern='[A-Za-z0-9/-]{8,80}';utr.placeholder='Enter UTR / transaction number';utrLabel.append(utr);
  const fileLabel=add('label','Payment screenshot (image)');
  const file=document.createElement('input');file.type='file';file.name='proof';file.accept='image/*';file.required=true;fileLabel.append(file);
  const submit=document.createElement('button');submit.type='submit';submit.className='primary';submit.textContent='Submit proof for Admin approval';
  const msg=add('p','','status');msg.id='payment-status-'+r.id;
  form.append(link,upi,utrLabel,fileLabel,submit,msg);
  form.addEventListener('submit',e=>{
    e.preventDefault();
    const reference=utr.value.trim(),image=file.files&&file.files[0];
    if(!/^[A-Za-z0-9/-]{8,80}$/.test(reference)){status(msg.id,'Enter a valid UTR (8–80 letters, numbers, / or -).');return}
    if(!image){status(msg.id,'Select a payment screenshot first.');return}
    void run(async expected=>{
      status(msg.id,'Uploading screenshot securely…');
      const bearer=await token(expected),blob=await compressImage(image);
      const objectPath=session.user.id+'/'+r.id+'/'+uuid()+'.jpg';
      const url=BASE+'/storage/v1/object/'+PROOF_BUCKET+'/'+objectPath.split('/').map(encodeURIComponent).join('/');
      const response=await fetch(url,{method:'POST',headers:{apikey:KEY,Authorization:'Bearer '+bearer,'Content-Type':'image/jpeg','x-upsert':'false'},body:blob,cache:'no-store',referrerPolicy:'no-referrer',signal:AbortSignal.timeout(30000)});
      if(!response.ok){let detail='Could not upload the private screenshot ('+response.status+').';try{const d=await response.json();detail=d.message||d.error||detail}catch(_){}throw new Error(detail)}
      await request('/rest/v1/rpc/privacy_payment_request_action','POST',{op:'submit_proof',args:{request_id:r.id,utr_number:reference,screenshot_path:objectPath}},bearer);
      file.value='';utr.value='';
      await load(expected);
      status('app-status','Payment proof submitted. Subscription activates after Admin approval.');
    }).catch(err=>status(msg.id,friendlyError(err)));
  });
  return form;
}
async function compressImage(file){
  if(!file.type.startsWith('image/'))throw new Error('Choose an image file for the payment screenshot.');
  if(file.size>20*1024*1024)throw new Error('Choose an image smaller than 20 MB.');
  let bitmap;
  try{bitmap=await createImageBitmap(file)}catch(_){throw new Error('This image format could not be opened. Choose a JPG or PNG screenshot.')}
  const scale=Math.min(1,1600/Math.max(bitmap.width,bitmap.height));
  const canvas=document.createElement('canvas');canvas.width=Math.max(1,Math.round(bitmap.width*scale));canvas.height=Math.max(1,Math.round(bitmap.height*scale));
  const ctx=canvas.getContext('2d');if(!ctx)throw new Error('Could not prepare the screenshot.');
  ctx.drawImage(bitmap,0,0,canvas.width,canvas.height);bitmap.close?.();
  const blob=await new Promise(resolve=>canvas.toBlob(resolve,'image/jpeg',0.82));
  if(!blob||blob.size>5*1024*1024)throw new Error('Screenshot is too large after compression. Select a smaller image.');
  return blob;
}
async function run(work){
  if(busy)return;busy=true;document.querySelectorAll('button').forEach(b=>b.disabled=true);
  const expected=generation;
  try{await work(expected)}catch(e){
    const message=friendlyError(e);
    status('app-status','Dashboard update failed: '+message);
    if(/invalid|expired|refresh token/i.test(message)){signOut(true);status('login-status','Session expired. Sign in again.')}
  }finally{busy=false;document.querySelectorAll('button').forEach(b=>b.disabled=false)}
}
function signOut(showLogin=true){
  generation++;session=null;access=null;payments=[];devices=[];paymentRequests=[];
  if(showLogin){$('app').hidden=true;$('login').hidden=false;$('password').value='';status('login-status','Signed out.')}
}
function deviceKey(){
  let key=localStorage.getItem('privacy-chat-device-key');
  if(!key){key=uuid();localStorage.setItem('privacy-chat-device-key',key)}
  return key;
}
async function registerDevice(expected){
  const platform=/Android/i.test(navigator.userAgent)?'Android':'Web';
  const label=platform==='Android'?'Android device':'Web browser';
  await request('/rest/v1/rpc/privacy_chat_register_device','POST',{p_device_key:deviceKey(),p_device_name:label,p_platform:platform},await token(expected));
}
async function login(e){
  e.preventDefault();if(busy)return;status('login-status','Signing in…');$('login-status').classList.remove('error');
  const email=$('email').value.trim().toLowerCase(),password=$('password').value;
  try{
    session=await request('/auth/v1/token?grant_type=password','POST',{email,password});
    session.expires_at=session.expires_at||Math.floor(Date.now()/1000)+Number(session.expires_in||3600);
    if(!session.user?.id||!session.access_token)throw new Error('Sign-in response was incomplete.');
    generation++;const expected=generation;
    await registerDevice(expected);
    await load(expected);
    $('login').hidden=true;$('app').hidden=false;
    $('user-email').textContent=session.user.email||'Client';showSection(current);
  }catch(e){session=null;$('password').value='';status('login-status',friendlyError(e));$('login-status').classList.add('error')}
}
async function requestRenewal(){
  status('renew-status','Creating renewal request…');
  try{
    await request('/rest/v1/rpc/privacy_request_renewal','POST',{},await token(generation));
    await load(generation);
    status('renew-status','Renewal request ready. Pay ₹100 and submit your UTR and screenshot below.');
  }catch(e){status('renew-status',friendlyError(e))}
}
function start(){
  $('login-form').addEventListener('submit',login);
  $('logout').addEventListener('click',()=>signOut());
  $('refresh').addEventListener('click',()=>run(load));
  $('renew-button').addEventListener('click',()=>run(requestRenewal));
  $('copy-upi').addEventListener('click',()=>navigator.clipboard?.writeText(UPI).then(()=>status('renew-status','UPI ID copied.')).catch(()=>status('renew-status','Copy the UPI ID shown above.')));
  $('upi-link').href='upi://pay?pa='+encodeURIComponent(UPI)+'&pn=KTech%20IT%20Hub&am=100.00&cu=INR&tn=Privacy%20Chat%20Monthly';
  document.querySelectorAll('[data-section]').forEach(b=>b.addEventListener('click',()=>showSection(b.dataset.section)));
  document.querySelectorAll('[data-go]').forEach(b=>b.addEventListener('click',()=>showSection(b.dataset.go)));
  setInterval(()=>{if(session&&!busy)run(load)},20000);
}
start();
