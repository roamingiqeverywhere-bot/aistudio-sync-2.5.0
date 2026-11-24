package com.example.data

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.razorpay.Checkout
import com.razorpay.PaymentData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Authoritative persisted state of an active or interrupted Razorpay Checkout session.
 * All monetary fields (amountInr, amountPaise, currency, orderId, keyId) come strictly from
 * the backend's POST /api/v1/payments/create-order response — never calculated on the client.
 */
data class PendingRazorpaySession(
    val bookingId: String,
    val orderId: String,
    val amountInr: Int,
    val amountPaise: Int,
    val currency: String,
    val keyId: String,
    val mode: String,
    val referenceNumber: String = "",
    val itemTitle: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = System.currentTimeMillis() + RazorpayCheckoutManager.DEFAULT_SESSION_TIMEOUT_MS
)

/**
 * Explicit state machine for Android Razorpay Checkout lifecycle.
 * Only [VerifiedPaid] represents a server-confirmed PAID booking; SDK callbacks alone
 * NEVER transition a booking to PAID.
 */
sealed class RazorpayPaymentState {
    object Idle : RazorpayPaymentState()
    data class CreatingOrder(val bookingId: String) : RazorpayPaymentState()
    data class CheckoutLaunched(val session: PendingRazorpaySession) : RazorpayPaymentState()
    data class VerifyingWithBackend(
        val bookingId: String,
        val orderId: String,
        val paymentId: String
    ) : RazorpayPaymentState()
    data class VerifiedPaid(
        val bookingId: String,
        val orderId: String,
        val paymentId: String,
        val bookingStatus: String,
        val mode: String,
        val duplicatePrevented: Boolean = false
    ) : RazorpayPaymentState()
    data class Cancelled(
        val bookingId: String,
        val orderId: String,
        val message: String
    ) : RazorpayPaymentState()
    data class Failed(
        val bookingId: String,
        val orderId: String,
        val errorCode: Int,
        val message: String,
        val recoverable: Boolean = true
    ) : RazorpayPaymentState()
    data class Timeout(
        val bookingId: String,
        val orderId: String,
        val message: String
    ) : RazorpayPaymentState()
    data class InterruptedPendingReconciliation(
        val bookingId: String,
        val orderId: String,
        val message: String
    ) : RazorpayPaymentState()
}

/**
 * Abstraction around [com.razorpay.Checkout.open] so production runs the official Razorpay SDK
 * while unit/integration tests can deterministically exercise success, failure, cancellation,
 * timeout, duplicate submission, and interrupted Activity lifecycle scenarios.
 */
fun interface RazorpayCheckoutLauncher {
    fun launch(activity: Activity, keyId: String, options: JSONObject)
}

object RazorpayCheckoutManager {
    private const val TAG = "RazorpayCheckoutMgr"
    private const val PREFS_NAME = "roamingiq_razorpay_checkout_state"
    private const val KEY_BOOKING_ID = "pending_booking_id"
    private const val KEY_ORDER_ID = "pending_order_id"
    private const val KEY_AMOUNT_INR = "pending_amount_inr"
    private const val KEY_AMOUNT_PAISE = "pending_amount_paise"
    private const val KEY_CURRENCY = "pending_currency"
    private const val KEY_KEY_ID = "pending_key_id"
    private const val KEY_MODE = "pending_mode"
    private const val KEY_REF = "pending_ref"
    private const val KEY_TITLE = "pending_title"
    private const val KEY_CREATED_AT = "pending_created_at"
    private const val KEY_EXPIRES_AT = "pending_expires_at"

    const val DEFAULT_SESSION_TIMEOUT_MS = 5L * 60L * 1000L // 5 minutes
    const val CHECKOUT_SDK_TIMEOUT_SECONDS = 300

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _paymentState = MutableStateFlow<RazorpayPaymentState>(RazorpayPaymentState.Idle)
    val paymentState: StateFlow<RazorpayPaymentState> = _paymentState.asStateFlow()

    @Volatile
    private var activeSession: PendingRazorpaySession? = null

    @Volatile
    private var appPrefs: SharedPreferences? = null

    private val lock = Any()
    private val inFlightBookings = mutableSetOf<String>()
    private val inFlightVerifications = mutableSetOf<String>()

    /** Clock provider overridable in tests for deterministic timeout verification. */
    @Volatile
    var nowMsProvider: () -> Long = { System.currentTimeMillis() }

