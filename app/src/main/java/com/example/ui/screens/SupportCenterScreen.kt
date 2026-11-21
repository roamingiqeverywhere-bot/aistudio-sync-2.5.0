package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.RoamingRepository
import com.example.data.SupportConversation
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupportCenterScreen(
  onBack: () -> Unit
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  var threads by remember { mutableStateOf<List<SupportConversation>>(emptyList()) }
  var isLoading by remember { mutableStateOf(true) }
  var errorMessage by remember { mutableStateOf<String?>(null) }

  var activeThread by remember { mutableStateOf<SupportConversation?>(null) }
  var showCreateDialog by remember { mutableStateOf(false) }

  var newSubject by remember { mutableStateOf("") }
  var newCategory by remember { mutableStateOf("GENERAL") }
  var newMessage by remember { mutableStateOf("") }
  var isCreating by remember { mutableStateOf(false) }

  BackHandler(enabled = activeThread != null || showCreateDialog) {
    when {
      showCreateDialog -> showCreateDialog = false
      activeThread != null -> activeThread = null
    }
  }

  suspend fun refreshThreads() {
    isLoading = true
    errorMessage = null
    RoamingRepository.fetchSupportThreadsFromBackend()
      .onSuccess { list ->
        threads = list
      }
      .onFailure { err ->
        errorMessage = err.message ?: "Unable to load your support conversations."
      }
    isLoading = false
  }

  LaunchedEffect(Unit) {
    refreshThreads()
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("Customer Support", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = TextPrimary)
            Text("Direct Assistance with RoamingIQ Team", fontSize = 11.sp, color = TextSecondary)
          }
        },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("support_center_back_button")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
          }
        },
        actions = {
          IconButton(
            onClick = { scope.launch { refreshThreads() } },
            modifier = Modifier.testTag("support_inbox_refresh_button")
          ) {
            Icon(Icons.Default.Refresh, contentDescription = "Refresh Support Threads", tint = TealAccent)
          }
          IconButton(
            onClick = { showCreateDialog = true },
            modifier = Modifier.testTag("new_support_thread_button")
          ) {
            Icon(Icons.Default.Add, contentDescription = "New Support Request", tint = ElectricOrange)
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
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      item {
        Card(
          shape = RoundedCornerShape(14.dp),
          colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
          border = BorderStroke(1.dp, PrimaryTeal.copy(alpha = 0.45f)),
          modifier = Modifier.fillMaxWidth()
        ) {
          Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            Icon(
              Icons.Default.SupportAgent,
              contentDescription = null,
              tint = PrimaryTeal,
              modifier = Modifier.size(30.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
              Text("Need help with a booking or trip?", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
              Text(
                "Create a verified support request below. All messages are saved to your account and answered by our support team.",
                fontSize = 11.5.sp,
                color = TextSecondary
              )
            }
            Button(
              onClick = { showCreateDialog = true },
              colors = ButtonDefaults.buttonColors(containerColor = ElectricOrange),
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.testTag("support_center_start_request_button")
            ) {
              Text("New", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.White)
            }
          }
        }
      }

      if (isLoading && threads.isEmpty()) {
        item {
          Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
            contentAlignment = Alignment.Center
          ) {
            CircularProgressIndicator(color = ElectricOrange)
          }
        }
      } else if (errorMessage != null && threads.isEmpty()) {
        item {
          Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
            border = BorderStroke(1.dp, StatusRed.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth().testTag("support_inbox_error_card")
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(errorMessage ?: "Unable to load support threads.", color = StatusRed, fontSize = 13.sp)
              TextButton(
                onClick = { scope.launch { refreshThreads() } },
                modifier = Modifier.testTag("support_inbox_retry_button")
              ) {
                Text("Retry", color = ElectricOrange, fontWeight = FontWeight.Bold)
              }
            }
          }
        }
      } else if (threads.isEmpty()) {
        item {
          Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth().testTag("support_inbox_empty_card")
          ) {
            Column(
              modifier = Modifier.padding(20.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Icon(Icons.Default.SupportAgent, contentDescription = null, tint = TealAccent, modifier = Modifier.size(32.dp))
              Text("No support requests yet", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
              Text(
                "Tap New above to contact RoamingIQ Support. Your conversation history will remain available here whenever you reopen the app.",
                fontSize = 12.sp,
                color = TextSecondary
              )
            }
          }
        }
      } else {
        items(threads, key = { it.conversationId }) { thread ->
          val statusColor = when (thread.status.uppercase()) {
            "RESOLVED" -> StatusGreen
            "CLOSED" -> StatusRed
            "WAITING_FOR_CUSTOMER" -> ElectricOrange
            else -> PrimaryTeal
          }
          Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier
              .fillMaxWidth()
              .clickable { activeThread = thread }
              .testTag("support_thread_card_${thread.conversationId}")
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text(
                  thread.subject,
                  fontWeight = FontWeight.Bold,
                  fontSize = 14.sp,
                  color = TextPrimary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(color = statusColor.copy(alpha = 0.16f), shape = RoundedCornerShape(6.dp)) {
                  Text(
                    thread.status,
                    color = statusColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                  )
                }
              }
              val countLabel = maxOf(thread.messageCount, thread.messages.size)
              val preview = thread.messages.lastOrNull { !it.isPrivateNote }?.text
                ?: if (countLabel > 0) "$countLabel message(s) • Tap to view conversation" else "Tap to view conversation"
              Text(preview, fontSize = 12.sp, color = TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
              Text("Ticket Ref: ${thread.conversationId}", fontSize = 10.5.sp, color = TextMuted)
            }
          }
        }
      }
    }
  }

  if (showCreateDialog) {
    val categories = listOf("GENERAL", "BOOKING", "PACKAGE", "CUSTOM_TRIP", "PAYMENT")
    AlertDialog(
      onDismissRequest = { if (!isCreating) showCreateDialog = false },
      containerColor = DarkNavyCard,
      title = { Text("New Support Request", fontWeight = FontWeight.Bold, color = TextPrimary) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Select topic and describe how we can help:", fontSize = 12.sp, color = TextSecondary)
          LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(categories) { cat ->
              FilterChip(
                selected = newCategory == cat,
                onClick = { newCategory = cat },
                label = { Text(cat.replace("_", " "), fontSize = 10.sp) }
              )
            }
          }
          OutlinedTextField(
            value = newSubject,
            onValueChange = { newSubject = it },
            label = { Text("Subject") },
            placeholder = { Text("e.g. Pickup timing or booking question") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("new_support_subject_input")
          )
          OutlinedTextField(
            value = newMessage,
            onValueChange = { newMessage = it },
            label = { Text("Message") },
            placeholder = { Text("Describe your question in detail...") },
            minLines = 3,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth().testTag("new_support_message_input")
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            val subjectTrim = newSubject.trim()
            val messageTrim = newMessage.trim()
            if (subjectTrim.isBlank() || messageTrim.isBlank()) {
              Toast.makeText(context, "Please enter both subject and message.", Toast.LENGTH_SHORT).show()
            } else if (!isCreating) {
              isCreating = true
              scope.launch {
                val res = RoamingRepository.createSupportThreadWithBackend(
                  subject = subjectTrim,
                  message = messageTrim,
                  category = newCategory
                )
                isCreating = false
                res.onSuccess { created ->
                  newSubject = ""
                  newMessage = ""
                  showCreateDialog = false
                  threads = listOf(created) + threads.filterNot { it.conversationId == created.conversationId }
                  activeThread = created
                  android.os.Handler(android.os.Looper.getMainLooper()).post {
                    Toast.makeText(context, "Support ticket created (${created.conversationId})", Toast.LENGTH_SHORT).show()
                  }
                }.onFailure { err ->
                  android.os.Handler(android.os.Looper.getMainLooper()).post {
                    Toast.makeText(context, err.message ?: "Unable to create support request.", Toast.LENGTH_LONG).show()
                  }
                }
              }
            }
          },
          enabled = !isCreating,
          colors = ButtonDefaults.buttonColors(containerColor = ElectricOrange),
          modifier = Modifier.testTag("submit_new_support_thread_button")
        ) {
          if (isCreating) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
          } else {
            Text("Submit Request", color = Color.White, fontWeight = FontWeight.Bold)
          }
        }
      },
      dismissButton = {
        TextButton(onClick = { showCreateDialog = false }, enabled = !isCreating) {
          Text("Cancel", color = TextSecondary)
        }
      }
    )
  }

  activeThread?.let { current ->
    SupportChatDialog(
      conversation = current,
      actorRole = "CUSTOMER",
      onDismiss = {
        activeThread = null
        scope.launch { refreshThreads() }
      }
    )
  }
}
