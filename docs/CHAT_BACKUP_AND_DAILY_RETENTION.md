# Privacy Chat: chat backup and daily cleanup

## User export

The Android app's **Backup chats & photos** action creates a ZIP in a location selected by the user. It contains:

- `conversations.json`: accessible, accepted conversations and their IDs.
- `messages.jsonl`: UTF-8 JSON Lines, one message per line.
- `photos/*.jpg`: shared photos attached to exported messages.
- `README.txt`: format and privacy notes.

The archive is not password-protected. Users should save it in a private location. The export includes accessible chat content and shared photos; it does not include account credentials, subscriptions, or payment records.

## Retention

The scheduled database job runs at 00:15 India Standard Time (18:45 UTC). It deletes message rows older than the current date in Asia/Kolkata. Chat messages and their inline photo data are in `privacy_chat.messages`; deleting those rows clears both. It preserves user accounts, device registrations, rooms, room memberships, subscriptions, payment history, and payment proof screenshots.

Users must make a backup before the cleanup if they want to keep prior chat history. The server cannot save a private archive directly to a user's phone while the phone is offline.

## Deployment order

1. Build and install the Android version containing ZIP export.
2. Confirm on a test account that the archive opens and contains text and photos.
3. Apply `backend/privacy_chat_daily_message_retention.sql` to the intended Supabase project.
4. Verify the scheduled job and first run in Supabase Cron history.
5. Verify that messages before the current IST date are cleared and today's messages, accounts, and payment history remain.

Daily deletion reduces retained chat data; it does not increase simultaneous-user capacity. Large-scale capacity still requires load testing and database/storage scaling.