    /** Default official Razorpay Android SDK launcher; overridable in automated tests. */
    @Volatile
    var checkoutLauncher: RazorpayCheckoutLauncher = defaultSdkLauncher()

    private fun defaultSdkLauncher(): RazorpayCheckoutLauncher = RazorpayCheckoutLauncher { activity, keyId, options ->
        val checkout = Checkout()
        checkout.setKeyID(keyId)
        checkout.open(activity, options)
    }

    fun initialize(context: Context) {
        val appCtx = context.applicationContext
        appPrefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        try {
            Checkout.preload(appCtx)
        } catch (e: Throwable) {
            Log.w(TAG, "Razorpay Checkout preload skipped: ${e.message}")
        }
        restoreInterruptedSessionIfPresent()
    }

    fun resetForTesting() {
        synchronized(lock) {
            activeSession = null
            inFlightBookings.clear()
            inFlightVerifications.clear()
        }
        clearPersistedSession()
        checkoutLauncher = defaultSdkLauncher()
        nowMsProvider = { System.currentTimeMillis() }
        _paymentState.value = RazorpayPaymentState.Idle
    }

    fun clearUiState(bookingId: String? = null) {
        val current = _paymentState.value
        if (bookingId == null) {
            _paymentState.value = RazorpayPaymentState.Idle
            return
        }
        val matches = when (current) {
            is RazorpayPaymentState.VerifiedPaid -> current.bookingId == bookingId
            is RazorpayPaymentState.Cancelled -> current.bookingId == bookingId
            is RazorpayPaymentState.Failed -> current.bookingId == bookingId
            is RazorpayPaymentState.Timeout -> current.bookingId == bookingId
            is RazorpayPaymentState.InterruptedPendingReconciliation -> current.bookingId == bookingId
            else -> false
        }
        if (matches) {
            _paymentState.value = RazorpayPaymentState.Idle
        }
    }

    fun getPendingSession(): PendingRazorpaySession? = synchronized(lock) { activeSession }

    /**
     * Restores an in-progress checkout session persisted before Activity recreation or process death.
     * Never assumes success — marks as [Timeout] or [InterruptedPendingReconciliation] so the app
     * queries the authoritative backend booking state before allowing a retry.
     */
    fun restoreInterruptedSessionIfPresent(): PendingRazorpaySession? {
        val prefs = appPrefs ?: return null
        val bookingId = prefs.getString(KEY_BOOKING_ID, null)?.trim().orEmpty()
        val orderId = prefs.getString(KEY_ORDER_ID, null)?.trim().orEmpty()
        if (bookingId.isBlank() || orderId.isBlank()) return null

        val session = PendingRazorpaySession(
            bookingId = bookingId,
            orderId = orderId,
            amountInr = prefs.getInt(KEY_AMOUNT_INR, 0),
            amountPaise = prefs.getInt(KEY_AMOUNT_PAISE, 0),
            currency = prefs.getString(KEY_CURRENCY, "INR") ?: "INR",
            keyId = prefs.getString(KEY_KEY_ID, "") ?: "",
            mode = prefs.getString(KEY_MODE, "") ?: "",
            referenceNumber = prefs.getString(KEY_REF, "") ?: "",
            itemTitle = prefs.getString(KEY_TITLE, "") ?: "",
            createdAtMs = prefs.getLong(KEY_CREATED_AT, 0L),
            expiresAtMs = prefs.getLong(KEY_EXPIRES_AT, 0L)
        )
        synchronized(lock) {
            if (activeSession == null) {
                activeSession = session
            }
        }
        val now = nowMsProvider()
        if (session.expiresAtMs > 0L && now > session.expiresAtMs) {
            _paymentState.value = RazorpayPaymentState.Timeout(
                bookingId = session.bookingId,
                orderId = session.orderId,
                message = "Previous payment session timed out before confirmation. Refresh status from server before retrying."
            )
        } else {
            _paymentState.value = RazorpayPaymentState.InterruptedPendingReconciliation(
                bookingId = session.bookingId,
                orderId = session.orderId,
                message = "Payment screen was interrupted before confirmation. Tap 'Refresh Payment Status' to check authoritative server status."
            )
        }
        return session
    }

