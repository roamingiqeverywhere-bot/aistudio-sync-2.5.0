import hmac
import hashlib
import json
import time
import uuid
import logging
from typing import Dict, Any, Optional

try:
    from fastapi import APIRouter, Request, Header, Body, Depends
except ImportError:
    class APIRouter:
        def __init__(self, *args, **kwargs): pass
        def post(self, *args, **kwargs): return lambda f: f
        def get(self, *args, **kwargs): return lambda f: f
        def put(self, *args, **kwargs): return lambda f: f
        def delete(self, *args, **kwargs): return lambda f: f
    class Request: pass
    def Header(default=None): return default
    def Body(default=None): return default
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

from ...core.config import settings
from ...core.db import connect
from ...core.auth import (
    HTTPException,
    get_current_user,
    require_admin_key,
    check_owner_or_admin,
    log_security_event,
)
from ...services.firestore_sync import firestore_sync

router = APIRouter(prefix="/payments", tags=["Payments & Webhooks"])

MEMBERSHIP_PLANS: Dict[str, Dict[str, Any]] = {
    "plan_monthly": {
        "plan_id": "plan_monthly",
        "title": "Monthly Explorer Plan",
        "price_inr": 499,
        "duration_days": 30,
        "credits": 3,
        "description": "Unlock curated itineraries, member discounts, and 3 priority trip credits for 30 days.",
    },
    "plan_six_month": {
        "plan_id": "plan_six_month",
        "title": "6-Month Explorer Plan",
        "price_inr": 1999,
        "duration_days": 180,
        "credits": 12,
        "description": "Half-year adventure pass with priority concierge, festival deals, and 12 trip credits.",
    },
    "plan_lifetime": {
        "plan_id": "plan_lifetime",
        "title": "Lifetime RoamingIQ VIP",
        "price_inr": 4999,
        "duration_days": 36500,
        "credits": 999,
        "description": "Lifetime unlimited AI itinerary concierge, offline guides, and VIP group-trip access.",
    },
}

class CreateOrderRequest(BaseModel):
    booking_id: str
    amount_inr: Optional[int] = None
    currency: Optional[str] = "INR"

class VerifyPaymentRequest(BaseModel):
    booking_id: str
    razorpay_order_id: str
    razorpay_payment_id: str
    razorpay_signature: str

class DirectUpiInitiateRequest(BaseModel):
    booking_id: str
    amount_inr: Optional[int] = None
    item_title: Optional[str] = None
    category: Optional[str] = None
    reference_number: Optional[str] = None
    plan_id: Optional[str] = None

class BankReconcileRequest(BaseModel):
    transaction_id: str
    utr_number: str
    credited_amount_inr: int
    merchant_upi_id: Optional[str] = None
    event_id: Optional[str] = None
    bank_source: Optional[str] = "BANK_RECONCILIATION_WEBHOOK"
    notes: Optional[str] = ""
    role: Optional[str] = None
    status: Optional[str] = None


class DirectUpiUtrSubmitRequest(BaseModel):
    utr_number: str
    notes: Optional[str] = ""


async def _require_verified_admin_jwt(authorization: Optional[str]) -> Dict[str, Any]:
    """
    Strictly requires a valid, non-expired Bearer JWT belonging to an active ADMIN or SUPERADMIN.
    Rejects missing JWT (401), invalid/expired JWT (401), and CUSTOMER/OPERATOR roles (403).
    Never trusts client-supplied role claims without verifying the server database user record when present.
    """
    if not authorization or not isinstance(authorization, str) or not authorization.startswith("Bearer "):
        log_security_event(
            "ADMIN_PAYMENT_AUTH_MISSING",
            None,
            "ANONYMOUS",
            "UNAUTHORIZED",
            "Missing Bearer JWT on admin payment endpoint",
        )
        raise HTTPException(
            status_code=401,
            detail="Authentication required: Valid Admin Bearer JWT must be provided.",
        )

    caller = await get_current_user(authorization=authorization)
    caller_role = caller.get("role", "CUSTOMER")
    caller_id = caller.get("user_id")
    if caller_role not in ("ADMIN", "SUPERADMIN"):
        log_security_event(
            "ADMIN_PAYMENT_ROLE_FORBIDDEN",
            caller_id,
            caller_role,
            "FORBIDDEN",
            f"Non-admin caller '{caller_id}' ({caller_role}) attempted admin payment operation",
        )
        raise HTTPException(
            status_code=403,
            detail="Admin permission required.",
        )

    with connect() as c:
        user_row = c.execute("SELECT role, status FROM users WHERE id=?", (caller_id,)).fetchone()
        if user_row:
            if (user_row["status"] or "ACTIVE") != "ACTIVE":
                log_security_event(
                    "ADMIN_PAYMENT_ACCOUNT_INACTIVE",
                    caller_id,
                    caller_role,
                    "FORBIDDEN",
                    f"Inactive account '{caller_id}' ({user_row['status']}) rejected",
                )
                raise HTTPException(status_code=403, detail="Admin account is not active.")
            if (user_row["role"] or "") not in ("ADMIN", "SUPERADMIN"):
                log_security_event(
                    "ADMIN_PAYMENT_DB_ROLE_MISMATCH",
                    caller_id,
                    user_row["role"],
                    "FORBIDDEN",
                    f"Caller '{caller_id}' DB role '{user_row['role']}' is not ADMIN",
                )
                raise HTTPException(status_code=403, detail="Admin permission required.")

    return caller


