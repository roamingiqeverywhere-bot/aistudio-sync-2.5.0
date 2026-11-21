import json
import time
import uuid
import logging
from typing import Dict, Any, Optional, List
from ..core.config import settings
from ..core.db import connect

# Attempt Firebase Admin SDK import
try:
    import firebase_admin
    from firebase_admin import credentials, messaging
    HAS_FIREBASE_ADMIN = True
except ImportError:
    HAS_FIREBASE_ADMIN = False
    messaging = None

class FCMNotificationService:
    """
    Authoritative Firebase Push Notification & In-App Notification Service.
    Supports FCM token management, push notification dispatch, fallback in-app storage,
    and graceful behavior when Firebase credentials are not configured.
    """

    def __init__(self):
        self.firebase_initialized = False
        self._init_firebase_admin()

    def _init_firebase_admin(self):
        if not HAS_FIREBASE_ADMIN:
            logging.info("Firebase Admin SDK Python package not installed; operating in in-app notification mode.")
            return

        if firebase_admin._apps:
            self.firebase_initialized = True
            return

        try:
            cred = None
            if settings.FIREBASE_CREDENTIALS_JSON:
                cred_dict = json.loads(settings.FIREBASE_CREDENTIALS_JSON)
                cred = credentials.Certificate(cred_dict)
            elif settings.FIREBASE_CREDENTIALS_PATH and os.path.exists(settings.FIREBASE_CREDENTIALS_PATH):
                cred = credentials.Certificate(settings.FIREBASE_CREDENTIALS_PATH)

            if cred:
                firebase_admin.initialize_app(cred)
                self.firebase_initialized = True
                logging.info("Firebase Admin SDK successfully initialized.")
        except Exception as e:
            logging.warning(f"Firebase Admin SDK initialization skipped: {e}")

    def register_token(self, user_id: str, fcm_token: str, device_type: str = "ANDROID") -> Dict[str, Any]:
        """Registers or updates FCM device token for a user."""
        if not user_id or not fcm_token:
            raise ValueError("user_id and fcm_token are required")

        now = time.time()
        with connect() as c:
            c.execute("""
                INSERT OR REPLACE INTO fcm_tokens (user_id, fcm_token, device_type, updated_at)
                VALUES (?, ?, ?, ?)
            """, (user_id, fcm_token, device_type, now))

        return {
            "status": "SUCCESS",
            "user_id": user_id,
            "fcm_token_registered": True,
            "device_type": device_type,
            "updated_at": now
        }

    def unregister_token(self, user_id: str) -> Dict[str, Any]:
        """Removes device token on logout or token revocation."""
        with connect() as c:
            c.execute("DELETE FROM fcm_tokens WHERE user_id=?", (user_id,))
        return {"status": "SUCCESS", "user_id": user_id, "token_removed": True}

    def send_notification(
        self,
        user_id: str,
        title: str,
        body: str,
        category: str = "SYSTEM", # BOOKING, MESSAGE, SUPPORT, COMMUNITY, SYSTEM
        data: Optional[Dict[str, str]] = None
    ) -> Dict[str, Any]:
        """
        Dispatches notification:
        1. Stores in-app notification in SQLite DB.
        2. Dispatches FCM push notification if token exists and Firebase initialized.
        """
        notif_id = f"notif_{uuid.uuid4().hex[:12]}"
        now = time.time()
        data_json = json.dumps(data or {})

        # 1. Store in DB
        with connect() as c:
            c.execute("""
                INSERT INTO notifications (id, user_id, title, body, category, data_json, is_read, created_at)
                VALUES (?, ?, ?, ?, ?, ?, 0, ?)
            """, (notif_id, user_id, title, body, category, data_json, now))

            token_row = c.execute("SELECT fcm_token FROM fcm_tokens WHERE user_id=?", (user_id,)).fetchone()
            fcm_token = token_row["fcm_token"] if token_row else None

        # 2. Dispatch FCM Push if configured
        push_status = "NOT_CONFIGURED"
        if fcm_token and self.firebase_initialized and messaging:
            try:
                message = messaging.Message(
                    notification=messaging.Notification(title=title, body=body),
                    data={k: str(v) for k, v in (data or {}).items()},
                    token=fcm_token
                )
                response = messaging.send(message)
                push_status = f"SENT:{response}"
                logging.info(f"FCM push notification sent to user {user_id}: {response}")
            except Exception as e:
                push_status = f"FAILED:{str(e)}"
                logging.warning(f"FCM push notification delivery failed for user {user_id}: {e}")
        elif fcm_token:
            push_status = "IN_APP_SAVED_FCM_MOCK"

        return {
            "status": "SUCCESS",
            "notification_id": notif_id,
            "user_id": user_id,
            "title": title,
            "body": body,
            "category": category,
            "push_delivery_status": push_status,
            "in_app_saved": True,
            "created_at": now
        }

    def get_user_notifications(self, user_id: str, limit: int = 50) -> List[Dict[str, Any]]:
        """Retrieves user's in-app notification history."""
        with connect() as c:
            rows = c.execute("""
                SELECT id, user_id, title, body, category, data_json, is_read, created_at
                FROM notifications
                WHERE user_id=?
                ORDER BY created_at DESC
                LIMIT ?
            """, (user_id, limit)).fetchall()

            result = []
            for r in rows:
                item = dict(r)
                item["is_read"] = bool(item.get("is_read", 0))
                try:
                    item["data"] = json.loads(item.get("data_json", "{}"))
                except Exception:
                    item["data"] = {}
                result.append(item)
            return result

    def mark_as_read(self, notification_id: str, user_id: Optional[str] = None) -> bool:
        """Marks a notification as read."""
        with connect() as c:
            if user_id:
                c.execute("UPDATE notifications SET is_read=1 WHERE id=? AND user_id=?", (notification_id, user_id))
            else:
                c.execute("UPDATE notifications SET is_read=1 WHERE id=?", (notification_id,))
        return True

import os
fcm_service = FCMNotificationService()
