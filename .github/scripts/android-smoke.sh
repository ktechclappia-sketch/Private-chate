#!/usr/bin/env bash
set -euo pipefail

adb install app/build/outputs/apk/user/debug/app-user-debug.apk
adb install -t app/build/outputs/apk/androidTest/user/debug/app-user-debug-androidTest.apk
set +e
adb shell am instrument -w com.ktechclappia.privacychat.test.test/com.privacychat.app.SmokeRunner 2>&1 | tee smoke.log
instrument_status=${PIPESTATUS[0]}
set -e
if [ "$instrument_status" -ne 0 ] || ! grep -q 'PRIVACY_SMOKE_OK' smoke.log; then
  echo 'Instrumented smoke failed; filtered app crash details:'
  adb logcat -d -v time -s PrivacyChatQA:E AndroidRuntime:E | tail -n 120
  echo 'Instrumentation output:'
  cat smoke.log
  exit 1
fi
