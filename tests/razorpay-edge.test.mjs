import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
const env = { SUPABASE_URL:'https://fixture.invalid', SUPABASE_SERVICE_ROLE_KEY:'fixture', RAZORPAY_KEY_ID:'rzp_test_fixture', RAZORPAY_KEY_SECRET:'fixture', RAZORPAY_WEBHOOK_SECRET:'qa-fixture' };
let handler;
globalThis.Deno={ env:{get:name=>env[name]},serve:h=>{handler=h;} };
const order='b9087447-6c9e-40b0-9742-4d756b644342';
const token='header.'+Buffer.from(JSON.stringify({role:'authenticated',sub:order})).toString('base64url')+'.fixture';
const checkout=new Request('https://fixture.invalid/create',{method:'POST',headers:{authorization:'Bearer '+token}});
await import('../supabase/functions/create-razorpay-payment-link/index.ts');
globalThis.fetch=()=>{throw Error('unexpected outbound call');};
assert.equal((await handler(checkout)).status,503);
env.RAZORPAY_MODE='test';
globalThis.fetch=async(url,opts)=>{
  const body=JSON.parse(opts.body);
  if(url.endsWith('privacy_create_gateway_order')){
    assert.equal(body.p_mode,'test');
    return Response.json({id:order,amount_paise:8750});
  }
  if(url.endsWith('/v1/payment_links')){
    assert.equal(body.amount,8750);
    assert.equal(body.upi_link,false);
    return Response.json({id:'plink_qaTest',short_url:'https://rzp.io/qa-test'});
  }
  if(url.endsWith('privacy_attach_gateway_link')) return Response.json(null);
  throw Error('unexpected outbound call');
};
assert.equal((await (await handler(checkout)).json()).mode,'test');
console.log('PASS mocked checkout: live default blocks test key, configured test mode uses discounted amount and standard link');
await import('../supabase/functions/razorpay-webhook/index.ts');
let calls=0;
const event=JSON.stringify({event:'payment_link.paid',payload:{payment_link:{entity:{id:'plink_qaTest',reference_id:order}}}});
const signature=createHmac('sha256',env.RAZORPAY_WEBHOOK_SECRET).update(event).digest('hex');
const request=(body,sig)=>new Request('https://fixture.invalid/webhook',{method:'POST',headers:{'x-razorpay-signature':sig},body});
assert.equal((await handler(request(event+' ',signature))).status,401);
globalThis.fetch=async(url,opts)=>{
  if(url.endsWith('/plink_qaTest')) return Response.json({id:'plink_qaTest',reference_id:order,status:'paid',amount:8750,amount_paid:8750,currency:'INR',payments:[{status:'captured',amount:8750,payment_id:'pay_qaTest'}]});
  if(url.endsWith('privacy_capture_gateway_order')){
    const p=JSON.parse(opts.body);
    assert.equal(p.p_amount_paise,8750);
    assert.equal(p.p_mode,'test');
    calls+=1;
    return Response.json({status:'test_payment_verified'});
  }
  throw Error('unexpected outbound call');
};
assert.equal((await handler(request(event,signature))).status,200);
assert.equal(calls,1);
console.log('PASS mocked webhook: altered payload rejected, verified discounted capture passed to SQL RPC');
