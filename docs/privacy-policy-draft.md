# Privacy Chat Privacy Policy — Draft for owner review

**Status: Draft only. Do not use as the Play Store policy URL until the owner approves this wording and it is published.**  
**Last updated:** 8 December 2026  
**Service provider:** JYOTI ENTERPRISES, Pune, Maharashtra, India  
**Support:** Ktechipl@gmail.com · +91 93596 18302

> Owner review before publication: the current 0.4.5 Play user build uses email and password sign-in and does not show Aadhaar or PAN fields. This draft describes that build. Confirm the target-age statement before publishing.

## About Privacy Chat

Privacy Chat provides account-based personal and group messaging and photo sharing. This draft describes the Android user app build 0.4.5 prepared for Google Play.

## Information the app handles

- **Account and sign-in:** email address and account password for registration, email verification and sign-in. Supabase Auth processes sign-in credentials. The app also uses an account identifier to associate chats and service records.
- **Messages and photos:** messages, photos selected by the user, chat/group identifiers, sender, and message timestamps. A message or photo is shared with the members of the conversation in which it is sent.
- **Subscription and payment verification:** subscription requests and status, amount, UPI transaction reference, and a payment screenshot when the user submits proof for administrator review. Razorpay may process checkout when its payment link is used. Do not send a UPI PIN, OTP, card security code, or banking password to support.
- **Device registration:** device name, platform, and last-active time, used to enforce the service's one-device access rule and to protect account sessions.
- **Local offline data and backups:** the app keeps an encrypted local cache and send queue so chats can work offline. If the user chooses “Backup chats & photos,” the app creates a ZIP containing accessible conversations and shared photos at a location selected by the user. The ZIP is not password-protected; keep it private. The app does not upload that exported ZIP as part of the backup action.

The reviewed 0.4.5 Play user build does not show Aadhaar or PAN fields, contact-list access, location access, advertising SDKs, or analytics SDKs. If these are added later, this policy and the Play Console declarations must be updated before release.

## How information is used

Information is used to create and secure accounts; deliver personal and group messages and photos; keep offline sends queued; manage the one-device rule; verify subscriptions and payment requests; provide support; and protect the service from misuse.

## Storage, service providers, and sharing

The service uses Supabase for authentication and cloud records. The configured Supabase project is in the India region. Chat messages and their attached photos are stored in the service database and are available to the members of that chat. The Admin dashboard handles account and subscription/payment records; it is not designed to display chat message contents. Authorized service operators may process information when operating, securing, or supporting the service.

Razorpay processes checkout when the user chooses its payment link. Google Play distributes the app and handles Play account and download functions under Google's own terms and privacy policy. No advertising or analytics SDK was identified in the reviewed 0.4.5 Android source.

## Retention and deletion

The active cloud chat store runs a daily cleanup at about **12:15 a.m. India Standard Time**. It deletes messages sent before the start of the current IST calendar day; photos stored with those messages are deleted with them. The cleanup is enabled, and the five most recent scheduled runs checked on 8 December 2026 succeeded. The encrypted offline cache is also pruned by the app's daily retention logic.

An exported backup saved by the user is outside the service's control and is not automatically deleted by this cleanup. Account, device, subscription, and payment-verification records may be kept as needed to operate the service, handle support, protect accounts, and meet applicable record-keeping obligations. To request account or personal-data deletion, contact support using the details above. Requests may be subject to records the service must retain.

## Security

The Android app sends cloud requests over HTTPS. Offline chat data is stored in an encrypted app-private cache. The service uses access controls for accounts and chat membership. The service does not claim end-to-end encryption: chat content is processed by the service to deliver messages and photos.

## Children's privacy — owner confirmation required

Confirm the app's minimum age and whether it is directed to children before publishing this section. The target-audience declaration in Play Console must match the app and this policy.

## Changes to this policy

This policy may be updated when the service or its data practices change. The latest version will be published at the policy URL shown on the Google Play listing.

## Contact

**JYOTI ENTERPRISES**  
Pune, Maharashtra, India  
Email: Ktechipl@gmail.com  
Phone: +91 93596 18302
