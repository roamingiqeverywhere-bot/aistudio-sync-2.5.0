package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.*
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PackagesScreen(
  onBack: () -> Unit,
  onNavigateToBusSearch: () -> Unit = {},
  onNavigateToStaySearch: () -> Unit = {}
) {
  val context = LocalContext.current
  val coroutineScope = rememberCoroutineScope()
  var selectedPackage by remember { mutableStateOf<TravelPackage?>(null) }
  var selectedCategoryFilter by remember { mutableStateOf("All") }
  var searchQuery by remember { mutableStateOf("") }
  var packageDetailTab by remember { mutableIntStateOf(0) }
  var showInvoiceModal by remember { mutableStateOf<PackageInvoice?>(null) }
  var showChatModal by remember { mutableStateOf(false) }
  var chatInputText by remember { mutableStateOf("") }

  val filteredPackages = RoamingRepository.packages.filter { pkg ->
    val matchesCategory = selectedCategoryFilter == "All" || pkg.category.contains(selectedCategoryFilter, ignoreCase = true) || pkg.destination.contains(selectedCategoryFilter, ignoreCase = true)
    val matchesSearch = searchQuery.isBlank() || pkg.title.contains(searchQuery, ignoreCase = true) || pkg.destination.contains(searchQuery, ignoreCase = true)
    matchesCategory && matchesSearch
  }

  if (showInvoiceModal != null) {
    val inv = showInvoiceModal!!
    AlertDialog(
      onDismissRequest = { showInvoiceModal = null },
      title = { Text("Official Tax Invoice", fontWeight = FontWeight.Bold, color = TextPrimary) },
      text = {
        Column(
          modifier = Modifier.fillMaxWidth().heightIn(max = 450.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Text(inv.businessName, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = PrimaryTeal)
          Text(inv.businessAddress, fontSize = 11.sp, color = TextSecondary)
          Divider(color = CardBorder)
          Text("Invoice No: ${inv.invoiceNumber}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
          Text("Booking Ref: ${inv.bookingId}", fontSize = 12.sp, color = TextSecondary)
          Text("Customer: ${inv.customerName}", fontSize = 12.sp, color = TextSecondary)
          Text("Package: ${inv.packageName}", fontSize = 12.sp, color = TextPrimary)
          Divider(color = CardBorder)
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Base Price", fontSize = 12.sp, color = TextSecondary)
            Text("₹${inv.basePriceInr}", fontSize = 12.sp, color = TextPrimary)
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("GST (12% Tax)", fontSize = 12.sp, color = TextSecondary)
            Text("₹${inv.taxAmountInr}", fontSize = 12.sp, color = TextPrimary)
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Platform Fee", fontSize = 12.sp, color = TextSecondary)
            Text("₹${inv.feeAmountInr}", fontSize = 12.sp, color = TextPrimary)
          }
          Divider(color = CardBorder)
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Total Paid", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = PrimaryTeal)
            Text("₹${inv.totalPaidInr}", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = PrimaryTeal)
          }
          Surface(
            color = StatusGreen.copy(alpha = 0.15f),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
          ) {
            Text("Payment Status: ${inv.paymentStatus} (Verified)", color = StatusGreen, fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.padding(8.dp))
          }
        }
      },
      confirmButton = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(
            onClick = { Toast.makeText(context, "PDF Invoice downloaded successfully to Device Storage!", Toast.LENGTH_LONG).show() },
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryTeal)
          ) {
            Icon(Icons.Default.Download, contentDescription = null, tint = DarkNavyBg, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Download PDF", color = DarkNavyBg, fontWeight = FontWeight.Bold, fontSize = 12.sp)
          }
          TextButton(onClick = { showInvoiceModal = null }) { Text("Close") }
        }
      }
    )
  }

  if (selectedPackage != null) {
    val pkg = selectedPackage!!
    val conv = RoamingRepository.supportConversations.find { it.packageId == pkg.id } ?: SupportConversation("conv_${pkg.id}", "user_akash", pkg.id, "Inquiry for ${pkg.title}")

    Scaffold(
      topBar = {
        TopAppBar(
          title = { Text(pkg.title, fontWeight = FontWeight.Bold, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
          navigationIcon = {
            IconButton(onClick = { selectedPackage = null }) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
          },
          colors = TopAppBarDefaults.topAppBarColors(containerColor = DarkNavyBg)
        )
      },
      bottomBar = {
        Surface(
          color = DarkNavySecondary,
          modifier = Modifier.fillMaxWidth()
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column {
              Text("Total per person", fontSize = 11.sp, color = TextSecondary)
              Text("₹${pkg.priceInr}", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = PrimaryTeal)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = { showChatModal = true },
                border = BorderStroke(1.dp, PrimaryTeal),
                shape = RoundedCornerShape(10.dp)
              ) {
                Icon(Icons.Default.Chat, contentDescription = null, tint = PrimaryTeal, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Ask Support", color = PrimaryTeal, fontSize = 12.sp)
              }
              Button(
                onClick = {
                  val bookingId = "RIQ${(100000..999999).random()}"
                  val booking = BookingRecord(
                    bookingId = bookingId,
                    userId = FirestoreRepository.getCurrentUserId() ?: "user_akash",
                    itemTitle = pkg.title,
                    category = "PACKAGE",
                    amountPaidInr = pkg.priceInr,
                    status = "CONFIRMED",
                    date = "2026-12-05",
                    referenceNumber = "REF-PKG-${(100..999).random()}",
                    operatorId = "op_packages",
                    datesSubtitle = "${pkg.durationDays} Days • ${pkg.destination}",
                    guestName = "Akash Wanve"
                  )
                  RoamingRepository.addBooking(booking)
                  val inv = RoamingRepository.generateInvoiceForBooking(bookingId, "Akash Wanve", pkg.title, pkg.priceInr)
                  coroutineScope.launch {
                    FirestoreRepository.saveBookingToFirestore(booking)
                  }
                  Toast.makeText(context, "Package Booked! Invoice Generated: ${inv.invoiceNumber}", Toast.LENGTH_LONG).show()
                  showInvoiceModal = inv
                },
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryTeal),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(48.dp).testTag("book_package_confirm")
              ) {
                Text("Book & Invoice", color = DarkNavyBg, fontWeight = FontWeight.Bold, fontSize = 14.sp)
              }
            }
          }
        }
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
          Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
            modifier = Modifier.fillMaxWidth().height(220.dp)
          ) {
            AsyncImage(
              model = pkg.imageUrl,
              contentDescription = pkg.title,
              contentScale = ContentScale.Crop,
              modifier = Modifier.fillMaxSize()
            )
          }
        }
        item {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(pkg.title, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = TextPrimary)
            Text("₹${pkg.priceInr} / person • ${pkg.durationDays} Days / ${pkg.durationDays - 1} Nights", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = PrimaryTeal)
            Text("Destination: ${pkg.destination} | Organizer: ${pkg.organizer}", fontSize = 13.sp, color = TextSecondary)
          }
        }
        // Cross-selling row
        item {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = onNavigateToBusSearch,
              modifier = Modifier.weight(1f),
              border = BorderStroke(1.dp, CardBorder),
              shape = RoundedCornerShape(8.dp)
            ) {
              Icon(Icons.Default.DirectionsBus, contentDescription = null, tint = PrimaryTeal, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Book a Bus", color = TextPrimary, fontSize = 11.sp)
            }
            OutlinedButton(
              onClick = onNavigateToStaySearch,
              modifier = Modifier.weight(1f),
              border = BorderStroke(1.dp, CardBorder),
              shape = RoundedCornerShape(8.dp)
            ) {
              Icon(Icons.Default.Hotel, contentDescription = null, tint = PrimaryTeal, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Find Stay", color = TextPrimary, fontSize = 11.sp)
            }
          }
        }
        item {
          TabRow(
            selectedTabIndex = packageDetailTab,
            containerColor = DarkNavySecondary,
            contentColor = PrimaryTeal
          ) {
            listOf("Itinerary", "Inclusions", "Guide", "Policies").forEachIndexed { idx, label ->
              Tab(
                selected = packageDetailTab == idx,
                onClick = { packageDetailTab = idx },
                text = { Text(label, fontWeight = FontWeight.SemiBold, fontSize = 12.sp) }
              )
            }
          }
        }
        when (packageDetailTab) {
          0 -> {
            items(pkg.itineraryItems) { item ->
              Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
                modifier = Modifier.fillMaxWidth()
              ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Day ${item.dayNumber}: ${item.title}", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = PrimaryTeal)
                    Text(item.startTime, fontSize = 11.sp, color = TextSecondary)
                  }
                  Text(item.description, fontSize = 12.sp, color = TextPrimary)
                  Text("Location: ${item.location} (${item.duration})", fontSize = 11.sp, color = TextSecondary)
                }
              }
            }
          }
          1 -> {
            item {
              Text("Inclusions", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = PrimaryTeal)
            }
            items(pkg.inclusions) { inc ->
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = PrimaryTeal, modifier = Modifier.size(16.dp))
                Text(inc, fontSize = 12.sp, color = TextPrimary)
              }
            }
            item {
              Spacer(modifier = Modifier.height(4.dp))
              Text("Exclusions", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = MaterialTheme.colorScheme.error)
            }
            items(pkg.exclusions) { exc ->
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Cancel, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                Text(exc, fontSize = 12.sp, color = TextSecondary)
              }
            }
          }
          2 -> {
            item {
              Text("Key Attractions & Places", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = PrimaryTeal)
            }
            items(pkg.attractions) { attr ->
              Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = DarkNavyCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Text(attr.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                  Text(attr.description, fontSize = 11.sp, color = TextSecondary)
                }
              }
            }
            item {
              Text("Recommended Restaurants", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = PrimaryTeal)
            }
            items(pkg.restaurants) { rest ->
              Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = DarkNavyCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Text(rest.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                  Text("${rest.cuisine} • ${rest.priceRange} • ${rest.description}", fontSize = 11.sp, color = TextSecondary)
                }
              }
            }
          }
          3 -> {
            item {
              Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = DarkNavyCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  Text("Cancellation & Refund Policy", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = PrimaryTeal)
                  Text(pkg.cancellationPolicy, fontSize = 12.sp, color = TextPrimary)
                }
              }
            }
          }
        }
      }
    }

    if (showChatModal) {
      AlertDialog(
        onDismissRequest = { showChatModal = false },
        title = { Text("Support & Inquiries Chat", fontWeight = FontWeight.Bold) },
        text = {
          Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 350.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            LazyColumn(
              modifier = Modifier.weight(1f).fillMaxWidth(),
              verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              items(conv.messages) { msg ->
                Card(
                  shape = RoundedCornerShape(8.dp),
                  colors = CardDefaults.cardColors(containerColor = if (msg.isAdmin) DarkNavySecondary else DarkNavyCard),
                  modifier = Modifier.fillMaxWidth()
                ) {
                  Column(modifier = Modifier.padding(10.dp)) {
                    Text(msg.senderName, fontSize = 10.sp, color = PrimaryTeal, fontWeight = FontWeight.Bold)
                    Text(msg.text, fontSize = 12.sp, color = TextPrimary)
                  }
                }
              }
            }
            OutlinedTextField(
              value = chatInputText,
              onValueChange = { chatInputText = it },
              placeholder = { Text("Ask a question...") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth()
            )
          }
        },
        confirmButton = {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = {
                if (chatInputText.isNotBlank()) {
                  RoamingRepository.addSupportMessage(conv.conversationId, "Akash Wanve", chatInputText, false)
                  chatInputText = ""
                  Toast.makeText(context, "Message sent to support!", Toast.LENGTH_SHORT).show()
                }
              },
              colors = ButtonDefaults.buttonColors(containerColor = PrimaryTeal)
            ) {
              Text("Send", color = DarkNavyBg, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = { showChatModal = false }) { Text("Close") }
          }
        }
      )
    }

  } else {
    Scaffold(
      topBar = {
        TopAppBar(
          title = { Text("Explore Packages & Experiences", fontWeight = FontWeight.Bold, color = TextPrimary) },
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
          OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search packages or destinations (e.g., Goa)...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = PrimaryTeal) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
          )
        }
        item {
          val categories = listOf("All", "Adventure", "Trekking", "Water Sports", "Beaches", "Historical & Heritage", "Romantic Getaways")
          LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(categories) { cat ->
              val isSelected = selectedCategoryFilter == cat
              FilterChip(
                selected = isSelected,
                onClick = { selectedCategoryFilter = cat },
                label = { Text(cat) },
                colors = FilterChipDefaults.filterChipColors(
                  selectedContainerColor = PrimaryTeal,
                  selectedLabelColor = DarkNavyBg
                )
              )
            }
          }
        }
        items(filteredPackages) { pkg ->
          Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
            modifier = Modifier
              .fillMaxWidth()
              .clickable { selectedPackage = pkg }
              .testTag("package_card_${pkg.id}")
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically
            ) {
              AsyncImage(
                model = pkg.imageUrl,
                contentDescription = pkg.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                  .width(130.dp)
                  .height(120.dp)
                  .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
              )
              Column(
                modifier = Modifier.padding(12.dp).weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
              ) {
                Text(pkg.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                Text("${pkg.durationDays}D / ${pkg.durationDays - 1}N • ${pkg.destination}", fontSize = 12.sp, color = TextSecondary)
                Text("₹${pkg.priceInr} / person", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = PrimaryTeal)
              }
            }
          }
        }
      }
    }
  }
}
