package com.example.ui.screens

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AppEnvironment
import com.example.data.BookingRecord
import com.example.data.DirectUpiTransaction
import com.example.data.GooglePayDirectUpiManager
import com.example.data.GooglePayFlowState
import com.example.data.ParsedGooglePayResponse
import com.example.data.RoamingRepository
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun DirectUpiPaymentDialog(
  booking: BookingRecord,
  onPaymentSubmitted: (DirectUpiTransaction) -> Unit,
  onDismiss: () -> Unit,
  itemTitleOverride: String? = null,
  categoryOverride: String? = null,
  planId: String? = null
) {
  val context = LocalContext.current
  val coroutineScope = rememberCoroutineScope()
  val activeEnv by RoamingRepository.activeEnvironmentFlow.collectAsState()
  val flowState by GooglePayDirectUpiManager.flowState.collectAsState()
  val isDemoBlocked = activeEnv == AppEnvironment.DEMO

  var currentTxn by remember(booking.bookingId) { mutableStateOf<DirectUpiTransaction?>(null) }
  var isBusy by remember(booking.bookingId) { mutableStateOf(false) }
  var isRefreshing by remember(booking.bookingId) { mutableStateOf(false) }
  var errorMessage by remember(booking.bookingId) { mutableStateOf<String?>(null) }
  var infoMessage by remember(booking.bookingId) { mutableStateOf<String?>(null) }
  var googlePayUnavailable by remember(booking.bookingId) { mutableStateOf(false) }

  LaunchedEffect(booking.bookingId) {
    GooglePayDirectUpiManager.clearStateForBooking(booking.bookingId)
    if (!isDemoBlocked && !RoamingRepository.backendAuthToken.isNullOrBlank()) {
      RoamingRepository.fetchBookingPaymentStatusWithBackend(booking.bookingId)
        .onSuccess { resp ->
          resp.latest_payment?.let { dto ->
            val mapped = DirectUpiTransaction(
              transactionId = dto.payment_id.ifBlank { dto.transaction_id },
              bookingId = dto.booking_id.ifBlank { booking.bookingId },
              customerId = dto.user_id.ifBlank { booking.userId },
              customerName = dto.customer_name.ifBlank { booking.guestName },
              upiAccountId = "upi_01",
              upiIdUsed = dto.merchant_vpa.ifBlank { GooglePayDirectUpiManager.MERCHANT_VPA },
              payeeName = dto.payee_name.ifBlank { GooglePayDirectUpiManager.MERCHANT_PAYEE_NAME },
              amountInr = if (dto.amount_inr > 0) dto.amount_inr else booking.amountPaidInr,
              referenceNumber = dto.reference_number.ifBlank { dto.transaction_ref },
              userSubmittedUtr = dto.utr_number.ifBlank { dto.upi_txn_id },
              status = when (dto.verification_status.uppercase()) {
                "SUCCESS", "VERIFIED" -> "VERIFIED"
                "FAILED", "CANCELLED", "REJECTED" -> "REJECTED"
                else -> "AWAITING_VERIFICATION"
              },
              transactionRef = dto.transaction_ref,
              verificationStatus = dto.verification_status.ifBlank { "INITIATED" }.uppercase(),
              upiTxnId = dto.upi_txn_id,
              gpayResponseStatus = dto.gpay_response_status,
              gpayApprovalRefNo = dto.gpay_approval_ref_no,
              failureReason = dto.failure_reason,
              reconciliationEvidence = dto.reconciliation_evidence,
              itemTitle = dto.item_title ?: booking.itemTitle,
              category = dto.category ?: booking.category,
              bookingStatus = dto.booking_status ?: booking.status,
              invoiceNumber = dto.invoice_number,
              verificationAutomated = dto.verification_automated
            )
            currentTxn = mapped
            when (mapped.verificationStatus) {
              "SUCCESS" -> GooglePayDirectUpiManager.setFlowState(
                GooglePayFlowState.PaymentConfirmed(
                  paymentId = mapped.transactionId,
                  bookingId = booking.bookingId,
                  transactionRef = mapped.transactionRef,
                  upiTxnId = mapped.upiTxnId,
                  invoiceNumber = mapped.invoiceNumber,
                  message = "Payment verified and booking confirmed."
                )
              )
              "PENDING_VERIFICATION" -> GooglePayDirectUpiManager.setFlowState(
                GooglePayFlowState.PaymentPendingVerification(
                  paymentId = mapped.transactionId,
                  bookingId = booking.bookingId,
                  transactionRef = mapped.transactionRef,
                  upiTxnId = mapped.upiTxnId,
                  message = "Payment submitted in Google Pay — Pending Verification."
                )
              )
              "CANCELLED" -> GooglePayDirectUpiManager.setFlowState(
                GooglePayFlowState.PaymentCancelled(
                  paymentId = mapped.transactionId,
                  bookingId = booking.bookingId,
                  message = mapped.failureReason.ifBlank { "Payment cancelled in Google Pay." }
                )
              )
              "FAILED" -> GooglePayDirectUpiManager.setFlowState(
                GooglePayFlowState.PaymentFailed(
                  paymentId = mapped.transactionId,
                  bookingId = booking.bookingId,
                  message = mapped.failureReason.ifBlank { "Google Pay payment failed." }
                )
              )
            }
          }
        }
    }
  }

  val googlePayLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartActivityForResult()
  ) { activityResult ->
    val activeTxn = currentTxn
    GooglePayDirectUpiManager.releaseLaunchGuard(booking.bookingId)
    if (activeTxn == null) {
      isBusy = false
      return@rememberLauncherForActivityResult
    }
    val parsed = GooglePayDirectUpiManager.parseUpiActivityResponse(
      data = activityResult.data,
      resultCode = activityResult.resultCode
    )
    GooglePayDirectUpiManager.setFlowState(
      GooglePayFlowState.VerifyingPayment(
        paymentId = activeTxn.transactionId,
        bookingId = booking.bookingId,
        transactionRef = activeTxn.transactionRef
      )
    )
    isBusy = true
    errorMessage = null
    infoMessage = null
    coroutineScope.launch {
      val res = RoamingRepository.submitGooglePayUpiResponseWithBackend(
        paymentId = activeTxn.transactionId,
        transactionRef = activeTxn.transactionRef.ifBlank { activeTxn.referenceNumber },
        parsed = parsed
      )
      isBusy = false
      res.onSuccess { updated ->
        currentTxn = updated
        when (updated.verificationStatus.uppercase()) {
          "SUCCESS" -> {
            GooglePayDirectUpiManager.setFlowState(
              GooglePayFlowState.PaymentConfirmed(
                paymentId = updated.transactionId,
                bookingId = booking.bookingId,
                transactionRef = updated.transactionRef,
                upiTxnId = updated.upiTxnId,
                invoiceNumber = updated.invoiceNumber,
                message = "Payment verified and booking confirmed."
              )
            )
            infoMessage = "Payment verified! Booking ${updated.bookingId} is confirmed."
          }
          "CANCELLED" -> {
            val msg = updated.failureReason.ifBlank { "Payment cancelled in Google Pay. You can retry with Google Pay below." }
            GooglePayDirectUpiManager.setFlowState(
              GooglePayFlowState.PaymentCancelled(updated.transactionId, booking.bookingId, msg)
            )
            errorMessage = msg
          }
          "FAILED" -> {
            val msg = updated.failureReason.ifBlank { "Google Pay transfer failed. Please retry with Google Pay." }
            GooglePayDirectUpiManager.setFlowState(
              GooglePayFlowState.PaymentFailed(updated.transactionId, booking.bookingId, msg)
            )
            errorMessage = msg
          }
          "MANUAL_REVIEW" -> {
            GooglePayDirectUpiManager.setFlowState(
              GooglePayFlowState.PaymentPendingVerification(
                paymentId = updated.transactionId,
                bookingId = booking.bookingId,
                transactionRef = updated.transactionRef,
                upiTxnId = updated.upiTxnId,
                message = "Payment requires manual verification. Status will update once reviewed."
              )
            )
            infoMessage = "Payment requires manual verification. Tap Refresh Status after review."
          }
          else -> {
            GooglePayDirectUpiManager.setFlowState(
              GooglePayFlowState.PaymentPendingVerification(
                paymentId = updated.transactionId,
                bookingId = booking.bookingId,
                transactionRef = updated.transactionRef,
                upiTxnId = updated.upiTxnId,
                message = "Payment submitted in Google Pay — Pending Verification."
              )
            )
            infoMessage = "Payment submitted in Google Pay — Pending Verification. Final confirmation awaits server/bank verification."
          }
        }
      }.onFailure { err ->
        errorMessage = err.message ?: "Unable to record Google Pay response."
      }
    }
  }

  fun launchGooglePayCheckout(forceNewAttempt: Boolean) {
    if (isDemoBlocked || isBusy) return
    if (!GooglePayDirectUpiManager.tryAcquireLaunchGuard(booking.bookingId)) return

    errorMessage = null
    infoMessage = null
    googlePayUnavailable = false

    if (!GooglePayDirectUpiManager.isGooglePayInstalled(context)) {
      GooglePayDirectUpiManager.releaseLaunchGuard(booking.bookingId)
      googlePayUnavailable = true
      errorMessage = GooglePayDirectUpiManager.NOT_INSTALLED_MESSAGE
      GooglePayDirectUpiManager.setFlowState(GooglePayFlowState.GooglePayUnavailable(booking.bookingId))
      return
    }

    isBusy = true
    GooglePayDirectUpiManager.setFlowState(GooglePayFlowState.Initiating(booking.bookingId))

    coroutineScope.launch {
      val initRes = RoamingRepository.initiateGooglePayUpiWithBackend(
        booking = booking,
        itemTitleOverride = itemTitleOverride,
        categoryOverride = categoryOverride,
        planId = planId,
        forceNewAttempt = forceNewAttempt
      )
      initRes.onSuccess { initiated ->
        currentTxn = initiated
        val intentUriStr = initiated.upiIntentUri.ifBlank {
          GooglePayDirectUpiManager.buildUpiUri(
            merchantVpa = initiated.upiIdUsed,
            payeeName = initiated.payeeName,
            transactionRef = initiated.transactionRef.ifBlank { initiated.referenceNumber },
            transactionNote = "RoamingIQ ${initiated.bookingId}",
            amountInr = initiated.amountInr
          ).toString()
        }
        GooglePayDirectUpiManager.setFlowState(
          GooglePayFlowState.OpeningGooglePay(
            paymentId = initiated.transactionId,
            bookingId = booking.bookingId,
            transactionRef = initiated.transactionRef,
            amountInr = initiated.amountInr,
            upiIntentUri = intentUriStr
          )
        )
        try {
          val gpayIntent = GooglePayDirectUpiManager.createGooglePayIntent(intentUriStr)
          GooglePayDirectUpiManager.setFlowState(
            GooglePayFlowState.WaitingForPaymentResponse(
              paymentId = initiated.transactionId,
              bookingId = booking.bookingId,
              transactionRef = initiated.transactionRef,
              amountInr = initiated.amountInr
            )
          )
          isBusy = false
          googlePayLauncher.launch(gpayIntent)
        } catch (_: ActivityNotFoundException) {
          GooglePayDirectUpiManager.releaseLaunchGuard(booking.bookingId)
          googlePayUnavailable = true
          errorMessage = GooglePayDirectUpiManager.NOT_INSTALLED_MESSAGE
          GooglePayDirectUpiManager.setFlowState(GooglePayFlowState.GooglePayUnavailable(booking.bookingId))
          RoamingRepository.submitGooglePayUpiResponseWithBackend(
            paymentId = initiated.transactionId,
            transactionRef = initiated.transactionRef,
            parsed = ParsedGooglePayResponse(
              status = "LAUNCH_FAILED",
              failureReason = GooglePayDirectUpiManager.NOT_INSTALLED_MESSAGE,
              sanitizedSummary = "launch_failed=activity_not_found"
            )
          )
          isBusy = false
        } catch (ex: Exception) {
          GooglePayDirectUpiManager.releaseLaunchGuard(booking.bookingId)
          errorMessage = ex.message ?: "Unable to launch Google Pay."
          isBusy = false
        }
      }.onFailure { err ->
        GooglePayDirectUpiManager.releaseLaunchGuard(booking.bookingId)
        isBusy = false
        errorMessage = err.message ?: "Unable to initiate Google Pay payment."
        GooglePayDirectUpiManager.setFlowState(
          GooglePayFlowState.PaymentFailed(
            paymentId = currentTxn?.transactionId.orEmpty(),
            bookingId = booking.bookingId,
            message = errorMessage.orEmpty()
          )
        )
      }
    }
  }

  val verificationStatus = currentTxn?.verificationStatus?.uppercase() ?: "INITIATED"
  val isSettled = verificationStatus == "SUCCESS"
  val canRetry = verificationStatus in setOf("INITIATED", "CANCELLED", "FAILED", "EXPIRED") && !isSettled

  val badgeColor = when (verificationStatus) {
    "SUCCESS" -> StatusGreen
    "FAILED", "CANCELLED", "EXPIRED" -> StatusRed
    "PENDING_VERIFICATION", "MANUAL_REVIEW" -> RoamingOrange
    else -> PrimaryTeal
  }

  AlertDialog(
    onDismissRequest = {
      if (!isBusy && !isRefreshing) {
        GooglePayDirectUpiManager.releaseLaunchGuard(booking.bookingId)
        GooglePayDirectUpiManager.clearStateForBooking(booking.bookingId)
        onDismiss()
      }
    },
    containerColor = DarkNavyCard,
    title = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Pay with Google Pay", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = TextPrimary)
          Text(
            "Direct UPI Checkout • ${GooglePayDirectUpiManager.MERCHANT_PAYEE_NAME}",
            fontSize = 11.sp,
            color = TextSecondary
          )
        }
        Surface(color = badgeColor.copy(alpha = 0.16f), shape = RoundedCornerShape(6.dp)) {
          Text(
            verificationStatus,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = badgeColor,
            modifier = Modifier
              .padding(horizontal = 6.dp, vertical = 3.dp)
              .testTag("direct_upi_status_badge")
          )
        }
      }
    },
    text = {
      Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
      ) {
        HorizontalDivider(color = CardBorder)

        if (isDemoBlocked) {
          Surface(
            color = StatusRed.copy(alpha = 0.14f),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, StatusRed.copy(alpha = 0.55f)),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("demo_payment_blocked_banner")
          ) {
            Row(
              modifier = Modifier.padding(10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Icon(Icons.Default.Block, contentDescription = "Demo mode payment blocked", tint = StatusRed, modifier = Modifier.size(18.dp))
              Text(
                "Demo Mode: Real Google Pay Direct UPI payments are disabled.",
                fontSize = 11.sp,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold
              )
            }
          }
        }

        // Booking & Payee Summary Card (Server-authoritative amount)
        Card(
          shape = RoundedCornerShape(10.dp),
          colors = CardDefaults.cardColors(containerColor = DarkNavyBg),
          border = BorderStroke(1.dp, PrimaryTeal.copy(alpha = 0.4f)),
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(
            modifier = Modifier
              .padding(12.dp)
              .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  itemTitleOverride ?: booking.itemTitle.ifBlank { "RoamingIQ Booking" },
                  fontWeight = FontWeight.Bold,
                  fontSize = 13.sp,
                  color = TextPrimary
                )
                Text("Booking Ref: ${booking.referenceNumber.ifBlank { booking.bookingId }}", fontSize = 11.sp, color = TextSecondary)
                Text("Guest: ${booking.guestName.ifBlank { "Traveler" }}", fontSize = 11.sp, color = TextMuted)
              }
              Column(horizontalAlignment = Alignment.End) {
                Text("₹${booking.amountPaidInr}", fontWeight = FontWeight.Bold, fontSize = 22.sp, color = PrimaryTeal)
                Text(GooglePayDirectUpiManager.CURRENCY, fontSize = 10.sp, color = TextMuted)
              }
            }
            HorizontalDivider(color = CardBorder)
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text("Payee: ${GooglePayDirectUpiManager.MERCHANT_PAYEE_NAME}", fontSize = 11.sp, color = TextSecondary)
              Text("UPI: ${GooglePayDirectUpiManager.MERCHANT_VPA}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = PrimaryTeal)
            }
            currentTxn?.let { txn ->
              if (txn.transactionRef.isNotBlank()) {
                Text("Txn Ref: ${txn.transactionRef}", fontSize = 10.sp, color = TextMuted)
              }
              if (txn.upiTxnId.isNotBlank()) {
                Text("Google Pay / UPI Ref: ${txn.upiTxnId}", fontSize = 10.sp, color = PrimaryTeal)
              }
            }
          }
        }

        // Sole Customer Payment Method Card
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = DarkNavyBg,
          border = BorderStroke(1.dp, PrimaryTeal.copy(alpha = 0.6f)),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("google_pay_only_option")
        ) {
          Row(
            modifier = Modifier
              .padding(12.dp)
              .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Icon(Icons.Default.VerifiedUser, contentDescription = "Google Pay direct UPI", tint = PrimaryTeal, modifier = Modifier.size(22.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text("Google Pay", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
              Text(
                "Pay directly via Google Pay (UPI). Bookings settle only after verification completes.",
                fontSize = 11.sp,
                color = TextSecondary
              )
            }
            Icon(Icons.Default.CheckCircle, contentDescription = "Selected payment option", tint = PrimaryTeal, modifier = Modifier.size(18.dp))
          }
        }

        // Flow Status Feedback Card
        val statusCard = when {
          isSettled -> Triple(
            StatusGreen,
            "Payment Verified & Confirmed",
            "Payment verified and booking confirmed.${currentTxn?.invoiceNumber?.let { " Invoice: $it." } ?: ""}"
          )
          verificationStatus == "PENDING_VERIFICATION" || flowState is GooglePayFlowState.PaymentPendingVerification -> Triple(
            RoamingOrange,
            "Payment Submitted — Pending Verification",
            "Payment submitted in Google Pay — Pending Verification. Confirmation completes once verified on our server."
          )
          verificationStatus == "MANUAL_REVIEW" -> Triple(
            RoamingOrange,
            "Manual Verification Required",
            "Payment response is incomplete and queued for verification. Tap Refresh Status to check updates."
          )
          verificationStatus == "CANCELLED" || flowState is GooglePayFlowState.PaymentCancelled -> Triple(
            RoamingOrange,
            "Payment Cancelled",
            "You cancelled Google Pay before completion. Tap Retry with Google Pay to try again."
          )
          verificationStatus == "FAILED" || flowState is GooglePayFlowState.PaymentFailed -> Triple(
            StatusRed,
            "Payment Failed",
            currentTxn?.failureReason?.ifBlank { "Google Pay transfer was not completed." } ?: "Google Pay transfer was not completed."
          )
          else -> null
        }

        statusCard?.let { (cardColor, title, body) ->
          Surface(
            color = cardColor.copy(alpha = 0.12f),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, cardColor.copy(alpha = 0.55f)),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("google_pay_status_card")
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(title, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = cardColor)
              Text(body, fontSize = 11.sp, color = TextPrimary)
            }
          }
        }

        if (googlePayUnavailable || flowState is GooglePayFlowState.GooglePayUnavailable) {
          Surface(
            color = StatusRed.copy(alpha = 0.14f),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, StatusRed),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("google_pay_unavailable_banner")
          ) {
            Row(
              modifier = Modifier.padding(10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Icon(Icons.Default.ErrorOutline, contentDescription = "Google Pay unavailable", tint = StatusRed, modifier = Modifier.size(18.dp))
              Text(
                GooglePayDirectUpiManager.NOT_INSTALLED_MESSAGE,
                fontSize = 11.sp,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold
              )
            }
          }
        }

        if (canRetry) {
          Button(
            onClick = { launchGooglePayCheckout(forceNewAttempt = currentTxn != null) },
            enabled = !isDemoBlocked && !isBusy && !isRefreshing,
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryTeal),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("pay_with_google_pay_button")
          ) {
            if (isBusy) {
              CircularProgressIndicator(modifier = Modifier.size(18.dp), color = DarkNavyBg, strokeWidth = 2.dp)
              Spacer(modifier = Modifier.width(8.dp))
              Text("Opening Google Pay…", color = DarkNavyBg, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            } else {
              Icon(Icons.Default.Payment, contentDescription = null, tint = DarkNavyBg, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = when {
                  isDemoBlocked -> "Disabled in Demo Mode"
                  currentTxn != null && verificationStatus in setOf("CANCELLED", "FAILED", "EXPIRED") ->
                    "Retry with Google Pay (₹${booking.amountPaidInr})"
                  else -> "Pay with Google Pay (₹${booking.amountPaidInr})"
                },
                color = DarkNavyBg,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
              )
            }
          }
        }

        if (currentTxn != null) {
          OutlinedButton(
            onClick = {
              val active = currentTxn ?: return@OutlinedButton
              isRefreshing = true
              errorMessage = null
              infoMessage = null
              coroutineScope.launch {
                val res = RoamingRepository.fetchGooglePayPaymentStatusWithBackend(active.transactionId)
                isRefreshing = false
                res.onSuccess { updated ->
                  currentTxn = updated
                  infoMessage = if (updated.verificationStatus == "SUCCESS") {
                    "Verified! Booking status: ${updated.bookingStatus}."
                  } else {
                    "Current server status: ${updated.verificationStatus} (${updated.bookingStatus.ifBlank { "PAYMENT_PENDING" }})."
                  }
                }.onFailure { err ->
                  errorMessage = err.message ?: "Unable to refresh payment status."
                }
              }
            },
            enabled = !isRefreshing && !isBusy,
            border = BorderStroke(1.dp, PrimaryTeal),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("refresh_upi_payment_status_button")
          ) {
            if (isRefreshing) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), color = PrimaryTeal, strokeWidth = 2.dp)
            } else {
              Icon(Icons.Default.Refresh, contentDescription = "Refresh payment status", tint = PrimaryTeal, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Refresh Payment Status", color = PrimaryTeal, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
          }
        }

        infoMessage?.let { msg ->
          Surface(
            color = PrimaryTeal.copy(alpha = 0.12f),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, PrimaryTeal.copy(alpha = 0.5f))
          ) {
            Text(msg, fontSize = 11.sp, color = PrimaryTeal, modifier = Modifier.padding(8.dp))
          }
        }

        val err = errorMessage
        if (err != null && !googlePayUnavailable) {
          Surface(
            color = StatusRed.copy(alpha = 0.15f),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, StatusRed)
          ) {
            Text(err, fontSize = 11.sp, color = StatusRed, modifier = Modifier.padding(8.dp))
          }
        }
      }
    },
    confirmButton = {
      val txn = currentTxn
      if (txn != null && verificationStatus in setOf("SUCCESS", "PENDING_VERIFICATION", "MANUAL_REVIEW")) {
        Button(
          onClick = { onPaymentSubmitted(txn) },
          colors = ButtonDefaults.buttonColors(containerColor = if (isSettled) StatusGreen else PrimaryTeal),
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("direct_upi_done_button")
        ) {
          Text(
            if (isSettled) "Done (Confirmed)" else "Done & Track Status",
            color = DarkNavyBg,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
          )
        }
      }
    },
    dismissButton = {
      OutlinedButton(
        onClick = {
          GooglePayDirectUpiManager.releaseLaunchGuard(booking.bookingId)
          GooglePayDirectUpiManager.clearStateForBooking(booking.bookingId)
          onDismiss()
        },
        enabled = !isBusy && !isRefreshing,
        border = BorderStroke(1.dp, TextMuted),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.heightIn(min = 48.dp)
      ) {
        Text("Close", color = TextSecondary, fontSize = 12.sp)
      }
    }
  )
}