    /**
     * Builds the official Razorpay Checkout JSON payload strictly from server-authoritative order fields.
     * Never accepts or computes a client-side monetary amount.
     */
    fun buildCheckoutOptions(
        session: PendingRazorpaySession,
        customerName: String,
        customerEmail: String,
        customerPhone: String = ""
    ): JSONObject {
        val options = JSONObject()
        options.put("name", "RoamingIQ")
        options.put("description", session.itemTitle.ifBlank { "Travel Booking ${session.referenceNumber}" })
        options.put("order_id", session.orderId)
        options.put("currency", session.currency)
        options.put("amount", session.amountPaise)
        options.put("timeout", CHECKOUT_SDK_TIMEOUT_SECONDS)

        val retryObj = JSONObject()
        retryObj.put("enabled", false)
        retryObj.put("max_count", 0)
        options.put("retry", retryObj)

        val theme = JSONObject()
        theme.put("color", "#00D4AA")
        options.put("theme", theme)

        val prefill = JSONObject()
        if (customerName.isNotBlank()) prefill.put("name", customerName)
        if (customerEmail.isNotBlank()) prefill.put("email", customerEmail)
        if (customerPhone.isNotBlank()) prefill.put("contact", customerPhone)
        options.put("prefill", prefill)

        val notes = JSONObject()
        notes.put("booking_id", session.bookingId)
        if (session.referenceNumber.isNotBlank()) notes.put("reference_number", session.referenceNumber)
        options.put("notes", notes)

        return options
    }

    /**
     * Step 1 & 2 of Razorpay Checkout:
     * 1. Prevents duplicate order creation for the same booking while an order/checkout is active.
     * 2. Calls authoritative backend POST /api/v1/payments/create-order (sending booking_id only).
     * 3. Validates server order_id, currency (INR), positive amount_paise, and valid Razorpay key_id.
     * 4. Persists session for crash/interruption recovery and launches official Razorpay Checkout SDK.
     */
    suspend fun startCheckout(
        activity: Activity,
        booking: BookingRecord,
        customerName: String = RoamingRepository.currentSessionUser?.displayName.orEmpty(),
        customerEmail: String = RoamingRepository.currentSessionUser?.email.orEmpty(),
        customerPhone: String = ""
    ): Result<PendingRazorpaySession> {
        val bookingId = booking.bookingId.trim()
        if (bookingId.isBlank()) {
            return Result.failure(IllegalArgumentException("Invalid booking ID for payment."))
        }

        val now = nowMsProvider()
        synchronized(lock) {
            if (bookingId in inFlightBookings) {
                return Result.failure(
                    IllegalStateException("Payment order creation or verification is already in progress for this booking.")
                )
            }
            val existing = activeSession
            if (existing != null && existing.bookingId == bookingId && now < existing.expiresAtMs) {
                return Result.failure(
                    IllegalStateException("A Razorpay checkout session (${existing.orderId}) is already active. Complete or refresh status before starting another.")
                )
            }
            inFlightBookings.add(bookingId)
        }

        _paymentState.value = RazorpayPaymentState.CreatingOrder(bookingId)

        return try {
            val orderResult = RoamingRepository.createRazorpayOrderWithBackend(bookingId)
            val orderResp = orderResult.getOrElse { err ->
                _paymentState.value = RazorpayPaymentState.Failed(
                    bookingId = bookingId,
                    orderId = "",
                    errorCode = -1,
                    message = err.message ?: "Unable to create Razorpay order."
                )
                return Result.failure(err)
            }

            val keyId = orderResp.key_id.trim()
            if (keyId.isBlank() || (!keyId.startsWith("rzp_test_") && !keyId.startsWith("rzp_live_"))) {
                val msg = if (orderResp.mode.equals("TEST_SIMULATION", ignoreCase = true)) {
                    "Razorpay test credentials are not configured on the backend server. Configure RAZORPAY_KEY_ID/RAZORPAY_KEY_SECRET in staging or use Direct UPI."
                } else {
                    "Payment gateway key is unavailable from the server. Please use Direct UPI or retry later."
                }
                _paymentState.value = RazorpayPaymentState.Failed(
                    bookingId = bookingId,
                    orderId = orderResp.order_id,
                    errorCode = -2,
                    message = msg
                )
                return Result.failure(IllegalStateException(msg))
            }

            val createdAt = nowMsProvider()
            val session = PendingRazorpaySession(
                bookingId = bookingId,
                orderId = orderResp.order_id.trim(),
                amountInr = orderResp.amount_inr,
                amountPaise = orderResp.amount_paise,
                currency = orderResp.currency.trim().uppercase(),
                keyId = keyId,
                mode = orderResp.mode.trim().uppercase(),
                referenceNumber = booking.referenceNumber,
                itemTitle = booking.itemTitle,
                createdAtMs = createdAt,
                expiresAtMs = createdAt + DEFAULT_SESSION_TIMEOUT_MS
            )

            synchronized(lock) {
                activeSession = session
            }
            persistSession(session)

            val options = buildCheckoutOptions(
                session = session,
                customerName = customerName.ifBlank { booking.guestName },
                customerEmail = customerEmail,
                customerPhone = customerPhone
            )

            _paymentState.value = RazorpayPaymentState.CheckoutLaunched(session)
            checkoutLauncher.launch(activity, session.keyId, options)
            Result.success(session)
        } catch (t: Throwable) {
            clearActiveSession()
            val msg = t.message ?: "Unable to launch Razorpay Checkout."
            _paymentState.value = RazorpayPaymentState.Failed(
                bookingId = bookingId,
                orderId = "",
                errorCode = -3,
                message = msg
            )
            Result.failure(Exception(msg, t))
        } finally {
            synchronized(lock) {
                inFlightBookings.remove(bookingId)
            }
        }
    }

