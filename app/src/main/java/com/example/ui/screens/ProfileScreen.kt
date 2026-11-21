package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AppEnvironment
import com.example.data.FirestoreRepository
import com.example.data.RoamingRepository
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
  onBack: () -> Unit,
  onNavigateToHome: () -> Unit,
  onNavigateToExplore: () -> Unit,
  onNavigateToPlan: () -> Unit,
  onNavigateToCommunity: () -> Unit = {},
  onNavigateToTrips: () -> Unit,
  onNavigateToMembership: () -> Unit = {},
  onNavigateToSupport: () -> Unit = {},
  onLogout: () -> Unit
) {
  val context = LocalContext.current
  val activeEnv by RoamingRepository.activeEnvironmentFlow.collectAsState()
  val sessionUser = RoamingRepository.currentSessionUser
  val userId = sessionUser?.userId ?: "guest_traveler"
  val userEmail = sessionUser?.email ?: "traveler@roamingiq.in"
  val authName = sessionUser?.displayName

  var profileData by remember(userId) { mutableStateOf(RoamingRepository.getUserProfile(userId, userEmail, authName)) }
  var userStats by remember(userId) { mutableStateOf(RoamingRepository.getUserStats(userId)) }

  var showEditProfileDialog by remember { mutableStateOf(false) }
  var editDisplayName by remember { mutableStateOf(profileData.displayName) }
  var editUsername by remember { mutableStateOf(profileData.username) }
  var editBio by remember { mutableStateOf(profileData.bio) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("My Profile", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color.White)
            Text("RoamingIQ Member", fontSize = 12.sp, color = TextSecondary)
          }
        },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("profile_back_button")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
          }
        },
        actions = {
          IconButton(
            onClick = {
              editDisplayName = profileData.displayName
              editUsername = profileData.username
              editBio = profileData.bio
              showEditProfileDialog = true
            },
            modifier = Modifier.testTag("edit_profile_button")
          ) {
            Icon(Icons.Default.Edit, contentDescription = "Edit Profile", tint = TealAccent)
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MidnightBg)
      )
    },
    bottomBar = {
      RoamingBottomNavigationBar(
        currentTab = RoamingNavTab.PROFILE,
        onNavigateToHome = onNavigateToHome,
        onNavigateToExplore = onNavigateToExplore,
        onNavigateToPlan = onNavigateToPlan,
        onNavigateToCommunity = onNavigateToCommunity,
        onNavigateToTrips = onNavigateToTrips,
        onNavigateToProfile = {}
      )
    }
  ) { padding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding)
        .background(MidnightBg),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
      item {
        EnvironmentStatusBanner(environment = activeEnv)
      }
      // User Profile Header Card (display-only avatar — no user-generated media upload controls)
      item {
        Card(
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.cardColors(containerColor = MidnightCardElevated),
          border = BorderStroke(1.dp, BorderMidnight),
          modifier = Modifier.fillMaxWidth()
        ) {
          Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Box(
              modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(MidnightBg)
                .border(1.dp, TealAccent, CircleShape)
                .testTag("profile_avatar_display"),
              contentAlignment = Alignment.Center
            ) {
              if (profileData.photoUrl.isNotBlank()) {
                coil.compose.AsyncImage(
                  model = profileData.photoUrl,
                  contentDescription = "Profile Avatar",
                  modifier = Modifier.fillMaxSize(),
                  contentScale = ContentScale.Crop
                )
              } else {
                val initials = profileData.displayName.split(" ").mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString("").uppercase().ifBlank { "TR" }
                Text(initials, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TealAccent)
              }
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(profileData.displayName, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Color.White)
              Text(profileData.email, fontSize = 13.sp, color = TextSecondary)
              Spacer(modifier = Modifier.height(2.dp))
              Text(profileData.bio, fontSize = 11.sp, color = TextMuted, maxLines = 2)
              Spacer(modifier = Modifier.height(6.dp))
              val profileHealth by com.example.data.BackendClient.gatewayHealthSnapshotFlow.collectAsState()
              val profileConfigVersion by com.example.data.BackendClient.gatewayConfigVersionFlow.collectAsState()
              val isProfileAuth by RoamingRepository.isBackendAuthenticatedFlow.collectAsState()
              val profileDisplayState = remember(activeEnv, profileHealth, profileConfigVersion, isProfileAuth) {
                com.example.data.resolveEnvironmentDisplayState(
                  environment = activeEnv,
                  isEndpointConfigured = com.example.data.BackendClient.isBackendEndpointConfigured(activeEnv),
                  healthResult = com.example.data.BackendClient.getRemoteHealthStatus(activeEnv),
                  isAuthenticated = isProfileAuth
                )
              }
              val profileBadgeText = when (activeEnv) {
                AppEnvironment.DEMO -> "Demo Explorer (Simulated • Not Real Auth) • ${profileData.username}"
                AppEnvironment.PREVIEW -> "Preview Sandbox (${if (isProfileAuth) "Preview Session" else "Unauthenticated"}) • ${profileData.username}"
                AppEnvironment.PRODUCTION -> when {
                  profileDisplayState.isProductionVerified -> "Production Verified Traveler • ${profileData.username}"
                  profileDisplayState.isBackendUnavailable -> "Production (Backend Unavailable) • ${profileData.username}"
                  else -> "Production (Unverified Session) • ${profileData.username}"
                }
              }
              val profileBadgeColor = when {
                profileDisplayState.isProductionVerified -> TealAccent
                profileDisplayState.isBackendUnavailable -> StatusRed
                else -> RoamingOrange
              }
              Surface(
                color = profileBadgeColor.copy(alpha = 0.15f),
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, profileBadgeColor.copy(alpha = 0.6f)),
                modifier = Modifier.testTag("profile_environment_status_chip")
              ) {
                Text(
                  profileBadgeText,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                  fontSize = 10.sp,
                  fontWeight = FontWeight.SemiBold,
                  color = profileBadgeColor
                )
              }
            }
          }
        }
      }

      // Dynamic Authenticated User Statistics Card
      item {
        Card(
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.cardColors(containerColor = MidnightCardElevated),
          border = BorderStroke(1.dp, BorderMidnight),
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Your Travel & Activity Statistics", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.White)
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceAround
            ) {
              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${userStats.tripsTaken}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("Trips Taken", fontSize = 11.sp, color = TextSecondary)
              }
              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${userStats.upcomingTrips}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TealAccent)
                Text("Upcoming", fontSize = 11.sp, color = TextSecondary)
              }
              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("₹${userStats.savedTotalInr}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = ElectricOrange)
                Text("Saved Total", fontSize = 11.sp, color = TextSecondary)
              }
            }
            HorizontalDivider(color = BorderMidnight, thickness = 1.dp)
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceAround
            ) {
              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${userStats.activeBookings}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("Active Bookings", fontSize = 11.sp, color = TextSecondary)
              }
              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${userStats.savedItineraries}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TealAccent)
                Text("Saved Plans", fontSize = 11.sp, color = TextSecondary)
              }
              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${userStats.communityPosts}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AccentGold)
                Text("Community Posts", fontSize = 11.sp, color = TextSecondary)
              }
            }
          }
        }
      }

      // Membership & Trip Credit Dashboard Card
      item {
        val memberships by RoamingRepository.customerMembershipsFlow.collectAsState()
        val userMemberships = memberships.filter { it.userId == userId }
        val activeMem = userMemberships.find { it.status == "ACTIVE" }
        val userWallet = RoamingRepository.getTripCreditWallet(userId)
        val userInvoices by RoamingRepository.membershipInvoicesFlow.collectAsState()
        val filteredInvoices = userInvoices.filter { it.userId == userId }
        var showInvoicesModal by remember { mutableStateOf(false) }

        val hasLifetimeLibrary = RoamingRepository.itineraryAccessEntitlements.any { it.userId == userId && it.accessType == "LIFETIME_ANNUAL" && it.isActive } ||
          userMemberships.any { it.hasLifetimeLibraryEntitlement }

        Card(
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.cardColors(containerColor = MidnightCardElevated),
          border = BorderStroke(1.dp, if (activeMem != null) TealAccent else BorderMidnight),
          modifier = Modifier.fillMaxWidth().testTag("membership_dashboard_card")
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CardMembership, contentDescription = null, tint = ElectricOrange, modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("RoamingIQ Membership", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White)
              }

              Surface(
                shape = RoundedCornerShape(6.dp),
                color = when {
                  activeMem != null -> StatusGreen.copy(alpha = 0.2f)
                  hasLifetimeLibrary -> AccentGold.copy(alpha = 0.2f)
                  else -> TextMuted.copy(alpha = 0.2f)
                }
              ) {
                Text(
                  when {
                    activeMem != null -> activeMem.status
                    hasLifetimeLibrary -> "LIFETIME_LIBRARY_ACCESS"
                    else -> "NO ACTIVE PLAN"
                  },
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Bold,
                  color = when {
                    activeMem != null -> StatusGreen
                    hasLifetimeLibrary -> AccentGold
                    else -> TextSecondary
                  },
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
              }
            }

            if (activeMem != null) {
              Text(activeMem.planName, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TealAccent)
              Text("Valid from ${activeMem.startDate} until ${activeMem.expiryDate}", fontSize = 12.sp, color = TextSecondary)
            } else if (hasLifetimeLibrary) {
              Text("Lifetime Itinerary Library Entitlement", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = AccentGold)
              Text("Permanent access to all curated destination guides preserved from Annual Membership.", fontSize = 12.sp, color = TextSecondary)
            } else {
              Text("Standard Traveler (Free Tier)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
              Text("Subscribe to a membership to unlock full itinerary access & custom trip planning credits.", fontSize = 12.sp, color = TextSecondary)
            }

            if (hasLifetimeLibrary && activeMem != null) {
              Surface(shape = RoundedCornerShape(6.dp), color = AccentGold.copy(alpha = 0.15f)) {
                Text(
                  "★ Includes Permanent Lifetime Itinerary Library Entitlement",
                  fontSize = 11.sp,
                  color = AccentGold,
                  fontWeight = FontWeight.SemiBold,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
              }
            }

            HorizontalDivider(color = BorderMidnight, thickness = 1.dp)

            // Trip Credit Wallet Overview
            Text("Trip Credit Wallet", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.White)
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceAround
            ) {
              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${userWallet.availableCredits}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TealAccent)
                Text("Available Credits", fontSize = 11.sp, color = TextSecondary)
              }
              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${userWallet.usedCredits}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("Used Credits", fontSize = 11.sp, color = TextSecondary)
              }
              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${userWallet.totalCreditsGranted}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = ElectricOrange)
                Text("Total Granted", fontSize = 11.sp, color = TextSecondary)
              }
            }
            Text("Trip credits cover customized trip-planning services with travel consultants.", fontSize = 10.sp, color = TextMuted)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              Button(
                onClick = onNavigateToMembership,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricOrange),
                modifier = Modifier.weight(1f).testTag("profile_upgrade_membership_button")
              ) {
                Text(if (activeMem != null) "Upgrade / Renew" else "View Plans", fontWeight = FontWeight.Bold, fontSize = 12.sp)
              }

              OutlinedButton(
                onClick = { showInvoicesModal = true },
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, BorderMidnight),
                modifier = Modifier.weight(1f).testTag("profile_invoices_button")
              ) {
                Icon(Icons.Default.Receipt, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Invoices", fontSize = 12.sp, color = TextPrimary)
              }
            }
          }
        }

        if (showInvoicesModal) {
          AlertDialog(
            onDismissRequest = { showInvoicesModal = false },
            title = { Text("Membership Invoices & Payments", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
              Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.heightIn(max = 400.dp)) {
                if (filteredInvoices.isEmpty()) {
                  Text("No membership invoices found for your account.", fontSize = 13.sp, color = TextSecondary)
                } else {
                  filteredInvoices.forEach { inv ->
                    Card(shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MidnightCardElevated)) {
                      Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                          Text(inv.invoiceNumber, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TealAccent)
                          Text("₹${inv.amountInr}", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = ElectricOrange)
                        }
                        Text("Plan: ${inv.planName} • Date: ${inv.dateIssued}", fontSize = 11.sp, color = TextSecondary)
                        Text("Status: ${inv.status}", fontSize = 10.sp, color = StatusGreen, fontWeight = FontWeight.SemiBold)
                      }
                    }
                  }
                }
              }
            },
            confirmButton = {
              TextButton(onClick = { showInvoicesModal = false }) { Text("Close") }
            }
          )
        }
      }

      // Main Grouped Menu Card
      item {
        Card(
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.cardColors(containerColor = MidnightCardElevated),
          border = BorderStroke(1.dp, BorderMidnight),
          modifier = Modifier.fillMaxWidth()
        ) {
          Column {
            ProfileMenuRow(
              icon = Icons.Default.ConfirmationNumber,
              title = "My Trips & Bookings",
              subtitle = "View current, past and requested trips",
              badge = "${userStats.activeBookings}",
              badgeColor = Color(0xFF10B981),
              onClick = onNavigateToTrips
            )
            HorizontalDivider(color = BorderMidnight, thickness = 1.dp)
            ProfileMenuRow(
              icon = Icons.Default.AutoAwesome,
              title = "AI Itineraries",
              subtitle = "Saved plans and custom trip requests",
              badge = "${userStats.savedItineraries}",
              badgeColor = TealAccent,
              onClick = onNavigateToPlan
            )
            HorizontalDivider(color = BorderMidnight, thickness = 1.dp)
            ProfileMenuRow(
              icon = Icons.Default.HelpOutline,
              title = "Help & 24/7 Support",
              subtitle = "FAQs and support helpline",
              onClick = onNavigateToSupport
            )
          }
        }
      }

      // Logout Card
      item {
        Card(
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.cardColors(containerColor = MidnightCardElevated),
          border = BorderStroke(1.dp, BorderMidnight),
          modifier = Modifier
            .fillMaxWidth()
            .clickable {
              RoamingRepository.logout()
              Toast.makeText(context, "Logged out successfully", Toast.LENGTH_SHORT).show()
              onLogout()
            }
            .testTag("logout_button")
        ) {
          Row(
            modifier = Modifier.padding(16.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Logout", tint = StatusRed)
            Spacer(modifier = Modifier.width(16.dp))
            Text(
              "Log Out",
              fontWeight = FontWeight.SemiBold,
              fontSize = 15.sp,
              color = StatusRed
            )
          }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Column(
          modifier = Modifier.fillMaxWidth(),
          horizontalAlignment = Alignment.CenterHorizontally
        ) {
          Text(
            "RoamingIQ v${com.example.BuildConfig.VERSION_NAME} (Build ${com.example.BuildConfig.VERSION_CODE})",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = TealAccent
          )
          Spacer(modifier = Modifier.height(2.dp))
          Text(
            "One App. Every Journey.",
            fontSize = 11.sp,
            color = TextSecondary
          )
        }
        Spacer(modifier = Modifier.height(24.dp))
      }
    }
  }

  val profileScope = rememberCoroutineScope()

  if (showEditProfileDialog) {
    AlertDialog(
      onDismissRequest = { showEditProfileDialog = false },
      title = { Text("Edit Profile", color = Color.White) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = editDisplayName,
            onValueChange = { editDisplayName = it },
            label = { Text("Display Name") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
          )
          OutlinedTextField(
            value = editUsername,
            onValueChange = { editUsername = it },
            label = { Text("Username (@handle)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
          )
          OutlinedTextField(
            value = editBio,
            onValueChange = { editBio = it },
            label = { Text("Bio / Tagline") },
            modifier = Modifier.fillMaxWidth()
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (RoamingRepository.activeEnvironment == AppEnvironment.DEMO) {
              RoamingRepository.updateUserProfile(userId, editDisplayName, editUsername, editBio)
              profileData = RoamingRepository.getUserProfile(userId, userEmail, authName)
              showEditProfileDialog = false
              Toast.makeText(context, "Demo simulation: profile updated for this session only.", Toast.LENGTH_SHORT).show()
            } else {
              profileScope.launch {
                RoamingRepository.updateUserProfileWithBackend(
                  fullName = editDisplayName,
                  bio = editBio,
                  avatarUrl = profileData.photoUrl.takeIf { it.startsWith("https://") }
                ).onSuccess {
                  RoamingRepository.updateUserProfile(userId, editDisplayName, editUsername, editBio)
                  profileData = RoamingRepository.getUserProfile(userId, userEmail, authName)
                  showEditProfileDialog = false
                  Toast.makeText(context, "Profile updated on backend!", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                  Toast.makeText(context, err.message ?: "Unable to update profile on backend.", Toast.LENGTH_LONG).show()
                }
              }
            }
          },
          colors = ButtonDefaults.buttonColors(containerColor = ElectricOrange),
          modifier = Modifier.testTag("save_profile_button")
        ) {
          Text("Save", color = Color.White, fontWeight = FontWeight.Bold)
        }
      },
      dismissButton = {
        TextButton(onClick = { showEditProfileDialog = false }) {
          Text("Cancel", color = TextSecondary)
        }
      },
      containerColor = MidnightCardElevated
    )
  }
}

@Composable
fun ProfileMenuRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  badge: String? = null,
  badgeColor: Color = Color(0xFF10B981),
  onClick: () -> Unit
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick)
      .padding(horizontal = 16.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Icon(icon, contentDescription = null, tint = TealAccent, modifier = Modifier.size(24.dp))
    Spacer(modifier = Modifier.width(14.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Color.White)
      Text(subtitle, fontSize = 12.sp, color = TextSecondary)
    }
    if (badge != null && badge != "0") {
      Surface(
        color = badgeColor.copy(alpha = 0.15f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, badgeColor),
        modifier = Modifier.padding(end = 8.dp)
      ) {
        Text(
          badge,
          modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
          fontSize = 10.sp,
          fontWeight = FontWeight.Bold,
          color = badgeColor
        )
      }
    }
    Icon(
      Icons.AutoMirrored.Filled.ArrowForwardIos,
      contentDescription = null,
      tint = TextMuted,
      modifier = Modifier.size(12.dp)
    )
  }
}