def _record_paid_settlement_in_tx(
    c,
    booking: Dict[str, Any],
    transaction_id: str,
    payment_method: str,
    reference_id: str,
    initiated_by: str,
    confirmed_by: str,
) -> Dict[str, Any]:
    booking_id = booking["id"]
    total = int(booking.get("amount_paid_inr") or 0)
    base = int(round(total / 1.05))
    tax = total - base
    now = time.time()

    inv_id = f"inv_{booking_id}"
    c.execute("""
        INSERT OR IGNORE INTO invoices (
            id, invoice_number, booking_id, user_id, customer_name, item_title,
            category, base_amount_inr, tax_amount_inr, fee_amount_inr, total_amount_inr,
            payment_status, issued_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, 'PAID', ?)
    """, (
        inv_id,
        f"RIQ-INV-{booking_id}",
        booking_id,
        booking["user_id"],
        booking.get("guest_name") or "Traveler",
        booking["item_title"],
        booking.get("category") or "PACKAGE",
        base,
        tax,
        total,
        now,
    ))
    inv_row = c.execute("SELECT * FROM invoices WHERE booking_id=?", (booking_id,)).fetchone()
    invoice_dict = dict(inv_row) if inv_row else None

    ledger_id = f"ldg_{transaction_id}"
    existing_ledger = c.execute(
        "SELECT * FROM financial_ledger WHERE id=? OR (booking_id=? AND reference_id=?)",
        (ledger_id, booking_id, reference_id),
    ).fetchone()
    if not existing_ledger:
        c.execute("""
            INSERT OR IGNORE INTO financial_ledger (
                id, booking_id, transaction_id, payment_method, amount_inr,
                transaction_type, reference_id, initiated_by, confirmed_by, created_at
            ) VALUES (?, ?, ?, ?, ?, 'CREDIT', ?, ?, ?, ?)
        """, (
            ledger_id,
            booking_id,
            transaction_id,
            payment_method,
            total,
            reference_id,
            initiated_by,
            confirmed_by,
            now,
        ))
        existing_ledger = c.execute("SELECT * FROM financial_ledger WHERE id=?", (ledger_id,)).fetchone()
    ledger_dict = dict(existing_ledger) if existing_ledger else None

    entitlement_dict = None
    cat = (booking.get("category") or "").upper()
    if cat in ("MEMBERSHIP", "ITINERARY"):
        ent_id = f"ent_{booking_id}"
        existing_ent = c.execute(
            "SELECT * FROM membership_entitlements WHERE id=? OR booking_id=?",
            (ent_id, booking_id),
        ).fetchone()
        if not existing_ent:
            c.execute("""
                INSERT OR IGNORE INTO membership_entitlements (
                    id, user_id, plan_id, booking_id, status, granted_by, granted_at
                ) VALUES (?, ?, ?, ?, 'ACTIVE', ?, ?)
            """, (
                ent_id,
                booking["user_id"],
                booking.get("item_id") or booking_id,
                booking_id,
                confirmed_by,
                now,
            ))
            existing_ent = c.execute("SELECT * FROM membership_entitlements WHERE id=?", (ent_id,)).fetchone()
        entitlement_dict = dict(existing_ent) if existing_ent else None
        if cat == "ITINERARY" and booking.get("item_id"):
            c.execute(
                "INSERT OR IGNORE INTO user_unlocks (user_id, destination_id, unlocked_at) VALUES (?, ?, ?)",
                (booking["user_id"], booking["item_id"], now),
            )

    return {
        "invoice": invoice_dict,
        "ledger_entry": ledger_dict,
        "membership_entitlement": entitlement_dict,
    }

@router.get("/credentials-status")
async def credentials_status():
    """
    Returns authoritatively whether live Razorpay merchant credentials are configured.
    """
    key_id_set = bool(settings.RAZORPAY_KEY_ID and not settings.RAZORPAY_KEY_ID.startswith("mock_"))
    key_secret_set = bool(settings.RAZORPAY_KEY_SECRET and not settings.RAZORPAY_KEY_SECRET.startswith("mock_"))
    return {
        "gateway": "Razorpay",
        "merchant_configured": key_id_set and key_secret_set,
        "key_id_present": key_id_set,
        "key_secret_present": key_secret_set,
        "supported_methods": ["UPI", "CREDIT_DEBIT_CARDS", "NET_BANKING"],
        "mode": "PRODUCTION" if (key_id_set and key_secret_set) else "TEST_SIMULATION",
        "notice": "Production payments require RAZORPAY_KEY_ID and RAZORPAY_KEY_SECRET in AI Studio Secrets panel." if not (key_id_set and key_secret_set) else "Live credentials verified."
    }

@router.get("/memberships/plans")
async def list_membership_plans():
    """Returns authoritative server-side RoamingIQ membership plans and pricing from the database."""
    try:
        with connect() as c:
            rows = c.execute("SELECT * FROM membership_plans WHERE is_active=1 ORDER BY price_inr ASC").fetchall()
            if rows:
                plans = []
                for r in rows:
                    d = dict(r)
                    try:
                        d["features"] = json.loads(d.pop("features_json", "[]") or "[]")
                    except Exception:
                        d["features"] = []
                    d["is_active"] = bool(d.get("is_active", 1))
                    plans.append(d)
                return {
                    "status": "SUCCESS",
                    "plans": plans,
                }
    except Exception:
        pass
    return {
        "status": "SUCCESS",
        "plans": list(MEMBERSHIP_PLANS.values()),
    }


@router.get("/memberships/me")
async def get_my_memberships(current_user: Dict[str, Any] = Depends(get_current_user)):
    """Returns authenticated user's active membership entitlements and pending Direct UPI membership checkouts."""
    user_id = current_user.get("user_id")
    if not user_id:
        raise HTTPException(status_code=401, detail="Authentication required")
    with connect() as c:
        ent_rows = c.execute(
            "SELECT * FROM membership_entitlements WHERE user_id=? ORDER BY granted_at DESC",
            (user_id,),
        ).fetchall()
        pending_rows = c.execute(
            """
            SELECT b.id AS booking_id, b.item_id AS plan_id, b.item_title, b.amount_paid_inr,
                   b.status AS booking_status, t.id AS transaction_id, t.status AS transaction_status,
                   t.created_at
            FROM bookings b
            LEFT JOIN direct_upi_transactions t ON t.booking_id = b.id
            WHERE b.user_id=? AND b.category='MEMBERSHIP'
            ORDER BY b.created_at DESC
            """,
            (user_id,),
        ).fetchall()
    return {
        "status": "SUCCESS",
        "user_id": user_id,
        "active_entitlements": [dict(r) for r in ent_rows],
        "membership_orders": [dict(r) for r in pending_rows],
    }