    /**
     * Activity callback entry point from [com.razorpay.PaymentResultWithDataListener.onPaymentSuccess].
     * Delegates to asynchronous backend verification; NEVER marks booking PAID on the client.
     */
    fun onActivityPaymentSuccess(razorpayPaymentId: String?, paymentData: PaymentData?) {
        val paymentId = (paymentData?.paymentId ?: razorpayPaymentId).orEmpty().trim()
        val orderId = paymentData?.orderId.orEmpty().trim()
        val signature = paymentData?.signature.orEmpty().trim()
        managerScope.launch {
            verifyCheckoutCallback(
                razorpayPaymentId = paymentId,
                razorpayOrderId = orderId,
                razorpaySignature = signature
            )
        }
    }

    /**
     * Activity callback entry point from [com.razorpay.PaymentResultWithDataListener.onPaymentError].
     * Guarantees failed/cancelled/timed-out checkouts NEVER mark the booking PAID and refreshes
     * authoritative booking status from the backend.
     */
    fun onActivityPaymentError(errorCode: Int, response: String?, paymentData: PaymentData?) {
        managerScope.launch {
            handleCheckoutFailure(
                errorCode = errorCode,
                rawResponse = response,
                orderIdOverride = paymentData?.orderId
            )
        }
    }

    /**
     * Step 3 of Razorpay Checkout: sends payment identifiers + HMAC signature returned by SDK
     * to authoritative backend POST /api/v1/payments/verify and refreshes booking state from server.
     */
    suspend fun verifyCheckoutCallback(
        razorpayPaymentId: String,
        razorpayOrderId: String,
        razorpaySignature: String
    ): Result<BackendRazorpayVerifyResponse> {
        val session = synchronized(lock) { activeSession }
            ?: restoreInterruptedSessionIfPresent()
            ?: return Result.failure(
                IllegalStateException("No active Razorpay checkout session found to verify.")
            )

        val cleanPaymentId = razorpayPaymentId.trim()
        val cleanOrderId = razorpayOrderId.trim().ifBlank { session.orderId }
        val cleanSignature = razorpaySignature.trim()

        if (cleanOrderId != session.orderId) {
            clearActiveSession()
            val msg = "Order ID mismatch between checkout session and gateway callback."
            _paymentState.value = RazorpayPaymentState.Failed(
                bookingId = session.bookingId,
                orderId = session.orderId,
                errorCode = -4,
                message = msg
            )
            return Result.failure(IllegalArgumentException(msg))
        }

        if (cleanPaymentId.isBlank() || cleanSignature.isBlank()) {
            clearActiveSession()
            val msg = "Incomplete payment verification payload from gateway callback."
            _paymentState.value = RazorpayPaymentState.Failed(
                bookingId = session.bookingId,
                orderId = session.orderId,
                errorCode = -5,
                message = msg
            )
            return Result.failure(IllegalArgumentException(msg))
        }

        val dedupeKey = "${session.bookingId}|$cleanOrderId|$cleanPaymentId"
        synchronized(lock) {
            if (dedupeKey in inFlightVerifications) {
                return Result.failure(
                    IllegalStateException("Payment verification is already in progress for $cleanPaymentId.")
                )
            }
            inFlightVerifications.add(dedupeKey)
        }

        _paymentState.value = RazorpayPaymentState.VerifyingWithBackend(
            bookingId = session.bookingId,
            orderId = cleanOrderId,
            paymentId = cleanPaymentId
        )

        return try {
            val verifyResult = RoamingRepository.verifyRazorpayPaymentWithBackend(
                bookingId = session.bookingId,
                orderId = cleanOrderId,
                paymentId = cleanPaymentId,
                signature = cleanSignature
            )

            verifyResult.onSuccess { resp ->
                clearActiveSession()
                val authoritativeStatus = resp.booking_status.trim().uppercase()
                if (resp.status.equals("success", ignoreCase = true) && authoritativeStatus in setOf("PAID", "CONFIRMED")) {
                    // Refresh full booking list from authoritative backend
                    runCatching { RoamingRepository.fetchBookingsFromBackend() }
                    if (resp.category.equals("MEMBERSHIP", ignoreCase = true)) {
                        runCatching { RoamingRepository.fetchMyMembershipsFromBackend() }
                    }
                    _paymentState.value = RazorpayPaymentState.VerifiedPaid(
                        bookingId = session.bookingId,
                        orderId = cleanOrderId,
                        paymentId = cleanPaymentId,
                        bookingStatus = authoritativeStatus,
                        mode = resp.mode,
                        duplicatePrevented = resp.duplicate_prevented
                    )
                } else {
                    val msg = "Backend did not confirm payment settlement (status=${resp.booking_status})."
                    _paymentState.value = RazorpayPaymentState.Failed(
                        bookingId = session.bookingId,
                        orderId = cleanOrderId,
                        errorCode = -6,
                        message = msg
                    )
                }
            }.onFailure { err ->
                // Verification rejected (invalid signature, amount mismatch, reused payment ID, cancelled booking, or network error).
                // NEVER mark booking PAID locally. Refresh authoritative server status.
                clearActiveSession()
                runCatching { RoamingRepository.fetchBookingsFromBackend() }
                _paymentState.value = RazorpayPaymentState.Failed(
                    bookingId = session.bookingId,
                    orderId = cleanOrderId,
                    errorCode = -7,
                    message = err.message ?: "Payment verification failed on server."
                )
            }

            verifyResult
        } finally {
            synchronized(lock) {
                inFlightVerifications.remove(dedupeKey)
            }
        }
    }

