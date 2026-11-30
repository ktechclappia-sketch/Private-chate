# Privacy Chat automatic payments

The customer APK now starts a ₹100 UPI payment through a server-created Razorpay Payment Link. The `payment_link.paid` webhook verifies the raw-body signature, fetches the canonical captured payment from Razorpay, checks the amount and currency, then activates or extends the subscription once.

## Supabase migration

Apply `backend/privacy_razorpay_webhook.sql` to project `plwpjflifvndejidiwqa`. It creates a private payment-order ledger and service-role-only RPCs. No customer or admin can write to the ledger directly.

## Required Edge Function secrets

Set these in Supabase Project Settings → Edge Functions → Secrets:

- `RAZORPAY_KEY_ID`
- `RAZORPAY_KEY_SECRET`
- `RAZORPAY_WEBHOOK_SECRET`

Use Razorpay **Test Mode** keys first. Do not put the key secret or webhook secret in the Android app, browser, source repository, or chat.

## Razorpay webhook

Add a webhook in the Razorpay Dashboard:

- URL: `https://plwpjflifvndejidiwqa.supabase.co/functions/v1/razorpay-webhook`
- Event: `payment_link.paid`
- Secret: the same value stored as `RAZORPAY_WEBHOOK_SECRET`

A webhook with a wrong signature, wrong amount, wrong currency, incomplete payment, or unknown order is rejected. Duplicate paid events do not extend a subscription twice.

## Android

The subscription screen calls `create-razorpay-payment-link` using the signed-in user's session, opens the returned hosted payment URL, and lets the user refresh access after returning. Existing UPI proof submissions remain in payment history; new payments use the verified gateway flow.