@router.post("/create-order")
async def create_payment_order(
    req: CreateOrderRequest,
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    """
    Creates a payment order for package/activity bookings.
    Requires authentication and booking ownership; derives amount strictly from server booking record.
    """
    if not current_user or not current_user.get("user_id"):
        raise HTTPException(status_code=401, detail="Authentication required")

    booking_id = req.booking_id
    with connect() as c:
        row = c.execute("SELECT * FROM bookings WHERE id=?", (booking_id,)).fetchone()
        if not row:
            raise HTTPException(status_code=404, detail="Booking not found")
        booking = dict(row)

    check_owner_or_admin(booking["user_id"], current_user)

    server_amount = int(booking.get("amount_paid_inr") or 0)
    amount_inr = server_amount if server_amount > 0 else int(req.amount_inr or 0)
    if amount_inr <= 0:
        raise HTTPException(status_code=400, detail="Booking amount must be greater than zero")
    amount_paise = amount_inr * 100

    key_id_set = bool(settings.RAZORPAY_KEY_ID and not settings.RAZORPAY_KEY_ID.startswith("mock_"))
    key_secret_set = bool(settings.RAZORPAY_KEY_SECRET and not settings.RAZORPAY_KEY_SECRET.startswith("mock_"))

    if settings.ENVIRONMENT == "production" and not (key_id_set and key_secret_set):
        raise HTTPException(status_code=503, detail="Razorpay gateway credentials are not configured in production; use Direct UPI checkout.")

    if key_id_set and key_secret_set:
        # Live Razorpay credentials available
        try:
            import urllib.request
            import base64
            
            url = "https://api.razorpay.com/v1/orders"
            payload = json.dumps({
                "amount": amount_paise,
                "currency": req.currency or "INR",
                "receipt": f"receipt_{booking_id}",
                "notes": {
                    "booking_id": booking_id,
                    "item_title": booking.get("item_title", "Travel Booking")
                }
            }).encode("utf-8")
            
            auth_str = f"{settings.RAZORPAY_KEY_ID}:{settings.RAZORPAY_KEY_SECRET}"
            b64_auth = base64.b64encode(auth_str.encode("utf-8")).decode("utf-8")
            
            request = urllib.request.Request(url, data=payload, headers={
                "Content-Type": "application/json",
                "Authorization": f"Basic {b64_auth}"
            })
            
            with urllib.request.urlopen(request) as response:
                res_data = json.loads(response.read().decode("utf-8"))
                return {
                    "status": "SUCCESS",
                    "mode": "PRODUCTION",
                    "order_id": res_data.get("id"),
                    "amount_inr": amount_inr,
                    "amount_paise": amount_paise,
                    "currency": req.currency or "INR",
                    "key_id": settings.RAZORPAY_KEY_ID,
                    "booking_id": booking_id
                }
        except Exception as e:
            logging.warning(f"Razorpay API call failed: {e}.")
            if settings.ENVIRONMENT == "production":
                raise HTTPException(status_code=502, detail="Payment gateway order creation failed.")

    # Non-production test simulation fallback (no hardcoded mock key returned)
    test_order_id = f"order_test_{uuid.uuid4().hex[:12]}"
    return {
        "status": "SUCCESS",
        "mode": "TEST_SIMULATION",
        "order_id": test_order_id,
        "amount_inr": amount_inr,
        "amount_paise": amount_paise,
        "currency": req.currency or "INR",
        "key_id": settings.RAZORPAY_KEY_ID if key_id_set else "",
        "booking_id": booking_id,
        "notice": "Test mode payment order generated in development environment."
    }

@router.post("/verify")
async def verify_payment(
    req: VerifyPaymentRequest,
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    """
    Authenticated payment verification for Razorpay gateway orders.
    Validates HMAC signature, verifies booking ownership, and strictly forbids Direct UPI bookings from bypassing bank reconciliation.
    """
    if not current_user or not current_user.get("user_id"):
        raise HTTPException(status_code=401, detail="Authentication required")

    booking_id = req.booking_id
    order_id = req.razorpay_order_id
    payment_id = req.razorpay_payment_id
    signature = req.razorpay_signature

    is_production = settings.ENVIRONMENT == "production"
    is_test_order = (not is_production) and (order_id.startswith("order_test_") or signature == "test_sig")
    key_secret_set = bool(settings.RAZORPAY_KEY_SECRET and not settings.RAZORPAY_KEY_SECRET.startswith("mock_"))

    if is_production and not key_secret_set:
        raise HTTPException(status_code=503, detail="Payment gateway secret not configured in production")

    if (is_production or key_secret_set) and not is_test_order:
        if not signature or signature == "test_sig" or order_id.startswith("order_test_"):
            raise HTTPException(status_code=400, detail="Invalid payment signature")
        msg = f"{order_id}|{payment_id}"
        expected = hmac.new(
            settings.RAZORPAY_KEY_SECRET.encode("utf-8"),
            msg.encode("utf-8"),
            hashlib.sha256
        ).hexdigest()
        if not hmac.compare_digest(expected, signature):
            raise HTTPException(status_code=400, detail="Invalid payment signature")

    with connect() as c:
        row = c.execute("SELECT * FROM bookings WHERE id=?", (booking_id,)).fetchone()
        if not row:
            raise HTTPException(status_code=404, detail="Booking not found")
        existing_bk = dict(row)
        check_owner_or_admin(existing_bk["user_id"], current_user)
        if existing_bk.get("status") == "AWAITING_UPI_VERIFICATION" or existing_bk.get("payment_mode") == "DIRECT_UPI":
            raise HTTPException(
                status_code=403,
                detail="Direct UPI bookings cannot be confirmed via client payment verification. Authoritative bank reconciliation is required.",
            )

        c.execute("""
            UPDATE bookings
            SET status='PAID', payment_mode='RAZORPAY', reference_number=?
            WHERE id=?
        """, (payment_id, booking_id))
        updated = dict(c.execute("SELECT * FROM bookings WHERE id=?", (booking_id,)).fetchone())
        _record_paid_settlement_in_tx(
            c,
            booking=updated,
            transaction_id=payment_id,
            payment_method="RAZORPAY",
            reference_id=payment_id,
            initiated_by=updated["user_id"],
            confirmed_by="RAZORPAY_VERIFY_API",
        )

    if firestore_sync.enabled:
        try:
            await firestore_sync.sync_booking(updated)
        except Exception as e:
            logging.warning(f"Firestore sync skipped: {e}")

    return {
        "status": "success",
        "booking_id": booking_id,
        "payment_id": payment_id,
        "booking_status": "PAID",
        "mode": "TEST_SIMULATION" if is_test_order else "PRODUCTION",
        "category": updated.get("category", "PACKAGE")
    }

@router.get("/history/{user_id}")
async def get_payment_history(
    user_id: str,
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    """
    Retrieves payment history for a given user (strictly isolated to owner or admin).
    """
    if not current_user or not current_user.get("user_id"):
        raise HTTPException(status_code=401, detail="Authentication required")
    check_owner_or_admin(user_id, current_user)
    with connect() as c:
        rows = c.execute("""
            SELECT id, item_title, category, amount_paid_inr, status, date, reference_number, payment_mode, created_at
            FROM bookings
            WHERE user_id=?
            ORDER BY created_at DESC
        """, (user_id,)).fetchall()
        return [dict(r) for r in rows]

@router.post("/webhook/razorpay")
async def razorpay_webhook(
    request: Request,
    x_razorpay_signature: Optional[str] = Header(None)
):
    """
    Authoritative Razorpay Webhook Handler.
    Validates signature, prevents duplicate processing using idempotency logging,
    and updates booking status for captured and failed payments.
    """
    raw_body = await request.body() if request else b""
    is_production = settings.ENVIRONMENT == "production"
    secret = settings.RAZORPAY_WEBHOOK_SECRET or settings.RAZORPAY_KEY_SECRET
    key_secret_set = bool(secret and not secret.startswith("mock_"))

    if is_production and not key_secret_set:
        raise HTTPException(status_code=503, detail="Webhook secret not configured in production")

    if is_production or key_secret_set:
        if not x_razorpay_signature:
            logging.warning("Razorpay Webhook: Missing signature header")
            raise HTTPException(status_code=400, detail="Missing signature header")

        expected_signature = hmac.new(
            secret.encode("utf-8"),
            raw_body,
            hashlib.sha256
        ).hexdigest()
        
        if not hmac.compare_digest(expected_signature, x_razorpay_signature):
            logging.error("Razorpay Webhook: Invalid signature")
            raise HTTPException(status_code=400, detail="Invalid signature")

    try:
        data = json.loads(raw_body.decode("utf-8")) if raw_body else {}
        event = data.get("event", "payment.captured")
        event_id = data.get("event_id") or data.get("id") or f"evt_{hashlib.md5(raw_body).hexdigest() if raw_body else uuid.uuid4().hex}"
        payload = data.get("payload", {})
        
        # 1. Check Idempotency Table
        with connect() as c:
            existing_event = c.execute("SELECT event_id FROM idempotency_log WHERE event_id=?", (event_id,)).fetchone()
            if existing_event:
                logging.info(f"Razorpay Webhook: Duplicate event {event_id} skipped.")
                return {
                    "status": "duplicate_skipped",
                    "event_id": event_id,
                    "notice": "Event was already processed idempotently."
                }
            
            # Record Event in Idempotency Table
            c.execute("""
                INSERT INTO idempotency_log (event_id, event_type, processed_at, payload_json)
                VALUES (?, ?, ?, ?)
            """, (event_id, event, time.time(), json.dumps(data)[:1000]))

        # 2. Handle Events
        payment_entity = payload.get("payment", {}).get("entity", {})
        payment_id = payment_entity.get("id", f"pay_wh_{uuid.uuid4().hex[:8]}")
        booking_id = payment_entity.get("notes", {}).get("booking_id") or data.get("booking_id")
        
        if event == "payment.captured":
            if booking_id:
                await handle_payment_success(booking_id, payment_id)
            else:
                logging.warning(f"Razorpay Webhook: No booking_id in notes for payment {payment_id}")
        elif event == "payment.failed":
            if booking_id:
                await handle_payment_failure(booking_id, payment_id)

        return {"status": "processed", "event": event, "event_id": event_id}
        
    except HTTPException:
        raise
    except Exception as e:
        logging.error(f"Razorpay Webhook Error: {e}")
        raise HTTPException(status_code=500, detail=f"Internal server error: {str(e)}")

async def handle_payment_success(booking_id: str, payment_id: str):
    """Updates authoritative DB and mirrors to Firestore."""
    with connect() as c:
        row = c.execute("SELECT * FROM bookings WHERE id=?", (booking_id,)).fetchone()
        if not row:
            logging.error(f"Payment Success: Booking {booking_id} not found")
            return

        c.execute("""
            UPDATE bookings 
            SET status='PAID', payment_mode='RAZORPAY', reference_number=? 
            WHERE id=? AND status != 'PAID'
        """, (payment_id, booking_id))
        
        updated_row = c.execute("SELECT * FROM bookings WHERE id=?", (booking_id,)).fetchone()
        b = dict(updated_row)
        _record_paid_settlement_in_tx(
            c,
            booking=b,
            transaction_id=payment_id,
            payment_method="RAZORPAY_WEBHOOK",
            reference_id=payment_id,
            initiated_by=b["user_id"],
            confirmed_by="RAZORPAY_WEBHOOK",
        )

    try:
        await firestore_sync.sync_booking(b)
    except Exception as e:
        logging.warning(f"Firestore sync skipped: {e}")
    logging.info(f"Booking {booking_id} marked as PAID via Razorpay {payment_id}")

async def handle_payment_failure(booking_id: str, payment_id: str):
    """Marks booking payment as failed."""
    with connect() as c:
        c.execute("""
            UPDATE bookings 
            SET status='PAYMENT_FAILED', reference_number=? 
            WHERE id=? AND status != 'PAID'
        """, (payment_id, booking_id))
    logging.info(f"Booking {booking_id} marked as PAYMENT_FAILED via Razorpay {payment_id}")


@router.post("/direct-upi/initiate")
async def initiate_direct_upi_payment(
    req: DirectUpiInitiateRequest,
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    """
    Initiates a Direct UPI transfer into AWAITING_UPI_VERIFICATION state.
    Never transitions to PAID on client submission.
    """
    user_id = current_user.get("user_id")
    if not user_id:
        raise HTTPException(status_code=401, detail="Authentication required")

    from ...core.config import normalize_environment
    if normalize_environment(settings.ENVIRONMENT) == "demo" or str(user_id).lower() in ("demo_explorer", "demo_customer_999") or str(current_user.get("role", "")).upper() == "DEMO_EXPLORER":
        raise HTTPException(status_code=403, detail="Demo Mode: Real payment initiation is disabled")
    if (req.booking_id or "").strip().upper().startswith("DEMO-"):
        raise HTTPException(status_code=400, detail="Simulated Demo bookings cannot initiate real UPI payments")

    now = time.time()
    txn_id = f"UPI-{uuid.uuid4().hex[:8].upper()}"

    with connect() as c:
        row = c.execute("SELECT * FROM bookings WHERE id=?", (req.booking_id,)).fetchone()
        if row:
            booking = dict(row)
            check_owner_or_admin(booking["user_id"], current_user)
            if booking["status"] in ("PAID", "CONFIRMED"):
                raise HTTPException(status_code=409, detail="Booking is already paid.")
            server_amount = int(booking.get("amount_paid_inr") or 0)
            amount_inr = server_amount if server_amount > 0 else int(req.amount_inr or 0)
            if amount_inr <= 0:
                raise HTTPException(status_code=400, detail="Payment amount must be greater than zero.")
            customer_name = booking.get("guest_name") or current_user.get("full_name") or "Traveler"
            ref_no = req.reference_number or booking.get("reference_number") or txn_id
            c.execute("""
                UPDATE bookings
                SET status='AWAITING_UPI_VERIFICATION', payment_mode='DIRECT_UPI'
                WHERE id=?
            """, (req.booking_id,))
        else:
            cat_upper = (req.category or "").strip().upper()
            resolved_title = (req.item_title or "").strip()
            resolved_item_id = (req.plan_id or req.booking_id or "").strip()

            if cat_upper == "MEMBERSHIP" or resolved_item_id in MEMBERSHIP_PLANS:
                plan = MEMBERSHIP_PLANS.get(resolved_item_id)
                if not plan:
                    raise HTTPException(status_code=422, detail="Invalid membership plan_id")
                amount_inr = int(plan["price_inr"])
                resolved_title = plan["title"]
                cat_upper = "MEMBERSHIP"
            elif cat_upper == "PACKAGE" and resolved_item_id:
                pkg = c.execute("SELECT title, price_inr, discounted_price_inr FROM packages WHERE id=?", (resolved_item_id,)).fetchone()
                if pkg:
                    unit = pkg["discounted_price_inr"] if (pkg["discounted_price_inr"] or 0) > 0 else pkg["price_inr"]
                    amount_inr = int(unit)
                    resolved_title = pkg["title"]
                else:
                    if not resolved_title or not req.amount_inr or req.amount_inr <= 0:
                        raise HTTPException(status_code=404, detail="Booking not found")
                    amount_inr = int(req.amount_inr)
            elif cat_upper == "ACTIVITY" and resolved_item_id:
                act = c.execute("SELECT title, price_inr, discounted_price_inr FROM activities WHERE id=?", (resolved_item_id,)).fetchone()
                if act:
                    unit = act["discounted_price_inr"] if (act["discounted_price_inr"] or 0) > 0 else act["price_inr"]
                    amount_inr = int(unit)
                    resolved_title = act["title"]
                else:
                    if not resolved_title or not req.amount_inr or req.amount_inr <= 0:
                        raise HTTPException(status_code=404, detail="Booking not found")
                    amount_inr = int(req.amount_inr)
            else:
                if not resolved_title or not cat_upper or not req.amount_inr or req.amount_inr <= 0:
                    raise HTTPException(status_code=404, detail="Booking not found")
                amount_inr = int(req.amount_inr)

            customer_name = current_user.get("full_name") or current_user.get("email") or "Traveler"
            ref_no = req.reference_number or f"REF-{cat_upper[:3]}-{uuid.uuid4().hex[:6].upper()}"
            c.execute("""
                INSERT INTO bookings (
                    id, user_id, operator_id, item_id, item_title, category,
                    amount_paid_inr, status, date, reference_number, guest_name,
                    sub_item_id, payment_mode, passenger_count, passenger_phone, notes, created_at
                ) VALUES (?, ?, 'op_roamingiq', ?, ?, ?, ?, 'AWAITING_UPI_VERIFICATION', ?, ?, ?, '', 'DIRECT_UPI', 1, '', '', ?)
            """, (
                req.booking_id,
                user_id,
                resolved_item_id,
                resolved_title,
                cat_upper,
                amount_inr,
                time.strftime("%Y-%m-%d"),
                ref_no,
                customer_name,
                now,
            ))

        c.execute("""
            INSERT INTO direct_upi_transactions (
                id, booking_id, user_id, customer_name, upi_id, payee_name,
                amount_inr, reference_number, status, initiated_by, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'AWAITING_UPI_VERIFICATION', ?, ?)
        """, (
            txn_id,
            req.booking_id,
            user_id,
            customer_name,
            settings.DIRECT_UPI_VPA,
            settings.DIRECT_UPI_PAYEE_NAME,
            amount_inr,
            ref_no,
            user_id,
            now,
        ))
        booking_after = dict(c.execute("SELECT * FROM bookings WHERE id=?", (req.booking_id,)).fetchone())

    log_security_event(
        "DIRECT_UPI_INITIATED",
        user_id,
        current_user.get("role", "CUSTOMER"),
        "SUCCESS",
        f"Direct UPI transaction {txn_id} initiated for booking {req.booking_id} (Rs.{amount_inr})",
        target_resource_id=req.booking_id,
    )
    if firestore_sync.enabled:
        try:
            await firestore_sync.sync_booking(booking_after)
        except Exception:
            pass

    return {
        "status": "AWAITING_UPI_VERIFICATION",
        "transaction_id": txn_id,
        "booking_id": req.booking_id,
        "upi_id": settings.DIRECT_UPI_VPA,
        "payee_name": settings.DIRECT_UPI_PAYEE_NAME,
        "amount_inr": amount_inr,
        "reference_number": ref_no,
        "message": "Direct UPI transfer recorded and awaiting authoritative bank reconciliation.",
    }


@router.get("/direct-upi/transactions")
async def list_direct_upi_transactions(
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    """
    Lists Direct UPI transactions. Admins view all platform transactions; customers view only their own.
    Operators are forbidden from accessing platform payment reconciliation records.
    """
    role = current_user.get("role", "CUSTOMER")
    user_id = current_user.get("user_id")
    if role == "OPERATOR":
        log_security_event(
            "DIRECT_UPI_QUEUE_ACCESS_DENIED",
            user_id,
            "OPERATOR",
            "FORBIDDEN",
            "Operator attempted to access platform Direct UPI transactions",
        )
        raise HTTPException(status_code=403, detail="Operators are not authorized to access platform payment transactions.")

    with connect() as c:
        if role in ("ADMIN", "SUPERADMIN"):
            rows = c.execute("SELECT * FROM direct_upi_transactions ORDER BY created_at DESC").fetchall()
        else:
            rows = c.execute(
                "SELECT * FROM direct_upi_transactions WHERE user_id=? ORDER BY created_at DESC",
                (user_id,),
            ).fetchall()
    return {
        "status": "SUCCESS",
        "reconciliation_configured": bool(settings.BANK_RECONCILIATION_SECRET),
        "transactions": [dict(r) for r in rows],
    }


@router.get("/direct-upi/{transaction_id}")
async def get_direct_upi_transaction_status(
    transaction_id: str,
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    """
    Returns live verification status for a single Direct UPI transaction.
    Strictly isolated to the transaction owner or an administrator. Operators are forbidden.
    """
    role = current_user.get("role", "CUSTOMER")
    if role == "OPERATOR":
        raise HTTPException(status_code=403, detail="Operators are not authorized to access payment transactions.")

    with connect() as c:
        txn_row = c.execute("SELECT * FROM direct_upi_transactions WHERE id=?", (transaction_id.strip(),)).fetchone()
        if not txn_row:
            raise HTTPException(status_code=404, detail="Direct UPI transaction not found.")
        txn = dict(txn_row)
        check_owner_or_admin(txn["user_id"], current_user)
        bk_row = c.execute("SELECT status, reference_number FROM bookings WHERE id=?", (txn["booking_id"],)).fetchone()
        inv_row = c.execute("SELECT invoice_number FROM invoices WHERE booking_id=?", (txn["booking_id"],)).fetchone()

    return {
        "status": "SUCCESS",
        "transaction_id": txn["id"],
        "booking_id": txn["booking_id"],
        "transaction_status": txn["status"],
        "booking_status": bk_row["status"] if bk_row else "AWAITING_UPI_VERIFICATION",
        "utr_number": txn.get("utr_number") or "",
        "reference_number": txn.get("reference_number") or (bk_row["reference_number"] if bk_row else ""),
        "amount_inr": int(txn.get("amount_inr") or 0),
        "verified_by": txn.get("verified_by") or "",
        "verified_at": txn.get("verified_at"),
        "invoice_number": inv_row["invoice_number"] if inv_row else None,
        "reconciliation_configured": bool(settings.BANK_RECONCILIATION_SECRET),
    }


@router.post("/direct-upi/{transaction_id}/submit-utr")
async def submit_direct_upi_utr(
    transaction_id: str,
    req: DirectUpiUtrSubmitRequest,
    current_user: Dict[str, Any] = Depends(get_current_user),
):
    """
    Records a customer-submitted 10-24 char bank UTR / UPI reference number on a pending Direct UPI transaction.
    SECURITY INVARIANT: Never marks the transaction VERIFIED or the booking PAID.
    Status remains AWAITING_UPI_VERIFICATION until HMAC-signed bank reconciliation settles it.
    """
    import re
    role = current_user.get("role", "CUSTOMER")
    user_id = current_user.get("user_id")
    if role == "OPERATOR":
        raise HTTPException(status_code=403, detail="Operators are not authorized to submit customer UTRs.")

    from ...core.config import normalize_environment
    if normalize_environment(settings.ENVIRONMENT) == "demo" or str(user_id).lower() in ("demo_explorer", "demo_customer_999"):
        raise HTTPException(status_code=403, detail="Demo Mode: Real UTR submission is disabled.")

    utr = (req.utr_number or "").strip().upper()
    if not re.match(r"^[A-Z0-9]{10,24}$", utr):
        raise HTTPException(
            status_code=422,
            detail="Invalid UTR reference: enter a 10 to 24 character alphanumeric UPI/bank reference number.",
        )

    txn_id = transaction_id.strip()
    if txn_id.upper().startswith("DEMO-"):
        raise HTTPException(status_code=400, detail="Simulated Demo transactions cannot submit real UTRs.")

    with connect() as c:
        txn_row = c.execute("SELECT * FROM direct_upi_transactions WHERE id=?", (txn_id,)).fetchone()
        if not txn_row:
            raise HTTPException(status_code=404, detail="Direct UPI transaction not found.")
        txn = dict(txn_row)
        check_owner_or_admin(txn["user_id"], current_user)

        if txn["status"] == "VERIFIED":
            raise HTTPException(status_code=409, detail="This Direct UPI transaction has already been verified and settled.")

        dup_verified = c.execute(
            "SELECT id FROM direct_upi_transactions WHERE utr_number=? AND id!=? AND status='VERIFIED'",
            (utr, txn_id),
        ).fetchone()
        if dup_verified:
            raise HTTPException(status_code=409, detail=f"UTR '{utr}' has already been reconciled on another order.")

        c.execute(
            "UPDATE direct_upi_transactions SET utr_number=?, admin_notes=? WHERE id=?",
            (utr, (req.notes or txn.get("admin_notes") or "").strip(), txn_id),
        )
        c.execute(
            "UPDATE bookings SET reference_number=? WHERE id=? AND status != 'PAID'",
            (utr, txn["booking_id"]),
        )
        updated_txn = dict(c.execute("SELECT * FROM direct_upi_transactions WHERE id=?", (txn_id,)).fetchone())

    log_security_event(
        "DIRECT_UPI_UTR_SUBMITTED",
        user_id,
        role,
        "SUCCESS",
        f"Customer submitted UTR {utr} for transaction {txn_id}; status remains AWAITING_UPI_VERIFICATION",
        target_resource_id=txn_id,
    )
    return {
        "status": "AWAITING_UPI_VERIFICATION",
        "transaction_id": updated_txn["id"],
        "booking_id": updated_txn["booking_id"],
        "utr_number": updated_txn["utr_number"],
        "booking_status": "AWAITING_UPI_VERIFICATION",
        "message": "UTR recorded. Payment remains AWAITING_UPI_VERIFICATION until bank credit is reconciled.",
    }


@router.get("/financial-ledger")
async def list_financial_ledger(
    authorization: Optional[str] = Header(default=None),
):
    """
    Lists authoritative financial ledger entries.
    Requires a valid, non-expired Bearer JWT with ADMIN or SUPERADMIN role.
    Rejects missing JWT (401), invalid/expired JWT (401), and CUSTOMER/OPERATOR roles (403).
    """
    await _require_verified_admin_jwt(authorization)
    with connect() as c:
        rows = c.execute("SELECT * FROM financial_ledger ORDER BY created_at DESC").fetchall()
    return {
        "status": "SUCCESS",
        "reconciliation_configured": bool(settings.BANK_RECONCILIATION_SECRET),
        "entries": [dict(r) for r in rows],
    }


@router.post("/direct-upi/reconcile")
async def reconcile_direct_upi_payment(
    req: BankReconcileRequest,
    x_bank_signature: Optional[str] = Header(default=None),
    authorization: Optional[str] = Header(default=None),
):
    """
    Authoritative Bank / Aggregator & Admin Reconciliation Endpoint.

    Mandatory Security Contract:
    1. Requires a valid, non-expired Bearer JWT in the `Authorization` header belonging to an
       active `ADMIN` or `SUPERADMIN` user (missing/invalid/expired JWT -> 401; CUSTOMER/OPERATOR -> 403).
       Any client-supplied `role` or `status` fields in the request payload are ignored and logged.
    2. Requires `BANK_RECONCILIATION_SECRET` to be configured on the server; otherwise fails closed
       with 503 Service Unavailable (`BLOCKED: ...`) and preserves `AWAITING_UPI_VERIFICATION` status.
    3. Verifies the merchant payee UPI ID (`wanve.akash.63-2@okhdfcbank`) and verifies the HMAC-SHA256
       `X-Bank-Signature` computed with `BANK_RECONCILIATION_SECRET` over the canonical string:
       `f"{transaction_id}|{utr_number}|{credited_amount_inr}"` (or `f"{transaction_id}|{utr_number}|{credited_amount_inr}|{merchant_upi_id}"`).
    4. Verifies that `transaction_id` exists, has not already been settled, `utr_number` has not been
       used on any other transaction, `event_id` has not been replayed in `idempotency_log`, and
       `credited_amount_inr` exactly matches the server-side pending order amount (`txn.amount_inr == booking.amount_paid_inr`).
    5. Atomically transitions the transaction to `VERIFIED` and booking to `PAID`, and records the
       invoice, financial ledger entry, and membership/itinerary entitlement.
    """
    if req.role or req.status:
        log_security_event(
            "DIRECT_UPI_CLIENT_OVERRIDE_ATTEMPT",
            None,
            "UNTRUSTED_PAYLOAD",
            "IGNORED",
            f"Ignored client-supplied role='{req.role}' / status='{req.status}' on reconciliation request for {req.transaction_id}",
            target_resource_id=req.transaction_id,
        )

    caller = await _require_verified_admin_jwt(authorization)
    admin_actor_id = caller.get("user_id")

    from ...core.config import normalize_environment
    if normalize_environment(settings.ENVIRONMENT) == "demo":
        raise HTTPException(status_code=403, detail="Demo Mode cannot reconcile or settle payments.")

    secret = (settings.BANK_RECONCILIATION_SECRET or "").strip()
    if not secret:
        log_security_event(
            "DIRECT_UPI_RECONCILE_UNCONFIGURED",
            admin_actor_id,
            "ADMIN",
            "REJECTED",
            f"Attempted reconciliation for {req.transaction_id} while BANK_RECONCILIATION_SECRET is unconfigured",
            target_resource_id=req.transaction_id,
        )
        raise HTTPException(
            status_code=503,
            detail="BLOCKED: Authoritative bank reconciliation mechanism is not configured. Payment remains AWAITING_UPI_VERIFICATION.",
        )

    txn_id = (req.transaction_id or "").strip()
    utr = (req.utr_number or "").strip()
    if not txn_id or not utr:
        raise HTTPException(status_code=400, detail="Valid transaction_id and bank UTR reference are required.")
    if txn_id.upper().startswith("DEMO-"):
        raise HTTPException(status_code=400, detail="Simulated Demo transactions cannot be reconciled.")

    expected_vpa = (settings.DIRECT_UPI_VPA or "wanve.akash.63-2@okhdfcbank").strip()
    if req.merchant_upi_id is not None and req.merchant_upi_id.strip().lower() != expected_vpa.lower():
        log_security_event(
            "DIRECT_UPI_MERCHANT_VPA_MISMATCH",
            admin_actor_id,
            "ADMIN",
            "REJECTED",
            f"Rejected reconciliation for {txn_id}: incorrect merchant_upi_id '{req.merchant_upi_id}' (expected '{expected_vpa}')",
            target_resource_id=txn_id,
        )
        raise HTTPException(
            status_code=400,
            detail=f"Incorrect merchant UPI ID '{req.merchant_upi_id}'. Expected '{expected_vpa}'.",
        )

    canonical_v1 = f"{txn_id}|{utr}|{req.credited_amount_inr}".encode("utf-8")
    canonical_v2 = f"{txn_id}|{utr}|{req.credited_amount_inr}|{expected_vpa}".encode("utf-8")
    expected_sig_v1 = hmac.new(secret.encode("utf-8"), canonical_v1, hashlib.sha256).hexdigest()
    expected_sig_v2 = hmac.new(secret.encode("utf-8"), canonical_v2, hashlib.sha256).hexdigest()
    provided_sig = (x_bank_signature or "").strip() if isinstance(x_bank_signature, str) else ""
    sig_valid = bool(provided_sig) and (
        hmac.compare_digest(expected_sig_v1, provided_sig)
        or hmac.compare_digest(expected_sig_v2, provided_sig)
    )
    if not sig_valid:
        log_security_event(
            "DIRECT_UPI_RECONCILE_INVALID_SIGNATURE",
            admin_actor_id,
            "ADMIN",
            "UNAUTHORIZED",
            f"Invalid or missing bank signature for transaction {txn_id}",
            target_resource_id=txn_id,
        )
        raise HTTPException(status_code=401, detail="Invalid or missing bank reconciliation signature.")

    now = time.time()
    confirmed_by = admin_actor_id or "BANK_RECONCILIATION_WEBHOOK"
    event_key = (req.event_id or "").strip() or f"upi_reconcile:{txn_id}:{utr}"

    with connect() as c:
        existing_evt = c.execute(
            "SELECT event_id FROM idempotency_log WHERE event_id=?",
            (event_key,),
        ).fetchone()

        txn_row = c.execute("SELECT * FROM direct_upi_transactions WHERE id=?", (txn_id,)).fetchone()
        if not txn_row:
            log_security_event(
                "DIRECT_UPI_TXN_NOT_FOUND",
                admin_actor_id,
                "ADMIN",
                "REJECTED",
                f"Reconciliation attempted for unknown transaction_id '{txn_id}'",
                target_resource_id=txn_id,
            )
            raise HTTPException(status_code=404, detail="Direct UPI transaction not found.")
        txn = dict(txn_row)

        if (txn.get("upi_id") or "").strip().lower() != expected_vpa.lower():
            raise HTTPException(
                status_code=400,
                detail=f"Transaction merchant UPI ID '{txn.get('upi_id')}' does not match authorized payee '{expected_vpa}'.",
            )

        if existing_evt or txn["status"] == "VERIFIED":
            log_security_event(
                "DIRECT_UPI_REPLAY_OR_DUPLICATE_REJECTED",
                admin_actor_id,
                "ADMIN",
                "REJECTED",
                f"Rejected duplicate or replayed settlement event '{event_key}' for transaction {txn['id']}",
                target_resource_id=txn["id"],
            )
            raise HTTPException(
                status_code=409,
                detail=f"Duplicate or replayed settlement event rejected: Transaction '{txn['id']}' has already been reconciled.",
            )

        dup_utr = c.execute(
            "SELECT id FROM direct_upi_transactions WHERE utr_number=? AND id!=? AND status='VERIFIED'",
            (utr, txn["id"]),
        ).fetchone()
        if dup_utr:
            log_security_event(
                "DIRECT_UPI_DUPLICATE_UTR",
                txn["user_id"],
                "BANK_RECONCILIATION",
                "REJECTED",
                f"Duplicate UTR {utr} rejected for transaction {txn['id']}",
                target_resource_id=txn["id"],
            )
            raise HTTPException(status_code=409, detail=f"Duplicate UTR Error: UTR '{utr}' has already been reconciled.")

        bk_row = c.execute("SELECT * FROM bookings WHERE id=?", (txn["booking_id"],)).fetchone()
        if not bk_row:
            raise HTTPException(status_code=404, detail="Associated booking not found for Direct UPI transaction.")
        booking_before = dict(bk_row)
        if booking_before.get("status") == "PAID":
            raise HTTPException(status_code=409, detail=f"Duplicate settlement rejected: Booking '{booking_before['id']}' is already marked PAID.")

        expected_amount = int(txn["amount_inr"])
        booking_amount = int(booking_before["amount_paid_inr"])
        if int(req.credited_amount_inr) != expected_amount or int(req.credited_amount_inr) != booking_amount:
            log_security_event(
                "DIRECT_UPI_AMOUNT_MISMATCH",
                admin_actor_id,
                "ADMIN",
                "REJECTED",
                f"Rejected altered amount Rs.{req.credited_amount_inr} for transaction {txn['id']} (expected Rs.{expected_amount})",
                target_resource_id=txn["id"],
            )
            raise HTTPException(
                status_code=400,
                detail=f"Credited amount Rs.{req.credited_amount_inr} does not match server-side pending order amount Rs.{expected_amount}.",
            )

        c.execute("""
            INSERT INTO idempotency_log (event_id, event_type, processed_at, payload_json)
            VALUES (?, 'DIRECT_UPI_RECONCILE', ?, ?)
        """, (
            event_key,
            now,
            json.dumps({
                "transaction_id": txn["id"],
                "booking_id": txn["booking_id"],
                "utr_number": utr,
                "credited_amount_inr": int(req.credited_amount_inr),
                "confirmed_by": confirmed_by,
            }),
        ))

        c.execute("""
            UPDATE direct_upi_transactions
            SET status='VERIFIED', utr_number=?, verified_by=?, bank_reference=?, admin_notes=?, verified_at=?
            WHERE id=?
        """, (utr, confirmed_by, utr, req.notes or "", now, txn["id"]))

        c.execute("""
            UPDATE bookings
            SET status='PAID', payment_mode='DIRECT_UPI', reference_number=?
            WHERE id=?
        """, (utr, txn["booking_id"]))

        updated_booking = dict(c.execute("SELECT * FROM bookings WHERE id=?", (txn["booking_id"],)).fetchone())
        settlement = _record_paid_settlement_in_tx(
            c,
            booking=updated_booking,
            transaction_id=txn["id"],
            payment_method="DIRECT_UPI",
            reference_id=utr,
            initiated_by=txn["initiated_by"],
            confirmed_by=confirmed_by,
        )

    log_security_event(
        "DIRECT_UPI_RECONCILED",
        txn["user_id"],
        "BANK_RECONCILIATION",
        "SUCCESS",
        f"Transaction {txn['id']} reconciled for booking {txn['booking_id']} with UTR {utr} (initiated_by={txn['initiated_by']}, confirmed_by={confirmed_by})",
        target_resource_id=txn["booking_id"],
    )
    try:
        await firestore_sync.sync_booking(updated_booking)
    except Exception:
        pass

    return {
        "status": "VERIFIED",
        "transaction_id": txn["id"],
        "booking_id": txn["booking_id"],
        "utr_number": utr,
        "booking_status": "PAID",
        "initiated_by": txn["initiated_by"],
        "confirmed_by": confirmed_by,
        "message": "Direct UPI payment authoritatively verified and settled.",
        "booking": updated_booking,
        "invoice": settlement["invoice"],
        "ledger_entry": settlement["ledger_entry"],
        "membership_entitlement": settlement["membership_entitlement"],
    }


class AdminDirectUpiVerifyRequest(BaseModel):
    action: str = "APPROVE"  # APPROVE or REJECT
    utr_number: Optional[str] = None
    credited_amount_inr: Optional[int] = None
    notes: Optional[str] = ""


@router.post("/direct-upi/{transaction_id}/admin-verify")
async def admin_verify_direct_upi_payment(
    transaction_id: str,
    req: AdminDirectUpiVerifyRequest,
    authorization: Optional[str] = Header(default=None),
):
    """
    Authenticated Admin Portal Direct UPI Verification & Rejection Endpoint (Fixes F1).
    - Requires a verified ADMIN or SUPERADMIN Bearer JWT.
    - Preserves the separate HMAC-signed `/direct-upi/reconcile` bank webhook contract.
    - APPROVE: validates UTR, rejects duplicate UTRs & mismatched amounts, atomically
      transitions transaction -> VERIFIED, booking -> PAID, creates invoice + financial ledger
      + membership entitlement, and records a security audit entry.
    - REJECT: transitions transaction -> REJECTED, records admin notes & audit entry,
      and preserves booking as unpaid (`PAYMENT_REJECTED`).
    """
    caller = await _require_verified_admin_jwt(authorization)
    admin_actor_id = caller.get("user_id") or caller.get("sub") or "admin"
    actor_role = (caller.get("role") or "ADMIN").upper()

    from ...core.config import normalize_environment
    if normalize_environment(settings.ENVIRONMENT) == "demo":
        raise HTTPException(status_code=403, detail="Demo Mode cannot verify or settle payments.")

    txn_id = (transaction_id or "").strip()
    action = (req.action or "APPROVE").strip().upper()
    if action not in ("APPROVE", "REJECT"):
        raise HTTPException(status_code=422, detail="action must be APPROVE or REJECT")
    if not txn_id or txn_id.upper().startswith("DEMO-"):
        raise HTTPException(status_code=400, detail="Valid production transaction_id is required.")

    now = time.time()
    notes = (req.notes or "").strip()

    with connect() as c:
        txn_row = c.execute("SELECT * FROM direct_upi_transactions WHERE id=?", (txn_id,)).fetchone()
        if not txn_row:
            raise HTTPException(status_code=404, detail="Direct UPI transaction not found.")
        txn = dict(txn_row)

        if txn["status"] == "VERIFIED":
            raise HTTPException(status_code=409, detail=f"Transaction '{txn_id}' is already VERIFIED.")

        if action == "REJECT":
            c.execute(
                """
                UPDATE direct_upi_transactions
                SET status='REJECTED', verified_by=?, admin_notes=?, verified_at=?
                WHERE id=?
                """,
                (admin_actor_id, notes or "Rejected by admin verification", now, txn_id),
            )
            c.execute(
                "UPDATE bookings SET status='PAYMENT_REJECTED' WHERE id=? AND status!='PAID'",
                (txn["booking_id"],),
            )
            updated_bk = c.execute("SELECT * FROM bookings WHERE id=?", (txn["booking_id"],)).fetchone()
            log_security_event(
                "DIRECT_UPI_ADMIN_REJECTED",
                admin_actor_id,
                actor_role,
                "SUCCESS",
                f"Admin {admin_actor_id} rejected Direct UPI transaction {txn_id}: {notes}",
                target_resource_id=txn["booking_id"],
            )
            return {
                "status": "REJECTED",
                "transaction_id": txn_id,
                "booking_id": txn["booking_id"],
                "utr_number": txn.get("utr_number") or "",
                "booking_status": dict(updated_bk)["status"] if updated_bk else "PAYMENT_REJECTED",
                "initiated_by": txn["initiated_by"],
                "confirmed_by": admin_actor_id,
                "message": "Direct UPI transaction rejected by admin.",
            }

        # APPROVE path
        utr = (req.utr_number or txn.get("utr_number") or "").strip()
        if len(utr) < 6:
            raise HTTPException(status_code=400, detail="A valid bank UTR reference (minimum 6 characters) is required for approval.")

        dup_utr = c.execute(
            "SELECT id FROM direct_upi_transactions WHERE utr_number=? AND id!=? AND status='VERIFIED'",
            (utr, txn_id),
        ).fetchone()
        if dup_utr:
            raise HTTPException(status_code=409, detail=f"Duplicate UTR Error: UTR '{utr}' has already been reconciled.")

        bk_row = c.execute("SELECT * FROM bookings WHERE id=?", (txn["booking_id"],)).fetchone()
        if not bk_row:
            raise HTTPException(status_code=404, detail="Associated booking not found.")
        booking_before = dict(bk_row)
        if booking_before.get("status") == "PAID":
            raise HTTPException(status_code=409, detail=f"Booking '{booking_before['id']}' is already PAID.")

        expected_amount = int(txn["amount_inr"])
        credited = int(req.credited_amount_inr) if req.credited_amount_inr is not None else expected_amount
        if credited != expected_amount or credited != int(booking_before["amount_paid_inr"]):
            raise HTTPException(
                status_code=400,
                detail=f"Credited amount Rs.{credited} does not match expected order amount Rs.{expected_amount}.",
            )

        event_key = f"admin_upi_verify:{txn_id}:{utr}"
        if c.execute("SELECT event_id FROM idempotency_log WHERE event_id=?", (event_key,)).fetchone():
            raise HTTPException(status_code=409, detail=f"Duplicate settlement event rejected for '{txn_id}'.")

        c.execute(
            """
            INSERT INTO idempotency_log (event_id, event_type, processed_at, payload_json)
            VALUES (?, 'DIRECT_UPI_ADMIN_VERIFY', ?, ?)
            """,
            (
                event_key,
                now,
                json.dumps({
                    "transaction_id": txn_id,
                    "booking_id": txn["booking_id"],
                    "utr_number": utr,
                    "credited_amount_inr": credited,
                    "confirmed_by": admin_actor_id,
                }),
            ),
        )
        c.execute(
            """
            UPDATE direct_upi_transactions
            SET status='VERIFIED', utr_number=?, verified_by=?, bank_reference=?, admin_notes=?, verified_at=?
            WHERE id=?
            """,
            (utr, admin_actor_id, utr, notes or "Verified via Admin Portal", now, txn_id),
        )
        c.execute(
            """
            UPDATE bookings
            SET status='PAID', payment_mode='DIRECT_UPI', reference_number=?
            WHERE id=?
            """,
            (utr, txn["booking_id"]),
        )
        updated_booking = dict(c.execute("SELECT * FROM bookings WHERE id=?", (txn["booking_id"],)).fetchone())
        settlement = _record_paid_settlement_in_tx(
            c,
            booking=updated_booking,
            transaction_id=txn_id,
            payment_method="DIRECT_UPI",
            reference_id=utr,
            initiated_by=txn["initiated_by"],
            confirmed_by=admin_actor_id,
        )

    log_security_event(
        "DIRECT_UPI_ADMIN_VERIFIED",
        admin_actor_id,
        actor_role,
        "SUCCESS",
        f"Admin {admin_actor_id} verified Direct UPI transaction {txn_id} (UTR={utr}, Rs.{credited}) for booking {txn['booking_id']}",
        target_resource_id=txn["booking_id"],
    )
    try:
        await firestore_sync.sync_booking(updated_booking)
    except Exception:
        pass

    return {
        "status": "VERIFIED",
        "transaction_id": txn_id,
        "booking_id": txn["booking_id"],
        "utr_number": utr,
        "booking_status": "PAID",
        "initiated_by": txn["initiated_by"],
        "confirmed_by": admin_actor_id,
        "message": "Direct UPI payment verified and settled by admin.",
        "booking": updated_booking,
        "invoice": settlement["invoice"],
        "ledger_entry": settlement["ledger_entry"],
        "membership_entitlement": settlement["membership_entitlement"],
    }

