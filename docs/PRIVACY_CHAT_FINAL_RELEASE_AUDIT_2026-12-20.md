# Privacy Chat final development audit — 2026-12-20

Status: **BLOCKED / NOT RELEASED**. This is a verified inspection report, **not** a claim that the requested features are implemented.

## Verified from existing code and connected systems
- The repository and `privacy-chat-full-development` branch exist. Preserve the current app and data. Issue #20 remains open.
- There are **two Android app source trees** with incompatible application IDs: root `app/` has `com.privacychat.app` (versionCode 3, versionName 0.3.0), and `Privacy_Chat_Android_Studio/app/` has `com.ktech.privacychat` (versionCode 6, versionName 2.3). Identify the *installed* original package and certificate before any release APK. Never use debug key or change package ID for the update.
- Existing Supabase project `plwpjflifvndejidiwqa` is ACTIVE_HEALTHY on the connected Supabase account. Public tables include `privacy_subscriptions`, `privacy_payments`, `privacy_gateway_orders`. Existing chats live in **privacy_chat** schema: `people`, `rooms`, `members`, `messages`, `devices`, `active_sessions`, `payment_requests`, `trial_claims`; do not recreate.
- The deployed `public.privacy_claim_trial()` currently requires confirmed email and grants **24 hours**. Requested one-hour, no-email-verification first-login trial is **not yet delivered**. Do not silently shorten the term of already-issued subscriptions or trials.
- Both Razorpay functions `create-razorpay-payment-link` and `razorpay-webhook` report ACTIVE, but this does not establish a successful, authenticated payment test.
- Supabase schema inspection flags `privacy_chat.message_hidden` as RLS disabled. Direct SELECT grants to anon/authenticated were reported false; nevertheless its RLS status requires review. **Do not auto-enable RLS without verifying the intended access/RPC policies and dependencies.**
- The Android main app uses locally stored four-digit secret verifiers; check authentication and recovery carefully against the requested unique-username dual-password model. A four-digit PIN requires server-enforced attempt limits and recovery safeguards.
- Repository GitHub Actions run 49373105087 was successful (2026-12-14) and has Android artifact 16799014667, but this predates the requested change; no claim of a signed up-to-date upgrade APK. Release workflow supports optional signing from protected GitHub secrets; absence of configured secrets yields unsigned release.
- Existing GitHub Pages admin/client URLs are in the repository, but authenticated end-to-end operation remains unverified.
- Current retention SQL describes a daily chat-message deletion job. Require explicit user opt-in and confirmed backup before enabling automatic clearing. Read-only cron inspection did not establish an active named cleanup job.

## Execution requirements, in safe order
1. Inspect the previous installed APK signing certificate/package and the feature branches. Select the exact production Android app source and preserve original signing identity. Inspect code, tests, security, storage buckets, authentication and RPC permissions before writes.
2. Implement the requested welcome/signup/login/decoy/trial/chat UI in existing app. Coordinate secure server identity, protected password recovery, no verification, one-device enforcement, rate limiting and screenshot restrictions.
3. Add only missing schema and migrations after inspection. Require RLS/access-control tests. Leave accounting, licensing, invoice, restaurant tables untouched.
4. Align trial to 1 hour for newly eligible accounts, only from their first successful login, without changing legacy entitlements. Configure server-enforced subscription expiry; verify webhook/approval idempotency.
5. Complete media, groups, messaging, calls and admin/client dashboards; assess real costs before any service change. Use no paid upgrades without approval.
6. Run every specified test and record real PASS/FAIL evidence. Verify real-device upgrade of **installed** APK using same signature. Only release/download a correctly signed update.

## QA status (20 Dec 2026)
- GitHub repository / branch inspection: PASS
- Supabase project access and schema inspection: PASS
- Razorpay Edge Function presence/status: PASS (function ACTIVE only; payment integration NOT TESTED)
- Existing APK package-signature compatibility: NOT TESTED / BLOCKED
- New signup and no-verification flow: NOT TESTED / BLOCKED
- Password 1 / password 2, auto lock, recovery, one active device: NOT TESTED
- One-hour trial and expiry: FAIL (deployed RPC is 24-hour + confirmed email)
- Subscription payment and webhook approval: NOT TESTED
- Personal/group chat, photo/video, voice notes, audio/video calls, offline retry: NOT TESTED
- Admin and client authenticated dashboard workflows: NOT TESTED
- Production RLS isolation and access controls: NEEDS REVIEW (message_hidden RLS disabled)
- Full data preservation, signed release build and real device upgrade: NOT TESTED

No database modifications were performed during this audit. No other projects were touched. No new paid services were enabled. Do **not** mark Issue #20 complete until all release gates pass.
