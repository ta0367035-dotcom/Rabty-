# Rabta FCM push — free server (no Blaze, no billing)

## Why this exists

Receiving pushes is already done in the app (`RabtaMessagingService`,
`FcmTokenRegistrar`, token saved to `users/{uid}.fcmToken`). **Sending** a
push to another user needs a trusted server holding FCM credentials; the
app itself must never hold them. Cloud Functions would do this but require
the Firebase **Blaze** plan (billing account + card). This design sends
pushes for **free, with no billing account**, using a scheduled
GitHub Actions job as the server.

Nothing here enables billing, and no card is needed at any step.

## How it works

```
Sender phone                Firestore                     GitHub Actions (cron, every 5 min)
------------                ---------                     --------------------------------
send message  ───────────►  chats/{id}/messages/{msg}     server/fcm_worker.py
              ───────────►  push_jobs/{sha256(msg|uid)}   1. read push_jobs status=pending
                            {senderId, recipientUid,      2. read users/{recipient}.fcmToken
                             chatId, senderName,          3. FCM HTTP v1 send (Admin SDK)
                             chatType, status:pending}    4. mark job sent / failed
                                                          5. delete finished jobs > 7 days
Recipient phone  ◄────────  FCM  (data: title, body, type, chatId)
```

- The app writes one `push_jobs` document per other participant after a
  message is stored (`FirestoreChatRepository.enqueuePushJobs`). The job
  contains **no message content** — the notification body is generic
  ("New message" / "New group message") with the sender's display name as
  the title, matching the data keys `RabtaMessagingService` already reads
  (`title`, `body`, `type`, `chatId`).
- Job ids are deterministic (`sha256(messageId|recipientUid)`) and the app
  never overwrites an existing job, so an offline retry does not create a
  duplicate push.
- Firestore rules (`firestore.rules`, `push_jobs`): clients may only
  **create** a `pending` job for another participant of a chat they belong
  to. Clients can never read/list/update/delete jobs. The worker uses the
  Firebase Admin SDK, which bypasses rules.
- The worker (`.github/workflows/fcm-push-worker.yml` +
  `server/fcm_worker.py`) runs on a cron schedule and on manual
  `workflow_dispatch`.

## Honest limits of the free route

- **Not instant.** GitHub cron minimum interval is 5 minutes and runs can
  be delayed further under load, so a push can arrive **5–15+ minutes**
  after the message. The message itself still syncs immediately through
  Firestore when the recipient opens the app; only the notification waits.
  If instant pushes become essential, move the same `fcm_worker.py` logic
  to a free always-on host (below) — no app change needed.
- Scheduled workflows only run from the repository's **default branch**,
  and GitHub disables schedules after **60 days** of repository inactivity
  (public repos) — re-enable from the Actions tab if pushes stop.
- GitHub Actions minutes: unlimited for public repositories; private
  repositories get a monthly free allowance (a 1-minute job every
  5 minutes ≈ 8,600 min/month, which **exceeds** the private free tier).
  For a private repo, either lengthen the interval (e.g. `*/15`), make
  the repo public (the service-account key is a secret, not in the code),
  or use one of the alternatives below.
- A crash between "FCM accepted" and "job marked sent" can re-send one
  push on the next run (at-least-once). The app shows one notification
  per chat, so a duplicate replaces the same notification.
- Firestore free (Spark) quota applies to job reads/writes; at chat-app
  testing scale this is far below the daily free limits. FCM itself is
  free with no per-message charge.

## One-time setup (free, no card)

1. **Deploy the updated `firestore.rules`** (adds `public_keys` and
   `push_jobs`, larger envelope limit). Without this, push-job writes and
   public-key publishing are rejected. Deploying rules is free.
2. **Create a service-account key** (this is the worker's credential):
   Firebase console → Project settings → Service accounts → *Generate new
   private key*. This downloads a JSON file. It is a **full-admin
   credential for the Firebase project** — treat it like a password:
   never commit it, never put it in the app, never share it in chat.
   (Optional hardening: in Google Cloud IAM, give the service account
   only the roles it needs — Firebase Cloud Messaging + Firestore
   read/write — instead of the default broad role, and rotate the key if
   it is ever exposed.)
3. **Store it as a GitHub secret**: repository → Settings → Secrets and
   variables → Actions → New repository secret, name
   `FIREBASE_SERVICE_ACCOUNT_JSON`, value = the whole JSON file content.
4. Push this code (app changes + `server/` + workflows) to the repo's
   default branch. The cron then runs automatically; use
   Actions → *Rabta FCM push worker* → *Run workflow* to test immediately.
5. Test with two phones: send a message from phone A with the app closed
   on phone B; within one cron interval B should show the notification.

Local test of the worker (optional): set `FIREBASE_SERVICE_ACCOUNT_JSON`
(or `GOOGLE_APPLICATION_CREDENTIALS` to the key file path), then
`pip install -r server/requirements.txt && python server/fcm_worker.py`.

## Free alternatives if 5-minute delay is not acceptable

Same `push_jobs` outbox, different runner — the app does not change:

| Option | Delay | Cost | Notes |
| --- | --- | --- | --- |
| GitHub Actions cron (this design) | 5–15+ min | Free (public repo) | Simplest; no new account |
| Cloudflare Workers + Cron Trigger | ~1 min | Free tier | Worker must mint a Google OAuth token from the service account (JWT) and call FCM HTTP v1 + Firestore REST; more code, secrets in Cloudflare |
| Oracle Cloud Always Free VM | Instant (poll every few seconds / Firestore listener) | Free tier, card required for signup verification | Real server; more maintenance |
| A always-on home PC / old phone running `fcm_worker.py` in a loop | Near-instant | Electricity only | Fine for testing with family |

Cloud Functions on Blaze remains the "proper" instant option later; it is
**not** required now and nothing here blocks switching to it — it would
just replace the worker, reading the same `push_jobs` collection (or a
Firestore trigger instead of the outbox).

## What is NOT done yet

- The worker has not been run against the real Firebase project from this
  workspace (no service-account secret here, by design).
- Rules must be deployed and the repo pushed by Tanveer/parent before any
  of this is live. Until then: messages sync through Firestore as before,
  tokens are saved, but no push is sent.
