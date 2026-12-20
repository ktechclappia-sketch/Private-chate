# Issue #20 — partial development increment, 2026-12-20

Not a production release. Target root Gradle project only: unchanged applicationId com.privacychat.app; debug suffix .test retained; candidate version 0.3.1/code 4. No key generated or replaced. An archived 0.3.0 QA APK in the user's library has manifest package com.privacychat.app.test and an embedded Android Debug certificate (SHA256 de81284456734821df7050c5a774312b35330f7d7ad8aba9e61bb2fc48ede4ec); this is certificate extraction, not a signature verification or evidence of the currently installed APK. Other branches use different IDs, including com.ktechclappia.privacychat and com.ktech.privacychat; do not merge or release until installed APK and signing identity are resolved.

## Changes
- MainActivity opts into FLAG_SECURE, locks on background/pause, invalidates stale UI results, shows bundled model photo rather than fake chats on second PIN, clears pending attachments in restricted mode. System photo/backup pickers defer work until full PIN, active access and explicit confirmation.
- Removed mandatory daily deletion of the local messages/photo cache. No auto-clear opt-in implementation yet.
- Updated Android instrumentation assertions to reflect PIN-2, screenshot protection and pause-lock behavior; not executed here.
- Enabled RLS on existing privacy_chat.message_hidden in Supabase. No direct grants to anon/authenticated, no data deletion, existing postgres-owned SECURITY DEFINER handler unchanged.

## QA evidence
| Test | Outcome |
|---|---|
| Java parser on three changed Java sources (JDK compiler parse only) | PASS |
| node tests/admin-session.test.cjs — unexpired reload, timestamp, 5-hour expiry, token revocation | PASS |
| Live catalog: message_hidden RLS enabled, direct authenticated SELECT/INSERT/UPDATE/DELETE denied, anonymous SELECT denied | PASS |
| Android compile / instrumented tests / physical upgrade / original signing | BLOCKED — Android SDK, Gradle, emulator unavailable in current executor; signing identity unverified |
| Registration and username login, PIN 1/2 UI, auto lock, device login, recovery | NOT RUN |
| Server one-hour trial and expiry | FAIL REQUIREMENT — existing claim function grants 24 hours for verified customers; no end-to-end new login claim implemented |
| Payment gateway/UPI, webhook, manual approval, duplication | NOT RUN |
| Personal/group chat, media/calls, retry, backup | NOT RUN |
| Admin dashboard end-to-end, client dashboard | NOT RUN; client page currently placeholder |
| Data preservation | No destructive SQL executed; upgrade retention NOT RUN |
| Full RLS cross-user isolation | NOT RUN; catalog check above only |

No paid service enabled, no unrelated projects modified, no production APK generated. Registration/auth redesign, calling, payments, dashboards, UI and all remaining release QA are outstanding. Do not represent partial development as a final release.
