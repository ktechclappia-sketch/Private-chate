# Issue #20 — 0.4.10 candidate

Existing 0.4.8 QA package com.ktechclappia.privacychat.test retained (versionCode 14). Added text quote reply, explicit text forwarding to accepted conversations, and bounded search of up to 200 messages in a selected conversation using existing membership-authorized RPCs. No photo forwarding or full-history search. Added local PIN recovery requiring fresh account password authentication, same user ID and successful device registration before replacing PINs. No global Supabase Auth changes, no account password reset, no database changes. CI tests cover invalid identity recovery, text search, reply quote and forwarding; pending until workflow result. Existing client/admin Node mock tests passed. Original QA signing secrets absent in prior run; certificate guard retained. No final release or live payment/call PASS claims.

## Observed QA
- GitHub Actions #119 (50646035406) build job: PASS; Java helper tests passed, APK/AAB compilation, lint and unit tests passed. All eight emulator jobs compiled; runtime smoke tests still in progress at this check.
- Signing logs: `Original QA key unavailable; no upgrade artifact.` No valid in-place APK delivered.
