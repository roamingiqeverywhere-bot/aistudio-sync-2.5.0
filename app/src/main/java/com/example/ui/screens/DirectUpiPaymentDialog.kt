package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.AppEnvironment
import com.example.data.BackendRazorpayVerifyResponse
import com.example.data.BookingRecord
import com.example.data.DirectUpiTransaction
import com.example.data.RazorpayCheckoutManager
import com.example.data.RazorpayPaymentState
import com.example.data.RoamingRepository
import com.example.ui.theme.*
import kotlinx.coroutines.launch

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findHostActivity()
  else -> null
}

@Composable
fun DirectUpiPaymentDialog(
  booking: BookingRecord,
  onPaymentSubmitted: (DirectUpiTransaction) -> Unit,
  onDismiss: () -> Unit,
  onRazorpayVerified: ((BackendRazorpayVerifyResponse) -> Unit)? = null
) {
  val context = LocalContext.current
  val hostActivity = remember(context) { context.findHostActivity() }
  val coroutineScope = rememberCoroutineScope()
  val clipboardManager = LocalClipboardManager.current
  val activeEnv by RoamingRepository.activeEnvironmentFlow.collectAsState()
  val isDemoBlocked = activeEnv == AppEnvironment.DEMO
  val upiAccount = remember { RoamingRepository.getActiveUpiAccount() }
  val razorpayState by RazorpayCheckoutManager.paymentState.collectAsState()

  var isSubmitting by remember { mutableStateOf(false) }
  var isCheckingStatus by remember { mutableStateOf(false) }
  var isRefreshingRazorpay by remember { mutableStateOf(false) }
  var errorMessage by remember { mutableStateOf<String?>(null) }
  var infoMessage by remember { mutableStateOf<String?>(null) }
  var initiatedTxn by remember { mutableStateOf<DirectUpiTransaction?>(null) }
  var utrInput by remember { mutableStateOf("") }
  var utrSubmitted by remember { mutableStateOf(false) }
  var razorpayVerifiedNotified by remember { mutableStateOf(false) }

  val razorpayStateForBooking = remember(razorpayState, booking.bookingId) {
    when (val s = razorpayState) {
      is RazorpayPaymentState.CreatingOrder -> if (s.bookingId == booking.bookingId) s else null
      is RazorpayPaymentState.CheckoutLaunched -> if (s.session.bookingId == booking.bookingId) s else null
      is RazorpayPaymentState.VerifyingWithBackend -> if (s.bookingId == booking.bookingId) s else null
      is RazorpayPaymentState.VerifiedPaid -> if (s.bookingId == booking.bookingId) s else null
      is RazorpayPaymentState.Cancelled -> if (s.bookingId == booking.bookingId) s else null
      is RazorpayPaymentState.Failed -> if (s.bookingId == booking.bookingId) s else null
      is RazorpayPaymentState.Timeout -> if (s.bookingId == booking.bookingId) s else null
      is RazorpayPaymentState.InterruptedPendingReconciliation -> if (s.bookingId == booking.bookingId) s else null
      RazorpayPaymentState.Idle -> null
    }
  }

  val isRazorpayBusy = razorpayStateForBooking is RazorpayPaymentState.CreatingOrder ||
    razorpayStateForBooking is RazorpayPaymentState.CheckoutLaunched ||
    razorpayStateForBooking is RazorpayPaymentState.VerifyingWithBackend ||
    isRefreshingRazorpay

  val isRazorpayVerified = razorpayStateForBooking is RazorpayPaymentState.VerifiedPaid

  LaunchedEffect(razorpayStateForBooking) {
    val verified = razorpayStateForBooking as? RazorpayPaymentState.VerifiedPaid
    if (verified != null && !razorpayVerifiedNotified) {
      razorpayVerifiedNotified = true
      onRazorpayVerified?.invoke(
        BackendRazorpayVerifyResponse(
          status = "success",
          booking_id = verified.bookingId,
          order_id = verified.orderId,
          payment_id = verified.paymentId,
          booking_status = verified.bookingStatus,
          mode = verified.mode,
          category = booking.category,
          duplicate_prevented = verified.duplicatePrevented
        )
      )
    }
  }

  val upiId = initiatedTxn?.upiIdUsed?.ifBlank { null } ?: upiAccount?.upiId ?: "wanve.akash.63-2@okhdfcbank"
  val payeeName = initiatedTxn?.payeeName?.ifBlank { null } ?: upiAccount?.payeeName ?: "Akash Wanve"
  val qrUrl = upiAccount?.qrCodeUrl ?: "https://images.unsplash.com/photo-1628155930542-3c7a64e2c833?w=600"
  val refId = initiatedTxn?.referenceNumber?.ifBlank { null } ?: "PAY-${booking.bookingId}"

  AlertDialog(
    onDismissRequest = {
      if (!isSubmitting && !isRazorpayBusy) {
        RazorpayCheckoutManager.clearUiState(booking.bookingId)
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
          Text("Checkout & Payment", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = TextPrimary)
          Text(
            when {
              isRazorpayVerified -> "Verified & Confirmed via Razorpay"
              initiatedTxn != null -> "Direct UPI Step 2: Submit UTR & Verify Status"
              else -> "Pay instantly with Razorpay or via Direct UPI"
            },
            fontSize = 11.sp,
            color = TextSecondary
          )
        }
        val statusLabel = when {
          isRazorpayVerified -> "PAID"
          razorpayStateForBooking is RazorpayPaymentState.VerifyingWithBackend -> "VERIFYING"
          razorpayStateForBooking is RazorpayPaymentState.CreatingOrder -> "ORDERING"
          initiatedTxn != null -> initiatedTxn!!.status
          else -> "15:00 Valid"
        }
        val badgeColor = when (statusLabel) {
          "VERIFIED", "PAID" -> StatusGreen
          "REJECTED" -> StatusRed
          "AWAITING_VERIFICATION", "VERIFYING", "ORDERING" -> RoamingOrange
          else -> PrimaryTeal
        }
        Surface(color = badgeColor.copy(alpha = 0.15f), shape = RoundedCornerShape(6.dp)) {
          Text(
            statusLabel,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = badgeColor,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp).testTag("direct_upi_status_badge")
          )
        }
      }
    },
    text = {
      Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
      ) {
        HorizontalDivider(color = CardBorder)

        if (isDemoBlocked) {
          Surface(
            color = StatusRed.copy(alpha = 0.14f),
            shape = RoundedCornerShape(10.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, StatusRed.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth().testTag("demo_payment_blocked_banner")
          ) {
            Row(
              modifier = Modifier.padding(10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Icon(Icons.Default.Block, contentDescription = null, tint = StatusRed, modifier = Modifier.size(18.dp))
              Text(
                "Demo Mode: Simulated preview only. Real Razorpay and Direct UPI payment processing are disabled.",
                fontSize = 11.sp,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold
              )
            }
          }
        } else if (activeEnv == AppEnvironment.PREVIEW) {
          Surface(
            color = RoamingOrange.copy(alpha = 0.12f),
            shape = RoundedCornerShape(8.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, RoamingOrange.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth().testTag("preview_payment_notice_banner")
          ) {
            Text(
              "Preview Sandbox: Razorpay runs in test mode when configured; Direct UPI remains AWAITING_UPI_VERIFICATION until bank reconciliation.",
              fontSize = 10.sp,
              color = RoamingOrange,
              modifier = Modifier.padding(8.dp)
            )
          }
        }

        // Amount Header (Authoritative amount confirmed by backend on order creation)
        Card(
          shape = RoundedCornerShape(10.dp),
          colors = CardDefaults.cardColors(containerColor = DarkNavyBg),
          border = androidx.compose.foundation.BorderStroke(1.dp, PrimaryTeal.copy(alpha = 0.4f)),
          modifier = Modifier.fillMaxWidth()
        ) {
          Row(
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Total Payable Amount:", fontSize = 11.sp, color = TextSecondary)
              Text("Ref: $refId", fontSize = 10.sp, color = TextMuted)
              initiatedTxn?.let { txn ->
                Text("Txn ID: ${txn.transactionId}", fontSize = 10.sp, color = PrimaryTeal)
              }
            }
            Text("₹${booking.amountPaidInr}", fontWeight = FontWeight.Bold, fontSize = 22.sp, color = PrimaryTeal)
          }
        }

        // Razorpay Live State Card (shown whenever Razorpay checkout has active/recent state for this booking)
        razorpayStateForBooking?.let { rzpState ->
          val (cardColor, cardTitle, cardBody, showRefreshAction) = when (rzpState) {
            is RazorpayPaymentState.CreatingOrder ->
              Quad(PrimaryTeal, "Creating Secure Server Order…", "Confirming authoritative booking amount with server.", false)
            is RazorpayPaymentState.CheckoutLaunched ->
              Quad(PrimaryTeal, "Razorpay Checkout Active", "Order ${rzpState.session.orderId} (₹${rzpState.session.amountInr}). Complete payment in the Razorpay window.", true)
            is RazorpayPaymentState.VerifyingWithBackend ->
              Quad(RoamingOrange, "Verifying Payment With Server…", "Validating signature and gateway capture for ${rzpState.paymentId}.", false)
            is RazorpayPaymentState.VerifiedPaid ->
              Quad(StatusGreen, "Payment Verified & Confirmed!", "Payment ${rzpState.paymentId} confirmed by backend. Booking status: ${rzpState.bookingStatus}.", false)
            is RazorpayPaymentState.Cancelled ->
              Quad(RoamingOrange, "Razorpay Checkout Cancelled", rzpState.message, false)
            is RazorpayPaymentState.Failed ->
              Quad(StatusRed, "Razorpay Payment Not Completed", rzpState.message, false)
            is RazorpayPaymentState.Timeout ->
              Quad(RoamingOrange, "Razorpay Session Timed Out", rzpState.message, true)
            is RazorpayPaymentState.InterruptedPendingReconciliation ->
              Quad(RoamingOrange, "Checkout Interrupted — Refresh Needed", rzpState.message, true)
            RazorpayPaymentState.Idle ->
              Quad(PrimaryTeal, "", "", false)
          }

          Surface(
            color = cardColor.copy(alpha = 0.12f),
            shape = RoundedCornerShape(10.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, cardColor.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth().testTag("razorpay_status_card")
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(cardTitle, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = cardColor)
              Text(cardBody, fontSize = 11.sp, color = TextPrimary)
              if (showRefreshAction) {
                OutlinedButton(
                  onClick = {
                    isRefreshingRazorpay = true
                    errorMessage = null
                    coroutineScope.launch {
                      val res = RazorpayCheckoutManager.reconcileInterruptedOrTimedOutCheckout(booking.bookingId)
                      isRefreshingRazorpay = false
                      res.onFailure { err ->
                        errorMessage = err.message ?: "Unable to refresh booking status."
                      }
                    }
                  },
                  enabled = !isRefreshingRazorpay,
                  border = androidx.compose.foundation.BorderStroke(1.dp, cardColor),
                  shape = RoundedCornerShape(8.dp),
                  modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("refresh_razorpay_status_button")
                ) {
                  if (isRefreshingRazorpay) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = cardColor, strokeWidth = 2.dp)
                  } else {
                    Text("Refresh Payment Status From Server", color = cardColor, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                  }
                }
              }
            }
          }
        }

        if (initiatedTxn == null && !isRazorpayVerified) {
          // Option 1: Official Razorpay Instant Checkout (UPI, Cards, NetBanking)
          Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = DarkNavyBg),
            border = androidx.compose.foundation.BorderStroke(1.dp, ElectricOrange.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
          ) {
            Column(
              modifier = Modifier.padding(12.dp).fillMaxWidth(),
              verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = ElectricOrange, modifier = Modifier.size(16.dp))
                Text("Instant Checkout (Razorpay)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
              }
              Text(
                "UPI, Credit/Debit Cards & NetBanking with instant server-verified confirmation.",
                fontSize = 11.sp,
                color = TextSecondary
              )
              Button(
                onClick = {
                  if (isDemoBlocked || isRazorpayBusy || isSubmitting) return@Button
                  val activity = hostActivity
                  if (activity == null) {
                    errorMessage = "Unable to launch Razorpay Checkout from current screen context. Please retry or use Direct UPI."
                    return@Button
                  }
                  errorMessage = null
                  infoMessage = null
                  coroutineScope.launch {
                    val res = RazorpayCheckoutManager.startCheckout(
                      activity = activity,
                      booking = booking
                    )
                    res.onFailure { failure ->
                      errorMessage = failure.message ?: "Unable to launch Razorpay Checkout."
                    }
                  }
                },
                enabled = !isDemoBlocked && !isRazorpayBusy && !isSubmitting,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricOrange),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pay_with_razorpay_button")
              ) {
                if (isRazorpayBusy) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                  Spacer(modifier = Modifier.width(8.dp))
                  Text("Processing Secure Order…", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                } else {
                  Icon(Icons.Default.Payment, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(
                    if (isDemoBlocked) "Razorpay Disabled in Demo" else "Pay ₹${booking.amountPaidInr} via Razorpay",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                  )
                }
              }
            }
          }

          // Divider between Razorpay Instant Checkout and Direct UPI
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            HorizontalDivider(modifier = Modifier.weight(1f), color = CardBorder)
            Text("OR DIRECT UPI TRANSFER", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextMuted)
            HorizontalDivider(modifier = Modifier.weight(1f), color = CardBorder)
          }

          // Option 2: Direct UPI QR Code & Payee Details (Step 1 — Preserved Intact)
          Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = DarkNavyBg),
            border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth()
          ) {
            Column(
              modifier = Modifier.padding(12.dp).fillMaxWidth(),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              AsyncImage(
                model = qrUrl,
                contentDescription = "UPI Payment QR Code",
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(140.dp).testTag("direct_upi_qr_code")
              )

              Text(payeeName, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary, textAlign = TextAlign.Center)

              Surface(
                color = Color.White.copy(alpha = 0.05f),
                shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder)
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  Text(upiId, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = PrimaryTeal)
                  IconButton(
                    onClick = {
                      clipboardManager.setText(AnnotatedString(upiId))
                      Toast.makeText(context, "UPI ID '$upiId' copied to clipboard!", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.size(32.dp).testTag("copy_upi_id_button")
                  ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy UPI ID", tint = PrimaryTeal, modifier = Modifier.size(16.dp))
                  }
                }
              }
            }
          }

          Button(
            onClick = {
              if (isDemoBlocked) return@Button
              val upiUri = Uri.parse("upi://pay?pa=$upiId&pn=${Uri.encode(payeeName)}&am=${booking.amountPaidInr}&tr=$refId&tn=${Uri.encode("Booking ${booking.bookingId}")}&cu=INR")
              val intent = Intent(Intent.ACTION_VIEW, upiUri)
              try {
                context.startActivity(Intent.createChooser(intent, "Pay via UPI App"))
              } catch (_: Exception) {
                Toast.makeText(context, "UPI ID '$upiId' copied! Open GPay, PhonePe or Paytm to complete.", Toast.LENGTH_LONG).show()
                clipboardManager.setText(AnnotatedString(upiId))
              }
            },
            enabled = !isDemoBlocked && !isSubmitting && !isRazorpayBusy,
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryTeal),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("open_upi_app_button")
          ) {
            Icon(Icons.Default.Launch, contentDescription = null, tint = DarkNavyBg, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              if (isDemoBlocked) "UPI Disabled in Demo Mode" else "Open UPI App & Pay ₹${booking.amountPaidInr}",
              color = DarkNavyBg,
              fontWeight = FontWeight.Bold,
              fontSize = 13.sp
            )
          }

          Surface(
            color = AccentOrange.copy(alpha = 0.1f),
            shape = RoundedCornerShape(8.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, AccentOrange.copy(alpha = 0.3f))
          ) {
            Row(
              modifier = Modifier.padding(8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Icon(Icons.Default.Info, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(16.dp))
              Text(
                "Tap 'Submit & Await Verification' after paying via Direct UPI so you can enter your 12-digit UTR bank reference.",
                fontSize = 10.sp,
                color = TextSecondary
              )
            }
          }
        } else if (initiatedTxn != null) {
          // Direct UPI Step 2: UTR Reference Submission & Live Verification Polling
          val txn = initiatedTxn!!
          Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = DarkNavyBg),
            border = androidx.compose.foundation.BorderStroke(
              1.dp,
              if (txn.status == "VERIFIED") StatusGreen else RoamingOrange.copy(alpha = 0.5f)
            ),
            modifier = Modifier.fillMaxWidth()
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(
                if (txn.status == "VERIFIED") "Payment Reconciled & Confirmed!" else "Submit UPI Reference / UTR Number",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = if (txn.status == "VERIFIED") StatusGreen else TextPrimary
              )
              Text(
                if (txn.status == "VERIFIED") {
                  "Authoritative bank reconciliation verified this transfer (${txn.userSubmittedUtr}). Your booking/unlock is active."
                } else {
                  "Enter the 10–24 character UTR / UPI Transaction ID from GPay, PhonePe, or Paytm. Booking stays AWAITING_UPI_VERIFICATION until bank settlement."
                },
                fontSize = 11.sp,
                color = TextSecondary
              )

              if (txn.status != "VERIFIED") {
                OutlinedTextField(
                  value = utrInput,
                  onValueChange = { utrInput = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(24) },
                  label = { Text("12-Digit UTR / UPI Ref Number") },
                  placeholder = { Text("e.g. 431298765432") },
                  singleLine = true,
                  enabled = !isSubmitting,
                  modifier = Modifier.fillMaxWidth().testTag("direct_upi_utr_input")
                )

                Button(
                  onClick = {
                    isSubmitting = true
                    errorMessage = null
                    infoMessage = null
                    coroutineScope.launch {
                      val res = RoamingRepository.submitDirectUpiUtrWithBackend(
                        transactionId = txn.transactionId,
                        utrNumber = utrInput
                      )
                      isSubmitting = false
                      res.onSuccess { updated ->
                        initiatedTxn = updated
                        utrSubmitted = true
                        infoMessage = "UTR '${updated.userSubmittedUtr}' saved. Status remains AWAITING_UPI_VERIFICATION until bank credit reconciles."
                      }.onFailure { failure ->
                        errorMessage = failure.message ?: "Unable to submit UTR."
                      }
                    }
                  },
                  enabled = !isSubmitting && utrInput.trim().length >= 10,
                  colors = ButtonDefaults.buttonColors(containerColor = ElectricOrange),
                  shape = RoundedCornerShape(8.dp),
                  modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("submit_utr_button")
                ) {
                  if (isSubmitting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                  } else {
                    Text("Submit UTR Reference", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                  }
                }
              }

              OutlinedButton(
                onClick = {
                  isCheckingStatus = true
                  errorMessage = null
                  infoMessage = null
                  coroutineScope.launch {
                    val res = RoamingRepository.pollDirectUpiStatusWithBackend(txn.transactionId)
                    isCheckingStatus = false
                    res.onSuccess { statusResp ->
                      val nextStatus = when (statusResp.transaction_status.uppercase()) {
                        "VERIFIED", "PAID" -> "VERIFIED"
                        "REJECTED" -> "REJECTED"
                        else -> "AWAITING_VERIFICATION"
                      }
                      initiatedTxn = txn.copy(
                        status = nextStatus,
                        userSubmittedUtr = statusResp.utr_number.ifBlank { txn.userSubmittedUtr },
                        verifiedBy = statusResp.verified_by.takeIf { it.isNotBlank() }
                      )
                      infoMessage = if (nextStatus == "VERIFIED") {
                        "Verified by bank reconciliation! Booking status: ${statusResp.booking_status}."
                      } else {
                        "Live server check: Transaction ${statusResp.transaction_status}, Booking ${statusResp.booking_status}."
                      }
                    }.onFailure { failure ->
                      errorMessage = failure.message ?: "Unable to check live payment status."
                    }
                  }
                },
                enabled = !isCheckingStatus && !isSubmitting,
                border = androidx.compose.foundation.BorderStroke(1.dp, PrimaryTeal),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("check_upi_status_button")
              ) {
                if (isCheckingStatus) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), color = PrimaryTeal, strokeWidth = 2.dp)
                } else {
                  Icon(Icons.Default.Refresh, contentDescription = null, tint = PrimaryTeal, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Check Verification Status", color = PrimaryTeal, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
              }
            }
          }
        }

        infoMessage?.let { msg ->
          Surface(
            color = PrimaryTeal.copy(alpha = 0.12f),
            shape = RoundedCornerShape(8.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, PrimaryTeal.copy(alpha = 0.5f))
          ) {
            Text(msg, fontSize = 11.sp, color = PrimaryTeal, modifier = Modifier.padding(8.dp))
          }
        }

        val err = errorMessage
        if (err != null) {
          Surface(
            color = StatusRed.copy(alpha = 0.15f),
            shape = RoundedCornerShape(8.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, StatusRed)
          ) {
            Text(err, fontSize = 11.sp, color = StatusRed, modifier = Modifier.padding(8.dp))
          }
        }
      }
    },
    confirmButton = {
      if (isRazorpayVerified) {
        val verified = razorpayStateForBooking as RazorpayPaymentState.VerifiedPaid
        Button(
          onClick = {
            RazorpayCheckoutManager.clearUiState(booking.bookingId)
            onPaymentSubmitted(
              DirectUpiTransaction(
                transactionId = verified.paymentId,
                bookingId = verified.bookingId,
                customerId = booking.userId,
                customerName = booking.guestName,
                upiAccountId = "razorpay",
                upiIdUsed = "RAZORPAY",
                payeeName = "RoamingIQ",
                amountInr = booking.amountPaidInr,
                referenceNumber = verified.orderId,
                userSubmittedUtr = verified.paymentId,
                status = "VERIFIED",
                verifiedBy = "RAZORPAY_VERIFY_API"
              )
            )
          },
          colors = ButtonDefaults.buttonColors(containerColor = StatusGreen),
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.heightIn(min = 48.dp).testTag("razorpay_done_button")
        ) {
          Text("Done (Paid)", color = DarkNavyBg, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
      } else if (initiatedTxn == null) {
        Button(
          onClick = {
            if (isDemoBlocked) {
              errorMessage = "Demo Mode: Real UPI payment initiation is disabled."
              return@Button
            }
            isSubmitting = true
            errorMessage = null
            coroutineScope.launch {
              val res = RoamingRepository.initiateDirectUpiWithBackend(booking)
              isSubmitting = false
              res.onSuccess { txn ->
                initiatedTxn = txn
                infoMessage = "Direct UPI initiated (${txn.transactionId}). Enter your UTR reference above once paid."
              }.onFailure { failure ->
                errorMessage = failure.message ?: "Unable to initiate Direct UPI payment."
              }
            }
          },
          enabled = !isDemoBlocked && !isSubmitting && !isRazorpayBusy,
          colors = ButtonDefaults.buttonColors(containerColor = StatusGreen),
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.heightIn(min = 48.dp).testTag("submit_upi_verification_button")
        ) {
          if (isSubmitting) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = DarkNavyBg, strokeWidth = 2.dp)
          } else {
            Text(
              if (isDemoBlocked) "Disabled in Demo" else "Submit & Await Verification",
              color = DarkNavyBg,
              fontWeight = FontWeight.Bold,
              fontSize = 12.sp
            )
          }
        }
      } else {
        Button(
          onClick = { onPaymentSubmitted(initiatedTxn!!) },
          colors = ButtonDefaults.buttonColors(containerColor = if (initiatedTxn!!.status == "VERIFIED") StatusGreen else PrimaryTeal),
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.heightIn(min = 48.dp).testTag("direct_upi_done_button")
        ) {
          Text(
            if (initiatedTxn!!.status == "VERIFIED") "Done (Verified)" else if (utrSubmitted) "Done & Track Status" else "Close & Track Later",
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
          RazorpayCheckoutManager.clearUiState(booking.bookingId)
          onDismiss()
        },
        enabled = !isSubmitting && !isRazorpayBusy,
        border = androidx.compose.foundation.BorderStroke(1.dp, TextMuted),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.heightIn(min = 48.dp)
      ) {
        Text("Cancel", color = TextSecondary, fontSize = 12.sp)
      }
    }
  )
}

private data class Quad<A, B, C, D>(
  val first: A,
  val second: B,
  val third: C,
  val fourth: D
)
