# Privacy Chat Admin - Installation and source backup

Version: 2026.12.14.2 (Universal Windows 10/11 x86, x64 and ARM64 on compatible systems with supported WebView2).
This archive is a reproducible source snapshot of the Admin Desktop branch, including the Android sources present on this branch, web dashboard, database SQL scripts, Edge Functions, tests and workflows. It is not a live database dump.

## Move to another PC
1. Copy the Universal setup EXE to the new computer and run it. It selects the native CPU architecture automatically and installs per Windows user. Windows 7, 8, 8.1 and XP are not supported.
2. Open Privacy Chat Admin from Start or the optional desktop shortcut.
3. Sign in with your existing authorized Admin credentials. Internet access is required for the existing Supabase backend.
4. Windows 11 normally includes Microsoft Edge WebView2 Runtime. If missing, install it from https://developer.microsoft.com/microsoft-edge/webview2/#download-section and reopen the app.
5. Uninstall through Windows Settings > Apps > Installed apps. Uninstall does not delete Supabase data.

## Rebuild
Install .NET 8 SDK, Node.js and Inno Setup 6 on Windows x64. From repository root:
```powershell
node --test tests/admin-session.test.cjs
foreach ($rid in @('win-x86','win-x64','win-arm64')) {
  dotnet publish desktop/PrivacyChatAdmin/PrivacyChatAdmin.csproj -c Release -r $rid --self-contained true -o "desktop-release/$rid"
  if ($LASTEXITCODE -ne 0) { throw "Publish failed for $rid" }
}
& "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe" desktop/installer/PrivacyChatAdmin.iss
```
The setup appears in installer-release. The GitHub workflow checks the three PE architectures and tests install/uninstall on an x64 Windows runner. Native x86 and ARM64 execution, Windows 10 execution and live Admin login require separate device testing. The EXE is not code-signed.
Source snapshots include existing backend scripts, not a guarantee of the exact live database schema. For independent Supabase deployment, review migrations and deploy against a new project; configure server-side Razorpay/webhook secrets separately. Never copy session tokens, admin passwords, private payment keys or user conversations into a source archive. Keep any authorized production backup encrypted and private; use Supabase dashboard backup facilities separately.
