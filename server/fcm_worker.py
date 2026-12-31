#!/usr/bin/env python3
"""Rabta free FCM push worker (see ../FCM-FREE-SERVER.md).

Reads pending documents from the Firestore `push_jobs` outbox (written by
the app, one per message recipient, containing no message content), sends
each push through FCM HTTP v1 via the Firebase Admin SDK, and marks the
job sent/failed. Designed to run on a GitHub Actions cron schedule so no
Blaze billing account is needed; it also runs anywhere Python runs.

Credential (never commit it, never put it in the app):
  FIREBASE_SERVICE_ACCOUNT_JSON  - the service-account JSON content, or
  GOOGLE_APPLICATION_CREDENTIALS - path to the service-account JSON file.
In GitHub Actions this comes from the FIREBASE_SERVICE_ACCOUNT_JSON
repository secret.

Exit code 0 even when individual jobs fail (they are marked failed in
Firestore); non-zero only when the worker itself cannot start.
"""

import json
import os
import sys
from datetime import datetime, timedelta, timezone

import firebase_admin
from firebase_admin import credentials, firestore, messaging

BATCH_LIMIT = 100
CLEANUP_AFTER_DAYS = 7


def init_firebase() -> None:
    raw = os.environ.get("FIREBASE_SERVICE_ACCOUNT_JSON", "").strip()
    if raw:
        cred = credentials.Certificate(json.loads(raw))
        firebase_admin.initialize_app(cred)
    elif os.environ.get("GOOGLE_APPLICATION_CREDENTIALS"):
        firebase_admin.initialize_app()
    else:
        sys.exit(
            "Missing credential: set FIREBASE_SERVICE_ACCOUNT_JSON "
            "(GitHub secret) or GOOGLE_APPLICATION_CREDENTIALS (key file path)."
        )


def send_one(db, job_ref, job: dict) -> str:
    """Send one push; returns the final job status string."""
    recipient_uid = job.get("recipientUid", "")
    sender_name = (job.get("senderName") or "Rabta").strip() or "Rabta"
    is_group = job.get("chatType") == "GROUP"

    user_snap = db.collection("users").document(recipient_uid).get()
    token = (user_snap.get("fcmToken") or "").strip() if user_snap.exists else ""
    if not token:
        return "failed_no_token"

    message = messaging.Message(
        # Data-only payload with the exact keys RabtaMessagingService
        # reads. No message content: the body stays generic.
        data={
            "title": sender_name,
            "body": "New group message" if is_group else "New message",
            "type": "group" if is_group else "chat",
            "chatId": job.get("chatId", ""),
            # Lets the phone drop pushes from blocked senders and honour
            # mute/notification settings before showing anything.
            "senderId": job.get("senderId", ""),
        },
        token=token,
        android=messaging.AndroidConfig(
            priority="high",
            ttl=timedelta(hours=24),
        ),
    )
    try:
        messaging.send(message)
        return "sent"
    except messaging.UnregisteredError:
        # Token is dead (app uninstalled / token rotated). Clear it so we
        # do not keep pushing to it; the app re-registers on next login.
        db.collection("users").document(recipient_uid).update({"fcmToken": ""})
        return "failed_token_invalid"
    except Exception as exc:  # noqa: BLE001 - record and continue the batch
        print(f"push failed for job {job_ref.id}: {type(exc).__name__}")
        return "failed_send_error"


def cleanup_finished(db) -> int:
    cutoff = datetime.now(timezone.utc) - timedelta(days=CLEANUP_AFTER_DAYS)
    deleted = 0
    # Single-field createdAt query (automatic index); filter status here.
    old = (
        db.collection("push_jobs")
        .where("createdAt", "<", cutoff)
        .limit(BATCH_LIMIT)
        .stream()
    )
    for snap in old:
        if (snap.get("status") or "") != "pending":
            snap.reference.delete()
            deleted += 1
    return deleted


def main() -> int:
    init_firebase()
    db = firestore.client()

    pending = (
        db.collection("push_jobs")
        .where("status", "==", "pending")
        .limit(BATCH_LIMIT)
        .stream()
    )
    processed = 0
    for snap in pending:
        job = snap.to_dict() or {}
        status = send_one(db, snap.reference, job)
        snap.reference.update(
            {"status": status, "updatedAt": firestore.SERVER_TIMESTAMP}
        )
        processed += 1

    deleted = cleanup_finished(db)
    print(f"push_jobs processed={processed} cleaned={deleted}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
