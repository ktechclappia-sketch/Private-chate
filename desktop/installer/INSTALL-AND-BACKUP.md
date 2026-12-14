# Privacy Chat Admin - Installation and source backup

Version: 2026.12.14.1 (Windows 10/11 x64).
This archive is a reproducible source snapshot of the Admin Desktop branch, including the Android sources present on this branch, web dashboard, database SQL scripts, Edge Functions, tests and workflows. It is not a live database dump.

## Move to another PC
1. Copy the setup EXE to the new computer and run it. It installs per Windows user.
2. Open Privacy Chat Admin from Start or the optional desktop shortcut.
3. Sign in with your existing authorized Admin credentials. Internet access is required for the existing Supabase backend.
4. Windows 11 normally includes Microsoft Edge WebView2 Runtime. If missing, install it from https://developer.microsoft.com/microsoft-edge/webview2/#download-section and reopen the app.
5. Uninstall through Windows Settings > Apps > Installed apps. Uninstall does not delete Supabase data.

## Rebuild
Install .NET 8 SDK, Node.js and Inno Setup 6 on Windows x64. From repository root:
```powershell
node --test tests/admin-session.test.cjs
dotnet publish desktop/PrivacyChatAdmin/PrivacyChatAdmin.csproj -c Release -o desktop-release
& "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe" desktop/installer/PrivacyChatAdmin.iss
```
The setup appears in installer-release. The GitHub workflow builds and verifies the package.
Source snapshots include existing backend scripts, not a guarantee of the exact live database schema. For independent Supabase deployment, review migrations and deploy against a new project; configure server-side Razorpay/webhook secrets separately. Never copy session tokens, admin passwords, private payment keys or user conversations into a source archive. Keep any authorized production backup encrypted and private; use Supabase dashboard backup facilities separately.
