package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DirectChatScreen(
  onBack: () -> Unit
) {
  val context = LocalContext.current
  val coroutineScope = rememberCoroutineScope()
  var activeConversationId by remember { mutableStateOf<String?>(null) }
  var searchQuery by remember { mutableStateOf("") }
  var messageInput by remember { mutableStateOf("") }
  var isSendingMessage by remember { mutableStateOf(false) }
  var showNewChatDialog by remember { mutableStateOf(false) }

  var conversations by remember { mutableStateOf<List<DirectConversationItem>>(emptyList()) }
  var isLoadingConversations by remember { mutableStateOf(true) }
  var conversationsError by remember { mutableStateOf<String?>(null) }

  var messagesMap by remember { mutableStateOf<Map<String, List<DirectChatMessage>>>(emptyMap()) }
  var isLoadingMessages by remember { mutableStateOf(false) }
  var messagesError by remember { mutableStateOf<String?>(null) }

  suspend fun refreshConversations(showSpinner: Boolean = true) {
    if (showSpinner) isLoadingConversations = true
    conversationsError = null
    RoamingRepository.fetchConversationsFromBackend()
      .onSuccess { list ->
        conversations = list
      }
      .onFailure { err ->
        conversationsError = err.message ?: "Unable to load direct conversations."
      }
    if (showSpinner) isLoadingConversations = false
  }

  suspend fun refreshMessages(convId: String, showSpinner: Boolean = true) {
    if (convId.startsWith("pending_")) {
      messagesError = null
      isLoadingMessages = false
      return
    }
    if (showSpinner) isLoadingMessages = true
    messagesError = null
    RoamingRepository.fetchConversationMessagesFromBackend(convId)
      .onSuccess { msgs ->
        messagesMap = messagesMap + (convId to msgs)
        conversations = conversations.map { c ->
          if (c.id == convId) {
            c.copy(
              unreadCount = 0,
              lastMessageText = msgs.lastOrNull()?.messageText?.ifBlank { c.lastMessageText } ?: c.lastMessageText
            )
          } else c
        }
      }
      .onFailure { err ->
        messagesError = err.message ?: "Unable to load conversation messages."
      }
    if (showSpinner) isLoadingMessages = false
  }

  BackHandler(enabled = activeConversationId != null || showNewChatDialog) {
    if (showNewChatDialog) {
      showNewChatDialog = false
    } else {
      activeConversationId = null
      coroutineScope.launch { refreshConversations(showSpinner = false) }
    }
  }

  LaunchedEffect(Unit) {
    refreshConversations(showSpinner = true)
    if (!BackendClient.isUsingTestOverride()) {
      while (isActive) {
        delay(8000L)
        if (activeConversationId == null) {
          refreshConversations(showSpinner = false)
        }
      }
    }
  }

  LaunchedEffect(activeConversationId) {
    val convId = activeConversationId ?: return@LaunchedEffect
    refreshMessages(convId, showSpinner = true)
    if (!BackendClient.isUsingTestOverride() && !convId.startsWith("pending_")) {
      while (isActive) {
        delay(8000L)
        refreshMessages(convId, showSpinner = false)
      }
    }
  }

  val activeConv = conversations.find { it.id == activeConversationId }

  if (activeConv != null) {
    val currentMessages = messagesMap[activeConv.id] ?: emptyList()

    Scaffold(
      topBar = {
        TopAppBar(
          title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              if (activeConv.otherUserAvatar.isNotBlank()) {
                AsyncImage(
                  model = activeConv.otherUserAvatar,
                  contentDescription = activeConv.otherUserName,
                  contentScale = ContentScale.Crop,
                  modifier = Modifier.size(36.dp).clip(CircleShape).border(1.dp, TealAccent, CircleShape)
                )
              } else {
                Box(
                  modifier = Modifier.size(36.dp).clip(CircleShape).background(PrimaryTeal.copy(alpha = 0.25f)).border(1.dp, TealAccent, CircleShape),
                  contentAlignment = Alignment.Center
                ) {
                  Text(
                    activeConv.otherUserName.take(1).uppercase().ifBlank { "T" },
                    fontWeight = FontWeight.Bold,
                    color = TealAccent
                  )
                }
              }
              Column {
                Text(activeConv.otherUserName, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                Text("Verified RoamingIQ Traveler", fontSize = 10.5.sp, color = TealAccent)
              }
            }
          },
          navigationIcon = {
            IconButton(
              onClick = {
                activeConversationId = null
                coroutineScope.launch { refreshConversations(showSpinner = false) }
              },
              modifier = Modifier.testTag("chat_back_to_list")
            ) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
          },
          actions = {
            IconButton(
              onClick = { coroutineScope.launch { refreshMessages(activeConv.id, showSpinner = true) } },
              modifier = Modifier.testTag("chat_thread_refresh_button")
            ) {
              Icon(Icons.Default.Refresh, contentDescription = "Refresh Messages", tint = TealAccent)
            }
            IconButton(onClick = {
              coroutineScope.launch {
                val res = RoamingRepository.reportPostWithBackend(
                  postId = activeConv.id,
                  reason = "Safety review requested for direct chat with ${activeConv.otherUserName}",
                  targetType = "CHAT"
                )
                if (res.isSuccess) {
                  Toast.makeText(context, "Conversation reported to safety team", Toast.LENGTH_SHORT).show()
                } else {
                  Toast.makeText(context, res.exceptionOrNull()?.message ?: "Unable to submit safety report.", Toast.LENGTH_SHORT).show()
                }
              }
            }) {
              Icon(Icons.Default.Security, contentDescription = "Report", tint = TextSecondary)
            }
          },
          colors = TopAppBarDefaults.topAppBarColors(containerColor = DarkNavyBg)
        )
      }
    ) { padding ->
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(padding)
          .background(DarkNavyBg)
      ) {
        Surface(
          color = Color(0xFF0F2537),
          modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp)
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Icon(Icons.Default.Lock, contentDescription = null, tint = PrimaryTeal, modifier = Modifier.size(13.dp))
            Text("Private 1-to-1 chat. Never shared with outside parties.", fontSize = 10.5.sp, color = TextSecondary)
          }
        }

        if (isLoadingMessages && currentMessages.isEmpty()) {
          Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = ElectricOrange)
          }
        } else if (messagesError != null && currentMessages.isEmpty()) {
          Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
            Text(messagesError ?: "Unable to load messages.", color = StatusRed, fontSize = 13.sp)
          }
        } else {
          val chatListState = rememberLazyListState()
          LaunchedEffect(currentMessages.size) {
            if (currentMessages.isNotEmpty()) {
              chatListState.scrollToItem(currentMessages.lastIndex)
            }
          }
          LazyColumn(
            state = chatListState,
            modifier = Modifier
              .weight(1f)
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            if (currentMessages.isEmpty()) {
              item {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                  Text("No messages yet. Say hello to ${activeConv.otherUserName}!", fontSize = 12.5.sp, color = TextSecondary)
                }
              }
            }
            items(currentMessages, key = { it.id }) { msg ->
              Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = if (msg.isOutgoing) Alignment.End else Alignment.Start
              ) {
                Surface(
                  shape = RoundedCornerShape(12.dp),
                  color = if (msg.isOutgoing) ElectricOrange else DarkNavySecondary
                ) {
                  Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (msg.mediaUrl.isNotBlank()) {
                      AsyncImage(
                        model = msg.mediaUrl,
                        contentDescription = "Attachment",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(180.dp).clip(RoundedCornerShape(8.dp))
                      )
                    }
                    if (msg.messageText.isNotBlank()) {
                      Text(msg.messageText, fontSize = 13.sp, color = if (msg.isOutgoing) Color.White else TextPrimary)
                    }
                    Row(
                      modifier = Modifier.align(Alignment.End),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                      Text(
                        msg.timestamp,
                        fontSize = 9.sp,
                        color = if (msg.isOutgoing) Color.White.copy(alpha = 0.7f) else TextSecondary
                      )
                      if (msg.isOutgoing) {
                        Icon(
                          if (msg.isRead) Icons.Default.DoneAll else Icons.Default.Check,
                          contentDescription = "Delivery status",
                          tint = if (msg.isRead) TealAccent else Color.White.copy(alpha = 0.7f),
                          modifier = Modifier.size(12.dp)
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }

        Surface(color = DarkNavyCard, modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            OutlinedTextField(
              value = messageInput,
              onValueChange = { messageInput = it },
              placeholder = { Text("Message ${activeConv.otherUserName}...", fontSize = 13.sp, color = TextSecondary) },
              modifier = Modifier.weight(1f).testTag("direct_chat_input"),
              shape = RoundedCornerShape(20.dp),
              singleLine = true
            )

            IconButton(
              onClick = {
                val pendingText = messageInput.trim()
                if (pendingText.isNotBlank() && !isSendingMessage) {
                  isSendingMessage = true
                  coroutineScope.launch {
                    val sendRes = RoamingRepository.sendDirectChatMessageWithBackend(
                      receiverId = activeConv.otherUserId,
                      messageText = pendingText,
                      mediaUrl = null
                    )
                    isSendingMessage = false
                    sendRes.onSuccess { (serverConvId, savedMsg) ->
                      val resolvedConvId = serverConvId.ifBlank { activeConv.id }
                      val existing = messagesMap[resolvedConvId] ?: messagesMap[activeConv.id] ?: emptyList()
                      val updatedMap = messagesMap.toMutableMap()
                      if (activeConv.id != resolvedConvId) {
                        updatedMap.remove(activeConv.id)
                      }
                      updatedMap[resolvedConvId] = existing.filterNot { it.id == savedMsg.id } + savedMsg
                      messagesMap = updatedMap

                      val previewText = savedMsg.messageText.ifBlank { "New message" }
                      conversations = conversations.map { c ->
                        if (c.id == activeConv.id || c.id == resolvedConvId) {
                          c.copy(
                            id = resolvedConvId,
                            lastMessageText = previewText,
                            lastMessageTime = "Just now"
                          )
                        } else {
                          c
                        }
                      }
                      if (activeConversationId != resolvedConvId) {
                        activeConversationId = resolvedConvId
                      }
                      messageInput = ""
                    }.onFailure { err ->
                      Toast.makeText(
                        context,
                        err.message ?: "Unable to send message.",
                        Toast.LENGTH_LONG
                      ).show()
                    }
                  }
                }
              },
              modifier = Modifier.background(ElectricOrange, CircleShape).size(42.dp).testTag("direct_chat_send_button")
            ) {
              if (isSendingMessage) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
              } else {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White, modifier = Modifier.size(18.dp))
              }
            }
          }
        }
      }
    }
  } else {
    val filteredConversations = remember(conversations, searchQuery) {
      val q = searchQuery.trim()
      if (q.isBlank()) conversations
      else conversations.filter {
        it.otherUserName.contains(q, ignoreCase = true) ||
          it.lastMessageText.contains(q, ignoreCase = true)
      }
    }

    Scaffold(
      topBar = {
        TopAppBar(
          title = {
            Column {
              Text("Direct Messages", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = TextPrimary)
              Text("Private 1-to-1 Traveler Conversations", fontSize = 11.sp, color = TextSecondary)
            }
          },
          navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.testTag("chat_list_back")) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
          },
          actions = {
            IconButton(
              onClick = { coroutineScope.launch { refreshConversations(showSpinner = true) } },
              modifier = Modifier.testTag("chat_list_refresh_button")
            ) {
              Icon(Icons.Default.Refresh, contentDescription = "Refresh Conversations", tint = TealAccent)
            }
            IconButton(onClick = { showNewChatDialog = true }, modifier = Modifier.testTag("new_direct_chat_button")) {
              Icon(Icons.Default.PersonAdd, contentDescription = "New Message", tint = ElectricOrange)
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
          OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search travelers or conversations...", color = TextMuted, fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TealAccent) },
            modifier = Modifier.fillMaxWidth().testTag("search_travelers_input"),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
              focusedContainerColor = DarkNavyCard,
              unfocusedContainerColor = DarkNavyCard,
              focusedBorderColor = TealAccent,
              unfocusedBorderColor = CardBorder,
              focusedTextColor = Color.White,
              unfocusedTextColor = Color.White
            )
          )
        }

        if (isLoadingConversations) {
          item {
            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
              CircularProgressIndicator(color = ElectricOrange)
            }
          }
        } else if (conversationsError != null) {
          item {
            Card(
              shape = RoundedCornerShape(12.dp),
              colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
              border = BorderStroke(1.dp, StatusRed.copy(alpha = 0.5f)),
              modifier = Modifier.fillMaxWidth()
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(conversationsError ?: "Unable to load direct conversations.", color = StatusRed, fontSize = 13.sp)
                TextButton(onClick = { coroutineScope.launch { refreshConversations() } }) {
                  Text("Retry", color = ElectricOrange)
                }
              }
            }
          }
        } else if (filteredConversations.isEmpty()) {
          item {
            Card(
              shape = RoundedCornerShape(12.dp),
              colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
              border = BorderStroke(1.dp, CardBorder),
              modifier = Modifier.fillMaxWidth()
            ) {
              Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                Icon(Icons.Default.Forum, contentDescription = null, tint = TealAccent, modifier = Modifier.size(28.dp))
                Text("No conversations yet", fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 14.sp)
                Text(
                  "Tap the + icon above to search verified RoamingIQ travelers and start a private chat.",
                  color = TextSecondary,
                  fontSize = 12.sp
                )
              }
            }
          }
        } else {
          items(filteredConversations, key = { it.id }) { conv ->
            Card(
              shape = RoundedCornerShape(14.dp),
              colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
              border = BorderStroke(1.dp, CardBorder),
              modifier = Modifier
                .fillMaxWidth()
                .clickable { activeConversationId = conv.id }
                .testTag("conv_card_${conv.id}")
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
              ) {
                if (conv.otherUserAvatar.isNotBlank()) {
                  AsyncImage(
                    model = conv.otherUserAvatar,
                    contentDescription = conv.otherUserName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(46.dp).clip(CircleShape).border(1.5.dp, TealAccent, CircleShape)
                  )
                } else {
                  Box(
                    modifier = Modifier.size(46.dp).clip(CircleShape).background(PrimaryTeal.copy(alpha = 0.25f)).border(1.5.dp, TealAccent, CircleShape),
                    contentAlignment = Alignment.Center
                  ) {
                    Text(
                      conv.otherUserName.take(1).uppercase().ifBlank { "T" },
                      fontWeight = FontWeight.Bold,
                      color = TealAccent
                    )
                  }
                }
                Column(modifier = Modifier.weight(1f)) {
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(conv.otherUserName, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = TextPrimary)
                    Text(conv.lastMessageTime, fontSize = 11.sp, color = TextSecondary)
                  }
                  Spacer(modifier = Modifier.height(2.dp))
                  Text(conv.lastMessageText, fontSize = 12.sp, color = TextSecondary, maxLines = 1)
                }
                if (conv.unreadCount > 0) {
                  Badge(containerColor = ElectricOrange) {
                    Text("${conv.unreadCount}", color = Color.White)
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  if (showNewChatDialog) {
    var searchUserInput by remember { mutableStateOf("") }
    var userSearchResults by remember { mutableStateOf<List<BackendChatUserDto>>(emptyList()) }
    var isSearchingUsers by remember { mutableStateOf(false) }
    var searchUsersError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(showNewChatDialog, searchUserInput) {
      isSearchingUsers = true
      searchUsersError = null
      RoamingRepository.searchChatUsersFromBackend(searchUserInput.trim())
        .onSuccess { userSearchResults = it }
        .onFailure { searchUsersError = it.message ?: "Unable to search travelers." }
      isSearchingUsers = false
    }

    AlertDialog(
      onDismissRequest = { showNewChatDialog = false },
      title = { Text("Start Direct Message", fontWeight = FontWeight.Bold, color = Color.White) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Search for verified travelers across RoamingIQ:", fontSize = 12.sp, color = TextSecondary)
          OutlinedTextField(
            value = searchUserInput,
            onValueChange = { searchUserInput = it },
            placeholder = { Text("Enter traveler name...") },
            modifier = Modifier.fillMaxWidth().testTag("new_chat_user_search_input"),
            singleLine = true
          )
          if (isSearchingUsers) {
            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
              CircularProgressIndicator(modifier = Modifier.size(22.dp), color = ElectricOrange, strokeWidth = 2.dp)
            }
          } else if (searchUsersError != null) {
            Text(searchUsersError ?: "Unable to load users.", color = StatusRed, fontSize = 12.sp)
          } else if (userSearchResults.isEmpty()) {
            Text("No matching RoamingIQ travelers found.", color = TextSecondary, fontSize = 12.sp)
          } else {
            userSearchResults.take(8).forEach { user ->
              val displayName = user.full_name.ifBlank { user.email }
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(8.dp))
                  .clickable {
                    val existing = conversations.find { it.otherUserId == user.user_id }
                    if (existing != null) {
                      showNewChatDialog = false
                      activeConversationId = existing.id
                    } else {
                      val pendingId = "pending_${user.user_id}"
                      val newConv = DirectConversationItem(
                        id = pendingId,
                        otherUserId = user.user_id,
                        otherUserName = displayName,
                        otherUserAvatar = user.avatar,
                        lastMessageText = "Start a conversation",
                        lastMessageTime = "",
                        unreadCount = 0
                      )
                      conversations = listOf(newConv) + conversations
                      showNewChatDialog = false
                      activeConversationId = pendingId
                    }
                  }
                  .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
              ) {
                if (user.avatar.isNotBlank()) {
                  AsyncImage(model = user.avatar, contentDescription = displayName, modifier = Modifier.size(36.dp).clip(CircleShape))
                } else {
                  Box(
                    modifier = Modifier.size(36.dp).clip(CircleShape).background(PrimaryTeal.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center
                  ) {
                    Text(displayName.take(1).uppercase().ifBlank { "T" }, fontWeight = FontWeight.Bold, color = TealAccent)
                  }
                }
                Column {
                  Text(displayName, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                  Text("Verified Explorer", fontSize = 10.5.sp, color = TealAccent)
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showNewChatDialog = false }) {
          Text("Close", color = TextSecondary)
        }
      },
      containerColor = DarkNavyCard
    )
  }
}
