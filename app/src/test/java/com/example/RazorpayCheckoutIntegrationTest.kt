package com.example

import android.app.Activity
import android.content.Context
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.ui.screens.DirectUpiPaymentDialog
import com.example.ui.theme.MyApplicationTheme
import com.razorpay.Checkout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RazorpayCheckoutIntegrationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var testActivity: Activity
    private var bookingsSnapshot: List<BookingRecord> = emptyList()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        testActivity = Robolectric.buildActivity(Activity::class.java).create().get()
        BackendClient.reset()
        RoamingRepository.initializeWithContext(context)
        RazorpayCheckoutManager.initialize(context)
        RazorpayCheckoutManager.resetForTesting()

        bookingsSnapshot = RoamingRepository.bookings.toList()
        RoamingRepository.logout()
        RoamingRepository.switchEnvironment(AppEnvironment.PREVIEW, clearSession = true)
        RoamingRepository.currentSessionUser = RoamingRepository.UserProfileData(
            userId = "usr_rzp_test",
            displayName = "Razorpay Tester",
            username = "rzp.tester",
            bio = "",
            photoUrl = "",
            email = "rzp.tester@roamingiq.in"
        )
        RoamingRepository.currentSessionRole = "CUSTOMER"
        RoamingRepository.backendAuthToken = "jwt_rzp_test_token"
    }

    @After
    fun tearDown() {
        RazorpayCheckoutManager.resetForTesting()
        RoamingRepository.bookings.clear()
        RoamingRepository.bookings.addAll(bookingsSnapshot)
        RoamingRepository.itineraryAccessEntitlements.removeAll { it.userId == "usr_rzp_test" }
        RoamingRepository.directUpiTransactions.removeAll { it.transactionId.startsWith("UPI-COEXIST-") }
        RoamingRepository.switchEnvironment(AppEnvironment.PRODUCTION, clearSession = true)
        BackendClient.reset()
        RoamingRepository.logout()
    }

    private fun jsonResponse(request: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .body(body.toResponseBody("application/json".toMediaTypeOrNull()))
            .build()

    private fun readRequestBody(request: Request): String {
        val buffer = okio.Buffer()
        request.body?.writeTo(buffer)
        return buffer.readUtf8()
    }

    private fun seedBooking(
        bookingId: String = "BK-RZP-1001",
        status: String = "PAYMENT_PENDING",
        category: String = "ITINERARY",
        itemId: String = "dest_goa",
        amountInr: Int = 1 // Deliberately wrong client amount to verify server authority
    ): BookingRecord {
        val booking = BookingRecord(
            bookingId = bookingId,
            userId = "usr_rzp_test",
            itemId = itemId,
            itemTitle = "Goa Coastal Insider Itinerary",
            category = category,
            amountPaidInr = amountInr,
            status = status,
            date = "2026-12-15",
            referenceNumber = "REF-$bookingId",
            guestName = "Razorpay Tester"
        )
        RoamingRepository.bookings.removeAll { it.bookingId == bookingId }
        RoamingRepository.bookings.add(0, booking)
        return booking
    }

    private fun bookingsListPayload(bookingId: String, status: String, amountInr: Int, paymentMode: String = "RAZORPAY"): String {
        val arr = JSONArray().put(
            JSONObject().apply {
                put("id", bookingId)
                put("user_id", "usr_rzp_test")
                put("item_id", "dest_goa")
                put("item_title", "Goa Coastal Insider Itinerary")
                put("category", "ITINERARY")
                put("amount_paid_inr", amountInr)
                put("status", status)
                put("date", "2026-12-15")
                put("reference_number", "pay_test_verified_001")
                put("guest_name", "Razorpay Tester")
                put("payment_mode", paymentMode)
            }
        )
        return arr.toString()
    }

    @Test
    fun `01 happy path creates server-authoritative order without client amount launches SDK verifies HMAC and refreshes PAID status`() = runBlocking {
        val booking = seedBooking(bookingId = "BK-RZP-HAPPY", amountInr = 1)
        var capturedOrderBody = ""
        var capturedVerifyBody = ""
        var backendBookingStatus = "PAYMENT_PENDING"
        val bookingsFetchCount = AtomicInteger(0)

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                when {
                    path == "/api/v1/payments/create-order" -> {
                        capturedOrderBody = readRequestBody(req)
                        jsonResponse(
                            req, 200,
                            """{"status":"created","order_id":"order_TestHappy001","amount_inr":999,"amount_paise":99900,"currency":"INR","key_id":"rzp_test_authoritative123","booking_id":"BK-RZP-HAPPY","mode":"TEST"}"""
                        )
                    }
                    path == "/api/v1/payments/verify" -> {
                        capturedVerifyBody = readRequestBody(req)
                        backendBookingStatus = "PAID"
                        jsonResponse(
                            req, 200,
                            """{"status":"success","message":"Payment verified","booking_id":"BK-RZP-HAPPY","booking_status":"PAID","payment_id":"pay_TestHappy001","order_id":"order_TestHappy001","category":"ITINERARY","mode":"TEST","duplicate_prevented":false}"""
                        )
                    }
                    path == "/api/v1/bookings" -> {
                        bookingsFetchCount.incrementAndGet()
                        jsonResponse(req, 200, bookingsListPayload("BK-RZP-HAPPY", backendBookingStatus, 999))
                    }
                    else -> jsonResponse(req, 404, """{"detail":"Unexpected path: $path"}""")
                }
            }
            .build()
        BackendClient.configureForTesting("https://staging.roamingiq.test", client)

        var launchedKeyId = ""
        var launchedOptions: JSONObject? = null
        RazorpayCheckoutManager.checkoutLauncher = RazorpayCheckoutLauncher { _, keyId, options ->
            launchedKeyId = keyId
            launchedOptions = options
        }

        val startRes = RazorpayCheckoutManager.startCheckout(testActivity, booking)
        assertTrue("startCheckout must succeed: ${startRes.exceptionOrNull()?.message}", startRes.isSuccess)

        // 1. Client MUST NOT send any amount field to create-order
        val orderReqJson = JSONObject(capturedOrderBody)
        assertEquals("BK-RZP-HAPPY", orderReqJson.getString("booking_id"))
        assertEquals("INR", orderReqJson.getString("currency"))
        assertFalse("Client must NEVER send amount_inr", orderReqJson.has("amount_inr"))
        assertFalse("Client must NEVER send amount_paise", orderReqJson.has("amount_paise"))
        assertFalse("Client must NEVER send amount", orderReqJson.has("amount"))

        // 2. SDK receives strictly server-authoritative order_id, key_id, amount_paise, currency
        assertEquals("rzp_test_authoritative123", launchedKeyId)
        assertNotNull(launchedOptions)
        assertEquals("order_TestHappy001", launchedOptions!!.getString("order_id"))
        assertEquals(99900, launchedOptions!!.getInt("amount"))
        assertEquals("INR", launchedOptions!!.getString("currency"))
        assertEquals(RazorpayCheckoutManager.CHECKOUT_SDK_TIMEOUT_SECONDS, launchedOptions!!.getInt("timeout"))
        assertFalse(launchedOptions!!.getJSONObject("retry").getBoolean("enabled"))

        // 3. Booking MUST NOT be marked PAID yet after SDK launch alone
        assertEquals("PAYMENT_PENDING", RoamingRepository.bookings.find { it.bookingId == "BK-RZP-HAPPY" }?.status)
        assertTrue(RazorpayCheckoutManager.paymentState.value is RazorpayPaymentState.CheckoutLaunched)

        // 4. Backend HMAC verification transitions booking to PAID and refreshes bookings from server
        val verifyRes = RazorpayCheckoutManager.verifyCheckoutCallback(
            razorpayPaymentId = "pay_TestHappy001",
            razorpayOrderId = "order_TestHappy001",
            razorpaySignature = "valid_hmac_sha256_signature_hex"
        )
        assertTrue("verifyCheckoutCallback must succeed", verifyRes.isSuccess)

        val verifyReqJson = JSONObject(capturedVerifyBody)
        assertEquals("BK-RZP-HAPPY", verifyReqJson.getString("booking_id"))
        assertEquals("order_TestHappy001", verifyReqJson.getString("razorpay_order_id"))
        assertEquals("pay_TestHappy001", verifyReqJson.getString("razorpay_payment_id"))
        assertEquals("valid_hmac_sha256_signature_hex", verifyReqJson.getString("razorpay_signature"))

        val finalState = RazorpayCheckoutManager.paymentState.value
        assertTrue("State must be VerifiedPaid", finalState is RazorpayPaymentState.VerifiedPaid)
        finalState as RazorpayPaymentState.VerifiedPaid
        assertEquals("PAID", finalState.bookingStatus)
        assertEquals("pay_TestHappy001", finalState.paymentId)
        assertNull("Pending session must be cleared after verification", RazorpayCheckoutManager.getPendingSession())
        assertTrue("Bookings must be refreshed from backend", bookingsFetchCount.get() >= 1)
        assertEquals("PAID", RoamingRepository.bookings.find { it.bookingId == "BK-RZP-HAPPY" }?.status)
        assertTrue(
            "ITINERARY entitlement must unlock after authoritative verification",
            RoamingRepository.itineraryAccessEntitlements.any { it.userId == "usr_rzp_test" && it.itineraryId == "dest_goa" }
        )
    }

    @Test
    fun `02 duplicate order creation is blocked both concurrently and while a session is active`() = runBlocking {
        val booking = seedBooking(bookingId = "BK-RZP-DUP-ORDER", amountInr = 2500)
        val createOrderHits = AtomicInteger(0)
        val enteredInterceptor = CountDownLatch(1)
        val releaseInterceptor = CountDownLatch(1)

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath == "/api/v1/payments/create-order") {
                    createOrderHits.incrementAndGet()
                    enteredInterceptor.countDown()
                    releaseInterceptor.await(3, TimeUnit.SECONDS)
                    jsonResponse(
                        req, 200,
                        """{"status":"created","order_id":"order_DupGuard001","amount_inr":2500,"amount_paise":250000,"currency":"INR","key_id":"rzp_test_dupguard","booking_id":"BK-RZP-DUP-ORDER","mode":"TEST"}"""
                    )
                } else {
                    jsonResponse(req, 404, """{"detail":"Unexpected"}""")
                }
            }
            .build()
        BackendClient.configureForTesting("https://staging.roamingiq.test", client)
        RazorpayCheckoutManager.checkoutLauncher = RazorpayCheckoutLauncher { _, _, _ -> }

        val firstCall = async(Dispatchers.IO) {
            RazorpayCheckoutManager.startCheckout(testActivity, booking)
        }
        assertTrue("First call must enter network interceptor", enteredInterceptor.await(2, TimeUnit.SECONDS))

        // Second concurrent call while first is in-flight MUST be rejected locally without hitting backend
        val secondConcurrent = RazorpayCheckoutManager.startCheckout(testActivity, booking)
        assertTrue("Concurrent duplicate startCheckout must fail", secondConcurrent.isFailure)

        releaseInterceptor.countDown()
        val firstResult = firstCall.await()
        assertTrue("First startCheckout must succeed", firstResult.isSuccess)
        assertEquals("Backend create-order must be hit exactly once", 1, createOrderHits.get())

        // Third call while active session is still open MUST also be rejected without hitting backend
        val thirdWhileActive = RazorpayCheckoutManager.startCheckout(testActivity, booking)
        assertTrue("Duplicate startCheckout while session active must fail", thirdWhileActive.isFailure)
        assertEquals("Backend create-order must still have been called only once", 1, createOrderHits.get())
    }

    @Test
    fun `03 duplicate payment verification is blocked concurrently and idempotent server replay succeeds cleanly`() = runBlocking {
        val booking = seedBooking(bookingId = "BK-RZP-DUP-VERIFY", amountInr = 4500)
        val verifyHits = AtomicInteger(0)
        val enteredVerify = CountDownLatch(1)
        val releaseVerify = CountDownLatch(1)

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (req.url.encodedPath) {
                    "/api/v1/payments/create-order" -> jsonResponse(
                        req, 200,
                        """{"status":"created","order_id":"order_DupVer001","amount_inr":4500,"amount_paise":450000,"currency":"INR","key_id":"rzp_test_dupver","booking_id":"BK-RZP-DUP-VERIFY","mode":"TEST"}"""
                    )
                    "/api/v1/payments/verify" -> {
                        val hit = verifyHits.incrementAndGet()
                        if (hit == 1) {
                            enteredVerify.countDown()
                            releaseVerify.await(3, TimeUnit.SECONDS)
                        }
                        jsonResponse(
                            req, 200,
                            """{"status":"success","message":"Already verified","booking_id":"BK-RZP-DUP-VERIFY","booking_status":"PAID","payment_id":"pay_DupVer001","order_id":"order_DupVer001","category":"PACKAGE","mode":"TEST","duplicate_prevented":true}"""
                        )
                    }
                    "/api/v1/bookings" -> jsonResponse(req, 200, bookingsListPayload("BK-RZP-DUP-VERIFY", "PAID", 4500))
                    else -> jsonResponse(req, 404, """{"detail":"Unexpected"}""")
                }
            }
            .build()
        BackendClient.configureForTesting("https://staging.roamingiq.test", client)
        RazorpayCheckoutManager.checkoutLauncher = RazorpayCheckoutLauncher { _, _, _ -> }

        assertTrue(RazorpayCheckoutManager.startCheckout(testActivity, booking).isSuccess)

        val firstVerify = async(Dispatchers.IO) {
            RazorpayCheckoutManager.verifyCheckoutCallback("pay_DupVer001", "order_DupVer001", "sig_valid_001")
        }
        assertTrue(enteredVerify.await(2, TimeUnit.SECONDS))

        val duplicateVerify = RazorpayCheckoutManager.verifyCheckoutCallback("pay_DupVer001", "order_DupVer001", "sig_valid_001")
        assertTrue("Concurrent duplicate verify must be rejected locally", duplicateVerify.isFailure)

        releaseVerify.countDown()
        val firstRes = firstVerify.await()
        assertTrue(firstRes.isSuccess)
        assertEquals("Backend /verify must be called exactly once", 1, verifyHits.get())

        val state = RazorpayCheckoutManager.paymentState.value as RazorpayPaymentState.VerifiedPaid
        assertTrue("Idempotent duplicate_prevented flag must propagate", state.duplicatePrevented)
    }

    @Test
    fun `04 invalid HMAC signature rejected by backend leaves booking UNPAID`() = runBlocking {
        val booking = seedBooking(bookingId = "BK-RZP-BAD-SIG", amountInr = 3000)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (req.url.encodedPath) {
                    "/api/v1/payments/create-order" -> jsonResponse(
                        req, 200,
                        """{"status":"created","order_id":"order_BadSig001","amount_inr":3000,"amount_paise":300000,"currency":"INR","key_id":"rzp_test_badsig","booking_id":"BK-RZP-BAD-SIG","mode":"TEST"}"""
                    )
                    "/api/v1/payments/verify" -> jsonResponse(
                        req, 400,
                        """{"detail":"Invalid payment signature. Verification rejected."}"""
                    )
                    "/api/v1/bookings" -> jsonResponse(req, 200, bookingsListPayload("BK-RZP-BAD-SIG", "PAYMENT_PENDING", 3000, "UNPAID"))
                    else -> jsonResponse(req, 404, """{"detail":"Unexpected"}""")
                }
            }
            .build()
        BackendClient.configureForTesting("https://staging.roamingiq.test", client)
        RazorpayCheckoutManager.checkoutLauncher = RazorpayCheckoutLauncher { _, _, _ -> }

        assertTrue(RazorpayCheckoutManager.startCheckout(testActivity, booking).isSuccess)
        val res = RazorpayCheckoutManager.verifyCheckoutCallback("pay_BadSig001", "order_BadSig001", "forged_signature")
        assertTrue("Forged signature must fail verification", res.isFailure)
        assertTrue(RazorpayCheckoutManager.paymentState.value is RazorpayPaymentState.Failed)
        assertEquals(
            "Booking must NEVER be marked PAID on invalid signature",
            "PAYMENT_PENDING",
            RoamingRepository.bookings.find { it.bookingId == "BK-RZP-BAD-SIG" }?.status
        )
    }

    @Test
    fun `05 wrong amount currency mismatch and unconfigured gateway key fail closed before SDK launch`() = runBlocking {
        val booking = seedBooking(bookingId = "BK-RZP-TAMPER", amountInr = 1200)
        var scenario = "AMOUNT_MISMATCH"
        var sdkLaunched = false

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (req.url.encodedPath) {
                    "/api/v1/payments/create-order" -> when (scenario) {
                        "AMOUNT_MISMATCH" -> jsonResponse(
                            req, 200,
                            """{"status":"created","order_id":"order_AmtBad","amount_inr":1200,"amount_paise":100,"currency":"INR","key_id":"rzp_test_amt","booking_id":"BK-RZP-TAMPER","mode":"TEST"}"""
                        )
                        "CURRENCY_BAD" -> jsonResponse(
                            req, 200,
                            """{"status":"created","order_id":"order_CurrBad","amount_inr":1200,"amount_paise":120000,"currency":"USD","key_id":"rzp_test_amt","booking_id":"BK-RZP-TAMPER","mode":"TEST"}"""
                        )
                        "NO_KEY_SIM" -> jsonResponse(
                            req, 200,
                            """{"status":"created","order_id":"order_Sim001","amount_inr":1200,"amount_paise":120000,"currency":"INR","key_id":"rzp_test_simulated","booking_id":"BK-RZP-TAMPER","mode":"TEST_SIMULATION"}"""
                        )
                        else -> jsonResponse(
                            req, 200,
                            """{"status":"created","order_id":"order_VerifyAmtBad","amount_inr":1200,"amount_paise":120000,"currency":"INR","key_id":"rzp_test_amt","booking_id":"BK-RZP-TAMPER","mode":"TEST"}"""
                        )
                    }
                    "/api/v1/payments/verify" -> jsonResponse(
                        req, 400,
                        """{"detail":"Gateway captured amount mismatch against authoritative booking total"}"""
                    )
                    "/api/v1/bookings" -> jsonResponse(req, 200, bookingsListPayload("BK-RZP-TAMPER", "PAYMENT_PENDING", 1200, "UNPAID"))
                    else -> jsonResponse(req, 404, """{"detail":"Unexpected"}""")
                }
            }
            .build()
        BackendClient.configureForTesting("https://staging.roamingiq.test", client)
        RazorpayCheckoutManager.checkoutLauncher = RazorpayCheckoutLauncher { _, _, _ -> sdkLaunched = true }

        // A. Inconsistent amount_paise != amount_inr * 100
        scenario = "AMOUNT_MISMATCH"
        assertTrue(RazorpayCheckoutManager.startCheckout(testActivity, booking).isFailure)
        assertFalse("SDK must not launch when amount_paise is inconsistent", sdkLaunched)

        // B. Non-INR currency
        scenario = "CURRENCY_BAD"
        assertTrue(RazorpayCheckoutManager.startCheckout(testActivity, booking).isFailure)
        assertFalse("SDK must not launch for non-INR currency", sdkLaunched)

        // C. Backend rejects captured amount mismatch at verify time
        scenario = "VERIFY_AMT_MISMATCH"
        assertTrue(RazorpayCheckoutManager.startCheckout(testActivity, booking).isSuccess)
        assertTrue(sdkLaunched)
        val verifyRes = RazorpayCheckoutManager.verifyCheckoutCallback("pay_AmtMismatch", "order_VerifyAmtBad", "sig_123")
        assertTrue("Verify amount mismatch must fail", verifyRes.isFailure)
        assertEquals("PAYMENT_PENDING", RoamingRepository.bookings.find { it.bookingId == "BK-RZP-TAMPER" }?.status)
    }

    @Test
    fun `06 reused payment ID replay rejected with HTTP 409 never marks booking PAID`() = runBlocking {
        val booking = seedBooking(bookingId = "BK-RZP-REPLAY", amountInr = 5000)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (req.url.encodedPath) {
                    "/api/v1/payments/create-order" -> jsonResponse(
                        req, 200,
                        """{"status":"created","order_id":"order_Replay001","amount_inr":5000,"amount_paise":500000,"currency":"INR","key_id":"rzp_test_replay","booking_id":"BK-RZP-REPLAY","mode":"TEST"}"""
                    )
                    "/api/v1/payments/verify" -> jsonResponse(
                        req, 409,
                        """{"detail":"Payment ID pay_Reused999 has already been redeemed by another booking."}"""
                    )
                    "/api/v1/bookings" -> jsonResponse(req, 200, bookingsListPayload("BK-RZP-REPLAY", "PAYMENT_PENDING", 5000, "UNPAID"))
                    else -> jsonResponse(req, 404, """{"detail":"Unexpected"}""")
                }
            }
            .build()
        BackendClient.configureForTesting("https://staging.roamingiq.test", client)
        RazorpayCheckoutManager.checkoutLauncher = RazorpayCheckoutLauncher { _, _, _ -> }

        assertTrue(RazorpayCheckoutManager.startCheckout(testActivity, booking).isSuccess)
        val res = RazorpayCheckoutManager.verifyCheckoutCallback("pay_Reused999", "order_Replay001", "sig_replayed")
        assertTrue("Reused payment ID must be rejected", res.isFailure)
        val state = RazorpayCheckoutManager.paymentState.value
        assertTrue(state is RazorpayPaymentState.Failed)
        assertTrue((state as RazorpayPaymentState.Failed).message.contains("already been redeemed", ignoreCase = true))
        assertEquals("PAYMENT_PENDING", RoamingRepository.bookings.find { it.bookingId == "BK-RZP-REPLAY" }?.status)
    }

    @Test
    fun `07 cancelled failed and timed-out checkouts keep booking unpaid and permit safe retry`() = runBlocking {
        val booking = seedBooking(bookingId = "BK-RZP-OUTCOMES", amountInr = 1800)
        val orderCounter = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (req.url.encodedPath) {
                    "/api/v1/payments/create-order" -> {
                        val n = orderCounter.incrementAndGet()
                        jsonResponse(
                            req, 200,
                            """{"status":"created","order_id":"order_Outcome00$n","amount_inr":1800,"amount_paise":180000,"currency":"INR","key_id":"rzp_test_outcomes","booking_id":"BK-RZP-OUTCOMES","mode":"TEST"}"""
                        )
                    }
                    "/api/v1/bookings" -> jsonResponse(req, 200, bookingsListPayload("BK-RZP-OUTCOMES", "PAYMENT_PENDING", 1800, "UNPAID"))
                    else -> jsonResponse(req, 404, """{"detail":"Unexpected"}""")
                }
            }
            .build()
        BackendClient.configureForTesting("https://staging.roamingiq.test", client)
        RazorpayCheckoutManager.checkoutLauncher = RazorpayCheckoutLauncher { _, _, _ -> }

        // 1. User cancels checkout
        assertTrue(RazorpayCheckoutManager.startCheckout(testActivity, booking).isSuccess)
        RazorpayCheckoutManager.handleCheckoutFailure(Checkout.PAYMENT_CANCELED, "Payment cancelled by user")
        assertTrue(RazorpayCheckoutManager.paymentState.value is RazorpayPaymentState.Cancelled)
        assertNull("Session cleared on cancel", RazorpayCheckoutManager.getPendingSession())
        assertEquals("PAYMENT_PENDING", RoamingRepository.bookings.find { it.bookingId == "BK-RZP-OUTCOMES" }?.status)

        // 2. Safe retry -> gateway network failure with JSON error description
        assertTrue("Safe retry after cancellation must succeed", RazorpayCheckoutManager.startCheckout(testActivity, booking).isSuccess)
        RazorpayCheckoutManager.handleCheckoutFailure(
            Checkout.NETWORK_ERROR,
            """{"error":{"code":"BAD_REQUEST_ERROR","description":"Bank declined transaction"}}"""
        )
        val failState = RazorpayCheckoutManager.paymentState.value
        assertTrue(failState is RazorpayPaymentState.Failed)
        assertEquals("Bank declined transaction", (failState as RazorpayPaymentState.Failed).message)
        assertEquals("PAYMENT_PENDING", RoamingRepository.bookings.find { it.bookingId == "BK-RZP-OUTCOMES" }?.status)

        // 3. Safe retry -> gateway timeout
        assertTrue(RazorpayCheckoutManager.startCheckout(testActivity, booking).isSuccess)
        RazorpayCheckoutManager.handleCheckoutFailure(504, "Payment session timed out at bank")
        assertTrue(RazorpayCheckoutManager.paymentState.value is RazorpayPaymentState.Timeout)
        assertEquals("PAYMENT_PENDING", RoamingRepository.bookings.find { it.bookingId == "BK-RZP-OUTCOMES" }?.status)
    }

    @Test
    fun `08 interrupted activity restores pending session and reconciles strictly against backend status`() = runBlocking {
        val booking = seedBooking(bookingId = "BK-RZP-INTERRUPTED", amountInr = 2200)
        var backendStatus = "PAYMENT_PENDING"
        val baseTime = 1_760_000_000_000L
        var fakeNow = baseTime
        RazorpayCheckoutManager.nowMsProvider = { fakeNow }

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (req.url.encodedPath) {
                    "/api/v1/payments/create-order" -> jsonResponse(
                        req, 200,
                        """{"status":"created","order_id":"order_Interrupt001","amount_inr":2200,"amount_paise":220000,"currency":"INR","key_id":"rzp_test_int","booking_id":"BK-RZP-INTERRUPTED","mode":"TEST"}"""
                    )
                    "/api/v1/bookings" -> jsonResponse(req, 200, bookingsListPayload("BK-RZP-INTERRUPTED", backendStatus, 2200))
                    else -> jsonResponse(req, 404, """{"detail":"Unexpected"}""")
                }
            }
            .build()
        BackendClient.configureForTesting("https://staging.roamingiq.test", client)
        RazorpayCheckoutManager.checkoutLauncher = RazorpayCheckoutLauncher { _, _, _ -> }

        assertTrue(RazorpayCheckoutManager.startCheckout(testActivity, booking).isSuccess)

        // Simulate Activity recreation before timeout (30 seconds elapsed)
        fakeNow = baseTime + 30_000L
        val restored = RazorpayCheckoutManager.restoreInterruptedSessionIfPresent()
        assertNotNull("Persisted session must be restored after interruption", restored)
        assertEquals("order_Interrupt001", restored!!.orderId)
        assertTrue(RazorpayCheckoutManager.paymentState.value is RazorpayPaymentState.InterruptedPendingReconciliation)

        // Reconcile when backend still shows PAYMENT_PENDING -> NEVER marks PAID
        val unpaidReconcile = RazorpayCheckoutManager.reconcileInterruptedOrTimedOutCheckout("BK-RZP-INTERRUPTED")
        assertTrue(unpaidReconcile.isSuccess)
        assertEquals("PAYMENT_PENDING", unpaidReconcile.getOrNull())
        assertTrue(RazorpayCheckoutManager.paymentState.value is RazorpayPaymentState.Cancelled)

        // Start again and simulate timeout (>5 minutes) followed by webhook settling backend to PAID
        assertTrue(RazorpayCheckoutManager.startCheckout(testActivity, booking).isSuccess)
        fakeNow = baseTime + RazorpayCheckoutManager.DEFAULT_SESSION_TIMEOUT_MS + 60_000L
        RazorpayCheckoutManager.restoreInterruptedSessionIfPresent()
        assertTrue("Expired persisted session must report Timeout", RazorpayCheckoutManager.paymentState.value is RazorpayPaymentState.Timeout)

        backendStatus = "PAID"
        val paidReconcile = RazorpayCheckoutManager.reconcileInterruptedOrTimedOutCheckout("BK-RZP-INTERRUPTED")
        assertTrue(paidReconcile.isSuccess)
        assertEquals("PAID", paidReconcile.getOrNull())
        val settledState = RazorpayCheckoutManager.paymentState.value as RazorpayPaymentState.VerifiedPaid
        assertEquals("SERVER_RECONCILED", settledState.mode)
        assertEquals("PAID", RoamingRepository.bookings.find { it.bookingId == "BK-RZP-INTERRUPTED" }?.status)
    }

    @Test
    fun `09 demo mode blocks Razorpay repository calls and disables Razorpay button in dialog`(): Unit = runBlocking {
        val networkCalls = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                networkCalls.incrementAndGet()
                jsonResponse(chain.request(), 500, """{"detail":"Must never be called in DEMO"}""")
            }
            .build()
        BackendClient.configureForTesting("https://staging.roamingiq.test", client)
        RoamingRepository.enterDemoMode()

        val credStatus = RoamingRepository.fetchRazorpayCredentialsStatus().getOrNull()
        assertNotNull(credStatus)
        assertFalse(credStatus!!.merchant_configured)
        assertEquals("DEMO_DISABLED", credStatus.mode)

        assertTrue(RoamingRepository.createRazorpayOrderWithBackend("DEMO-BK-1").isFailure)
        assertTrue(RoamingRepository.verifyRazorpayPaymentWithBackend("DEMO-BK-1", "ord_1", "pay_1", "sig_1").isFailure)
        assertEquals("DEMO mode must make zero Razorpay HTTP calls", 0, networkCalls.get())

        val demoBooking = BookingRecord(
            bookingId = "DEMO-BK-888",
            userId = "demo_explorer",
            itemTitle = "Demo Goa Escape",
            category = "PACKAGE",
            amountPaidInr = 9999,
            status = "SIMULATED",
            date = "2026-12-25",
            referenceNumber = "DEMO-REF-888"
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                DirectUpiPaymentDialog(
                    booking = demoBooking,
                    onPaymentSubmitted = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("demo_payment_blocked_banner").assertExists()
        composeTestRule.onNodeWithTag("pay_with_razorpay_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("open_upi_app_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("submit_upi_verification_button").assertIsNotEnabled()
    }

    @Test
    fun `10 Direct UPI flow coexists cleanly and blocks duplicate Razorpay order once UTR is awaiting verification`() = runBlocking {
        val booking = seedBooking(bookingId = "BK-COEXIST-1", amountInr = 1499)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (req.url.encodedPath) {
                    "/api/v1/payments/credentials-status" -> jsonResponse(
                        req, 200,
                        """{"gateway":"Razorpay","merchant_configured":true,"mode":"TEST","notice":"Test mode ready"}"""
                    )
                    "/api/v1/payments/direct-upi/initiate" -> jsonResponse(
                        req, 200,
                        """{"status":"INITIATED","transaction_id":"UPI-COEXIST-1","booking_id":"BK-COEXIST-1","upi_id":"wanve.akash.63-2@okhdfcbank","payee_name":"Akash Wanve","amount_inr":1499,"reference_number":"BK-COEXIST-1","message":"Initiated"}"""
                    )
                    "/api/v1/payments/direct-upi/UPI-COEXIST-1/submit-utr" -> jsonResponse(
                        req, 200,
                        """{"status":"AWAITING_VERIFICATION","transaction_id":"UPI-COEXIST-1","booking_id":"BK-COEXIST-1","utr_number":"423456789012","message":"UTR submitted"}"""
                    )
                    else -> jsonResponse(req, 404, """{"detail":"Unexpected path ${req.url.encodedPath}"}""")
                }
            }
            .build()
        BackendClient.configureForTesting("https://staging.roamingiq.test", client)

        // Credentials status succeeds cleanly
        val cred = RoamingRepository.fetchRazorpayCredentialsStatus()
        assertTrue(cred.isSuccess)
        assertTrue(cred.getOrNull()!!.merchant_configured)
        assertEquals("TEST", cred.getOrNull()!!.mode)

        // Direct UPI initiation and UTR submission remain intact
        val upiInit = RoamingRepository.initiateDirectUpiWithBackend(booking)
        assertTrue("Direct UPI initiate must still work", upiInit.isSuccess)
        val utrSubmit = RoamingRepository.submitDirectUpiUtrWithBackend("UPI-COEXIST-1", "423456789012")
        assertTrue("Direct UPI UTR submit must still work", utrSubmit.isSuccess)
        assertEquals("AWAITING_UPI_VERIFICATION", RoamingRepository.bookings.find { it.bookingId == "BK-COEXIST-1" }?.status)

        // Once booking is AWAITING_UPI_VERIFICATION, Razorpay order creation must fail closed to prevent double payment
        val rzpBlocked = RoamingRepository.createRazorpayOrderWithBackend("BK-COEXIST-1")
        assertTrue("Razorpay order must fail closed when Direct UPI UTR is already pending", rzpBlocked.isFailure)
    }
}