    /**
     * Handles SDK cancellation, network errors, timeouts, and gateway rejections.
     * Always preserves unpaid booking status and clears the pending session cleanly.
     */
    suspend fun handleCheckoutFailure(
        errorCode: Int,
        rawResponse: String?,
        orderIdOverride: String? = null
    ) {
        val session = synchronized(lock) { activeSession } ?: restoreInterruptedSessionIfPresent()
        val bookingId = session?.bookingId.orEmpty()
        val orderId = orderIdOverride?.trim()?.takeIf { it.isNotBlank() } ?: session?.orderId.orEmpty()
        val parsedMsg = extractFriendlyErrorMessage(errorCode, rawResponse)
        val isTimeout = rawResponse.orEmpty().contains("timeout", ignoreCase = true) ||
            rawResponse.orEmpty().contains("timed out", ignoreCase = true)

        clearActiveSession()
        // Refresh from backend in case webhook settled asynchronously, without ever forcing PAID locally
        runCatching { RoamingRepository.fetchBookingsFromBackend() }

        _paymentState.value = when {
            errorCode == Checkout.PAYMENT_CANCELED -> RazorpayPaymentState.Cancelled(
                bookingId = bookingId,
                orderId = orderId,
                message = "Payment cancelled before completion. Your booking has not been charged."
            )
            isTimeout -> RazorpayPaymentState.Timeout(
                bookingId = bookingId,
                orderId = orderId,
                message = "Payment timed out before completion. Refresh status or retry safely."
            )
            else -> RazorpayPaymentState.Failed(
                bookingId = bookingId,
                orderId = orderId,
                errorCode = errorCode,
                message = parsedMsg
            )
        }
    }

