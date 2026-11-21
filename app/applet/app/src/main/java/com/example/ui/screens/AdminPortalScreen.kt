package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.*
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPortalScreen(
  onBack: () -> Unit
) {
  val context = LocalContext.current
  var selectedTab by remember { mutableIntStateOf(0) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Platform Administration", fontWeight = FontWeight.Bold, color = TextPrimary) },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = DarkNavyBg)
      )
    }
  ) { padding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding)
        .background(DarkNavyBg),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
      item {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          val tabs = listOf("Operators", "Properties", "Bookings", "Settings & Audit")
          items(tabs.indices.toList()) { idx ->
            val isSelected = selectedTab == idx
            Button(
              onClick = { selectedTab = idx },
              colors = ButtonDefaults.buttonColors(
                containerColor = if (isSelected) PrimaryTeal else DarkNavyCard,
                contentColor = if (isSelected) DarkNavyBg else TextPrimary
              ),
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.testTag("admin_tab_${tabs[idx]}")
            ) {
              Text(tabs[idx], fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
          }
        }
      }

      when (selectedTab) {
        0 -> {
          item {
            Text("Operator Verification & Governance", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary)
          }
          items(RoamingRepository.operators, key = { it.operatorId }) { op ->
            Card(
              shape = RoundedCornerShape(14.dp),
              colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
              border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder),
              modifier = Modifier.fillMaxWidth()
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(op.businessName, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                Text("Status: ${op.status} | Lead: ${op.contactLead}", fontSize = 12.sp, color = TextSecondary)
              }
            }
          }
        }
        1 -> {
          item {
            Text("Platform Accommodation Listings", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary)
          }
          items(RoamingRepository.stays, key = { it.id }) { stay ->
            Card(
              shape = RoundedCornerShape(14.dp),
              colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
              border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder),
              modifier = Modifier.fillMaxWidth()
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stay.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                Text("₹${stay.pricePerNightInr}/night • ${stay.city}", fontSize = 12.sp, color = TextSecondary)
              }
            }
          }
        }
        2 -> {
          item {
            Text("Platform Booking & Payment Ledger", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary)
          }
          items(RoamingRepository.bookings, key = { it.bookingId }) { booking ->
            Card(
              shape = RoundedCornerShape(12.dp),
              colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
              border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder),
              modifier = Modifier.fillMaxWidth()
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(booking.itemTitle, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                Text("Amount: ₹${booking.amountPaidInr} • Status: ${booking.status}", fontSize = 12.sp, color = TextSecondary)
              }
            }
          }
        }
        3 -> {
          item {
            Card(
              shape = RoundedCornerShape(14.dp),
              colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
              border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder),
              modifier = Modifier.fillMaxWidth()
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Platform Settings & Audit Trail", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary)
                Text("Default Commission: ${RoamingRepository.platformSettings.defaultCommissionRate}%", fontSize = 12.sp, color = TextSecondary)
              }
            }
          }
        }
      }
    }
  }
}
