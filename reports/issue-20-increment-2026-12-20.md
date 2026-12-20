# Issue #20 partial development and QA — 2026-12-20

User confirmed installed APK is Privacy-Chat-User-0.4.8-QA.apk. Its manifest package is com.ktechclappia.privacychat.test, versionCode 12, versionName 0.4.8, embedded signing certificate SHA256 bbc61b0ebed8169a759c17a9e2900ccc9abd410e3c9289044ffc248a31266553. Certificate extraction is not a signature verification. The older archived 0.3.0 QA APK uses com.privacychat.app.test and a different cert; its partial development commit 52efc0af is superseded by the confirmed 0.4.8 source lineage.

Candidate uses the existing 0.4.8 user flavor from commit 7178d3d88bab5c365df8cb4f5adf0cdecdbdd256, with package unchanged and versionCode 13/versionName 0.4.9. Existing admin flavor retained. Prior audit retained. No signing identity generated or replaced. CI only labels an upgrade artifact if the configured signing certificate matches the installed QA certificate; physical in-place installation remains mandatory before release. No paid plan enabled.

## Development
- Light pink welcome with Sign in and New User actions; PIN-only return screen for existing sessions.
- Second PIN model photo only, FLAG_SECURE, background lock, deferred photo/backup confirmation after full unlock and active subscription.
- Retain 0.4.8 existing chat, group, payment and dashboard source; no mandatory midnight auto-clear.
- Live migration 20261220143021: enable RLS on privacy_chat.message_hidden. Existing postgres-owned SECURITY DEFINER handler unchanged, no direct anon/authenticated grants.
- Live migration 20261220143317: existing privacy_claim_trial() duration changes from 24h to 1h for future eligible claims only. Existing subscriptions, claims, users and payment data unchanged. Candidate attempts server claim on first full PIN unlock when account is eligible and has never had subscription; server retains existing verified email condition and atomic guard. No signup auth conversion yet.
- Update instrumentation assertions for lock/second PIN/screenshot flags. Preserve existing fixture assertions.
- Replace disabled client portal placeholder with existing-account email/password login, own profile/subscription/payment/device views, renewal request, support and logout. No chat access or new device registration from portal. APK download withheld until compatible verified artifact exists.

## QA
| Test | Result |
|---|---|
| Java parser on changed 0.4.8 source and instrumentation | PASS (not Android build) |
| Existing admin session test | PASS (reload, last activity, five-hour expiry, token revocation) |
| Client portal mock sign-in, own-account data, renewal request and logout | PASS (mock API; live browser/customer account not tested) |
| Live RLS catalog and direct client grants | PASS |
| Live trial function catalog: one hour, old duration absent, claim count unchanged | PASS (not elapsed trial test) |
| Android compile, unit tests, lint, APK/AAB build | PASS — GitHub Actions #118 build job 156252813535 |
| Emulator smoke API 29–36 | PASS — all 8 GitHub Actions jobs in run #118 (50638418850); fixtures, not live cloud accounts |
| Existing APK upgrade / original signing | BLOCKED — run #118 logs: Release signing secrets are not configured; Original QA key unavailable; no upgrade artifact. In-place install not tested. |
| Device registration failure prevents saving session, full PIN / second PIN, screenshot flag, pause lock | PASS in emulator fixture smoke |
| New live user registration / unique username / no-email verification, PIN recovery | NOT IMPLEMENTED/NOT RUN |
| One-hour start/expiry on real account, single device, auto-lock | NOT RUN end-to-end |
| Existing Razorpay Edge checkout and webhook | PASS mocked tests: test mode and discount, altered signature denied, verified capture forwarded |
| Live payment gateway/UPI/approval/duplicate prevention | NOT RUN |
| Group UI, fixture text send and member controls | PASS emulator fixture |
| Live personal/group chats, photos, video/voice/docs/calls, offline retry, backup | NOT RUN end-to-end; several requested features not implemented |
| Admin and client dashboard end-to-end | NOT RUN; client source implemented and mock test passes |
| Data preservation on upgrade / full RLS cross-user tests | NOT RUN; no destructive SQL performed |

No final APK release, no full QA PASS, no E2EE claim. CI build artifacts are not the signed in-place upgrade; do not install them over the existing app. Original QA signing key must be configured through protected GitHub repository Actions secrets, not pasted into chat. Complete auth, calling, chat/media, payments, dashboard and release testing remain outstanding. No unrelated project changes.

## Free plan limits checked
Supabase official pricing and Realtime limits (2026-12-20): 500 MB database, 1 GB object storage, 50 MB maximum upload, 200 concurrent Realtime connections, 2 million messages/month and 100 messages/second. No paid services enabled. Live audio/video and TURN relay infrastructure remain unimplemented; no claim that calling is included free. Sources: https://supabase.com/pricing and https://supabase.com/docs/guides/realtime/limits.