    /**
     * Handles interrupted Activity lifecycle or checkout timeout by querying the authoritative
     * backend booking list. Only reports [VerifiedPaid] if the backend itself shows PAID/CONFIRMED.
     */
    suspend fun reconcileInterruptedOrTimedOutCheckout(bookingId: String): Result<String> {
        val cleanBookingId = bookingId.trim()
        val session = synchronized(lock) { activeSession } ?: restoreInterruptedSessionIfPresent()
        val orderId = if (session?.bookingId == cleanBookingId) session.orderId else ""

        val fetchRes = RoamingRepository.fetchBookingsFromBackend()
        if (fetchRes.isFailure) {
            return Result.failure(fetchRes.exceptionOrNull() ?: Exception("Unable to refresh booking status from server."))
        }

        val authoritativeBooking = fetchRes.getOrNull()?.find { it.bookingId == cleanBookingId }
            ?: RoamingRepository.bookings.find { it.bookingId == cleanBookingId }
        val status = authoritativeBooking?.status?.trim()?.uppercase().orEmpty()

        return when {
            status in setOf("PAID", "CONFIRMED") -> {
                clearActiveSession()
                _paymentState.value = RazorpayPaymentState.VerifiedPaid(
                    bookingId = cleanBookingId,
                    orderId = orderId,
                    paymentId = authoritativeBooking?.referenceNumber.orEmpty(),
                    bookingStatus = status,
                    mode = "SERVER_RECONCILED",
                    duplicatePrevented = false
                )
                Result.success(status)
            }
            session != null && session.bookingId == cleanBookingId && nowMsProvider() > session.expiresAtMs -> {
                clearActiveSession()
                _paymentState.value = RazorpayPaymentState.Timeout(
                    bookingId = cleanBookingId,
                    orderId = orderId,
                    message = "Checkout timed out and backend confirms booking is still '${status.ifBlank { "UNPAID" }}'. You may safely retry."
                )
                Result.success(status.ifBlank { "UNPAID" })
            }
            else -> {
                clearActiveSession()
                _paymentState.value = RazorpayPaymentState.Cancelled(
                    bookingId = cleanBookingId,
                    orderId = orderId,
                    message = "Server confirms booking status is '${status.ifBlank { "UNPAID" }}'. Payment was not completed; you may safely retry."
                )
                Result.success(status.ifBlank { "UNPAID" })
            }
        }
    }

    private fun extractFriendlyErrorMessage(errorCode: Int, rawResponse: String?): String {
        val cleaned = rawResponse.orEmpty().trim()
        if (cleaned.startsWith("{")) {
            try {
                val root = JSONObject(cleaned)
                val errObj = root.optJSONObject("error")
                val desc = errObj?.optString("description")?.takeIf { it.isNotBlank() }
                    ?: root.optString("description").takeIf { it.isNotBlank() }
                if (!desc.isNullOrBlank()) return desc
            } catch (_: Exception) {
                // Fall back to safe generic messages below
            }
        }
        return when (errorCode) {
            Checkout.NETWORK_ERROR -> "Network error during payment. Check your connection and refresh booking status before retrying."
            Checkout.INVALID_OPTIONS -> "Payment configuration error. Please retry or use Direct UPI."
            Checkout.TLS_ERROR -> "Secure TLS connection to payment gateway failed on this device."
            Checkout.PAYMENT_CANCELED -> "Payment was cancelled."
            else -> cleaned.ifBlank { "Payment failed at gateway (code $errorCode). Booking remains unpaid." }
        }
    }

    private fun persistSession(session: PendingRazorpaySession) {
        val prefs = appPrefs ?: return
        prefs.edit()
            .putString(KEY_BOOKING_ID, session.bookingId)
            .putString(KEY_ORDER_ID, session.orderId)
            .putInt(KEY_AMOUNT_INR, session.amountInr)
            .putInt(KEY_AMOUNT_PAISE, session.amountPaise)
            .putString(KEY_CURRENCY, session.currency)
            .putString(KEY_KEY_ID, session.keyId)
            .putString(KEY_MODE, session.mode)
            .putString(KEY_REF, session.referenceNumber)
            .putString(KEY_TITLE, session.itemTitle)
            .putLong(KEY_CREATED_AT, session.createdAtMs)
            .putLong(KEY_EXPIRES_AT, session.expiresAtMs)
            .apply()
    }

    private fun clearActiveSession() {
        synchronized(lock) {
            activeSession = null
        }
        clearPersistedSession()
    }

    private fun clearPersistedSession() {
        appPrefs?.edit()?.clear()?.apply()
    }
}
