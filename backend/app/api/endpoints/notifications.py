from typing import Optional, Dict, Any

try:
    from fastapi import APIRouter, Depends
except ImportError:
    class APIRouter:
        def __init__(self, *args, **kwargs): pass
        def post(self, *args, **kwargs): return lambda f: f
        def get(self, *args, **kwargs): return lambda f: f
        def put(self, *args, **kwargs): return lambda f: f
        def delete(self, *args, **kwargs): return lambda f: f
    def Depends(dependency=None): return dependency

try:
    from pydantic import BaseModel
except ImportError:
    class BaseModel:
        def __init__(self, **data):
            for k, v in data.items():
                setattr(self, k, v)
        def dict(self):
            return self.__dict__

from ...core.auth import get_current_user, require_admin_key, check_owner_or_admin, HTTPException
from ...core.db import connect
from ...services.fcm_service import fcm_service

router = APIRouter(prefix="/notifications", tags=["Push Notifications & Alerts"])


class RegisterTokenRequest(BaseModel):
    user_id: Optional[str] = None
    fcm_token: str
    device_type: Optional[str] = "ANDROID"


class UnregisterTokenRequest(BaseModel):
    user_id: Optional[str] = None


class SendNotificationRequest(BaseModel):
    user_id: str
    title: str
    body: str
    category: Optional[str] = "SYSTEM"
    data: Optional[Dict[str, str]] = None


@router.post("/register-token")
async def register_token(
    req: RegisterTokenRequest,
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    """Registers or updates FCM device token for push notification delivery."""
    user_ctx = current_user if isinstance(current_user, dict) else {"user_id": req.user_id, "role": "CUSTOMER"}
    target_uid = req.user_id or user_ctx.get("user_id")
    check_owner_or_admin(target_uid, user_ctx)
    try:
        return fcm_service.register_token(target_uid, req.fcm_token, req.device_type or "ANDROID")
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))


@router.post("/refresh-token")
async def refresh_token(
    req: RegisterTokenRequest,
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    """Refreshes an existing FCM token."""
    return await register_token(req, current_user)


@router.post("/unregister-token")
async def unregister_token(
    req: UnregisterTokenRequest,
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    """Unregisters FCM token when user logs out."""
    user_ctx = current_user if isinstance(current_user, dict) else {"user_id": req.user_id, "role": "CUSTOMER"}
    target_uid = req.user_id or user_ctx.get("user_id")
    check_owner_or_admin(target_uid, user_ctx)
    return fcm_service.unregister_token(target_uid)


@router.get("/me")
async def get_my_notifications(
    limit: int = 50,
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    uid = current_user.get("user_id")
    items = fcm_service.get_user_notifications(uid, limit=limit)
    unread_count = sum(1 for n in items if not n.get("is_read"))
    return {"status": "SUCCESS", "notifications": items, "unread_count": unread_count}


@router.get("/{user_id}")
async def get_notifications(
    user_id: str,
    limit: int = 50,
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    """Retrieves in-app notification history for a user (owner or admin only)."""
    if isinstance(current_user, dict):
        check_owner_or_admin(user_id, current_user)
    return fcm_service.get_user_notifications(user_id, limit=limit)


@router.put("/{notification_id}/read")
async def mark_read(
    notification_id: str,
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    """Marks a notification as read (verifies ownership unless admin)."""
    with connect() as c:
        row = c.execute("SELECT user_id FROM notifications WHERE id=?", (notification_id,)).fetchone()
        if not row:
            raise HTTPException(status_code=404, detail="Notification not found")
        if isinstance(current_user, dict):
            uid = current_user.get("user_id")
            is_admin = bool(current_user.get("is_admin") or current_user.get("role") in ("ADMIN", "SUPERADMIN"))
            if row["user_id"] != uid and not is_admin:
                raise HTTPException(status_code=403, detail="Access denied")
        else:
            uid = row["user_id"]
            is_admin = False
    fcm_service.mark_as_read(notification_id, None if is_admin else uid)
    return {"status": "SUCCESS", "notification_id": notification_id, "is_read": True}


@router.post("/mark-all-read")
async def mark_all_read(
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    uid = current_user.get("user_id")
    with connect() as c:
        c.execute("UPDATE notifications SET is_read=1 WHERE user_id=?", (uid,))
    return {"status": "SUCCESS", "user_id": uid, "message": "All notifications marked as read"}


@router.delete("/clear")
async def clear_my_notifications(
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    uid = current_user.get("user_id")
    with connect() as c:
        c.execute("DELETE FROM notifications WHERE user_id=?", (uid,))
    return {"status": "SUCCESS", "user_id": uid, "message": "Notifications cleared"}


@router.post("/send-test", dependencies=[Depends(require_admin_key)])
async def send_test_notification(req: SendNotificationRequest):
    """Triggers a push and in-app notification for a given user (Admin only)."""
    return fcm_service.send_notification(
        user_id=req.user_id,
        title=req.title,
        body=req.body,
        category=req.category or "SYSTEM",
        data=req.data
    )

