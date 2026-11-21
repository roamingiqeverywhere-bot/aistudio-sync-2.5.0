package com.example.ui.screens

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
import com.example.data.BookingRecord
import com.example.data.DirectUpiTransaction
import com.example.data.RoamingRepository
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun DirectUpiPaymentDialog(
  booking: BookingRecord,
  onPaymentSubmitted: (DirectUpiTransaction) -> Unit,
  onDismiss: () -> Unit
) {
  val context = LocalContext.current
  val coroutineScope = rememberCoroutineScope()
  val clipboardManager = LocalClipboardManager.current
  val activeEnv by RoamingRepository.activeEnvironmentFlow.collectAsState()
  val isDemoBlocked = activeEnv == AppEnvironment.DEMO
  val upiAccount = remember { RoamingRepository.getActiveUpiAccount() }
  var isSubmitting by remember { mutableStateOf(false) }
  var isCheckingStatus by remember { mutableStateOf(false) }
  var errorMessage by remember { mutableStateOf<String?>(null) }
  var infoMessage by remember { mutableStateOf<String?>(null) }
  var initiatedTxn by remember { mutableStateOf<DirectUpiTransaction?>(null) }
  var utrInput by remember { mutableStateOf("") }
  var utrSubmitted by remember { mutableStateOf(false) }

  val upiId = initiatedTxn?.upiIdUsed?.ifBlank { null } ?: upiAccount?.upiId ?: "wanve.akash.63-2@okhdfcbank"
  val payeeName = initiatedTxn?.payeeName?.ifBlank { null } ?: upiAccount?.payeeName ?: "Akash Wanve"
  val qrUrl = upiAccount?.qrCodeUrl ?: "https://images.unsplash.com/photo-1628155930542-3c7a64e2c833?w=600"
  val refId = initiatedTxn?.referenceNumber?.ifBlank { null } ?: "PAY-${booking.bookingId}"

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = DarkNavyCard,
    title = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Direct UPI Payment", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = TextPrimary)
          Text(
            if (initiatedTxn == null) "Step 1: Pay via UPI App or QR" else "Step 2: Submit UTR & Verify Status",
            fontSize = 11.sp,
            color = TextSecondary
          )
        }
        val statusLabel = initiatedTxn?.status ?: "15:00 Valid"
        val badgeColor = when (statusLabel) {
          "VERIFIED" -> StatusGreen
          "REJECTED" -> StatusRed
          "AWAITING_VERIFICATION" -> RoamingOrange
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
                "Demo Mode: Simulated preview only. Real payment processing and Direct UPI initiation are disabled.",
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
              "Preview Sandbox: Payment remains AWAITING_UPI_VERIFICATION until trusted server bank HMAC reconciliation.",
              fontSize = 10.sp,
              color = RoamingOrange,
              modifier = Modifier.padding(8.dp)
            )
          }
        }

        // Amount Header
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

        if (initiatedTxn == null) {
          // QR Code & Payee Details (Step 1)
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
            enabled = !isDemoBlocked && !isSubmitting,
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
                "Tap 'Initiate Direct UPI' after paying in your UPI app so you can enter your 12-digit UTR bank reference.",
                fontSize = 10.sp,
                color = TextSecondary
              )
            }
          }
        } else {
          // Step 2: UTR Reference Submission & Live Verification Polling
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
      if (initiatedTxn == null) {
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
          enabled = !isDemoBlocked && !isSubmitting,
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
        onClick = onDismiss,
        enabled = !isSubmitting,
        border = androidx.compose.foundation.BorderStroke(1.dp, TextMuted),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.heightIn(min = 48.dp)
      ) {
        Text("Cancel", color = TextSecondary, fontSize = 12.sp)
      }
    }
  )
}
