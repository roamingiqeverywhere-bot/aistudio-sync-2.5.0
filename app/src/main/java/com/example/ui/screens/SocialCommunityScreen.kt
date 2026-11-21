package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SocialCommunityScreen(
  onBack: () -> Unit,
  onNavigateToGroupTrip: (String) -> Unit = {},
  onNavigateToTravellerProfile: (String) -> Unit = {},
  onNavigateToHome: () -> Unit = {},
  onNavigateToExplore: () -> Unit = {},
  onNavigateToPlan: () -> Unit = {},
  onNavigateToTrips: () -> Unit = {},
  onNavigateToProfile: () -> Unit = {}
) {
  ComingSoonModuleScreen(
    moduleKey = "community",
    title = "Traveler Community",
    subtitle = "Verified Traveler Stories & Group Spaces",
    description = "The RoamingIQ Traveler Community is launching soon. Connect with verified travelers, browse curated trip stories, and join moderated group spaces in our upcoming release.",
    icon = Icons.Default.Groups,
    accentColor = ElectricOrange,
    onBack = onBack,
    primaryActionLabel = "Explore Destinations & Packages",
    onPrimaryAction = onNavigateToExplore,
    bottomBar = {
      RoamingBottomNavigationBar(
        currentTab = RoamingNavTab.COMMUNITY,
        onNavigateToHome = onNavigateToHome,
        onNavigateToExplore = onNavigateToExplore,
        onNavigateToPlan = onNavigateToPlan,
        onNavigateToCommunity = {},
        onNavigateToTrips = onNavigateToTrips,
        onNavigateToProfile = onNavigateToProfile
      )
    }
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LegacySocialCommunityScreen(
  onBack: () -> Unit,
  onNavigateToGroupTrip: (String) -> Unit = {},
  onNavigateToTravellerProfile: (String) -> Unit = {},
  onNavigateToHome: () -> Unit = {},
  onNavigateToExplore: () -> Unit = {},
  onNavigateToPlan: () -> Unit = {},
  onNavigateToTrips: () -> Unit = {},
  onNavigateToProfile: () -> Unit = {}
) {
  val posts by RoamingRepository.postsFlow.collectAsState()
  val conversations by RoamingRepository.conversationsFlow.collectAsState()
  val announcements by RoamingRepository.announcementsFlow.collectAsState()
  val followingUsers by RoamingRepository.followingUsersFlow.collectAsState()

  var selectedTab by remember { mutableIntStateOf(0) } // 0: Feed, 1: Messages, 2: Announcements
  var showCreateDialog by remember { mutableStateOf(false) }
  var newCaption by remember { mutableStateOf("") }
  var newDestination by remember { mutableStateOf("Goa") }
  var newPackageTag by remember { mutableStateOf("Goa Coastal Explorer") }
  var selectedImageUri by remember { mutableStateOf<Uri?>(null) }

  var activeChatId by remember { mutableStateOf<String?>(null) }
  var chatInputText by remember { mutableStateOf("") }

  // Comments Sheet State
  var activeCommentsPost by remember { mutableStateOf<SocialPost?>(null) }
  var commentInputText by remember { mutableStateOf("") }
  var isLoadingComments by remember { mutableStateOf(false) }
  var isPostingComment by remember { mutableStateOf(false) }

  // Report & Block States
  var reportPostTarget by remember { mutableStateOf<SocialPost?>(null) }
  var reportReason by remember { mutableStateOf("Spam or misleading") }
  var blockUserTarget by remember { mutableStateOf<SocialPost?>(null) }
  var isSubmittingModeration by remember { mutableStateOf(false) }

  val context = LocalContext.current
  val coroutineScope = rememberCoroutineScope()
  val directConversations by RoamingRepository.directConversationsFlow.collectAsState()
  var activeDirectConv by remember { mutableStateOf<DirectConversationItem?>(null) }
  var directMessages by remember { mutableStateOf<List<DirectChatMessage>>(emptyList()) }
  var isLoadingMessagesTab by remember { mutableStateOf(false) }
  var messagesTabError by remember { mutableStateOf<String?>(null) }
  var isLoadingDirectMsgs by remember { mutableStateOf(false) }
  var isSendingMessage by remember { mutableStateOf(false) }

  var isLoadingAnnouncements by remember { mutableStateOf(false) }
  var announcementsError by remember { mutableStateOf<String?>(null) }
  var activeReelPost by remember { mutableStateOf<SocialPost?>(null) }

  var isLoadingFeed by remember { mutableStateOf(true) }
  var feedError by remember { mutableStateOf<String?>(null) }
  var isPublishingPost by remember { mutableStateOf(false) }
  var postUploadError by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(Unit) {
    isLoadingFeed = true
    feedError = null
    RoamingRepository.fetchCommunityPostsFromBackend()
      .onFailure { err -> feedError = err.message ?: "Unable to refresh community feed." }
    isLoadingFeed = false
  }

  LaunchedEffect(selectedTab) {
    if (selectedTab == 1) {
      isLoadingMessagesTab = true
      messagesTabError = null
      RoamingRepository.fetchConversationsFromBackend()
        .onFailure { err -> messagesTabError = err.message ?: "Unable to load messages." }
      isLoadingMessagesTab = false
    } else if (selectedTab == 2) {
      isLoadingAnnouncements = true
      announcementsError = null
      RoamingRepository.fetchCommunityAnnouncementsFromBackend()
        .onFailure { err -> announcementsError = err.message ?: "Unable to load platform broadcasts." }
      isLoadingAnnouncements = false
    }
  }

  LaunchedEffect(activeDirectConv?.id) {
    val conv = activeDirectConv ?: return@LaunchedEffect
    isLoadingDirectMsgs = true
    RoamingRepository.fetchConversationMessagesFromBackend(conv.id)
      .onSuccess { directMessages = it }
      .onFailure { err ->
        Toast.makeText(context, err.message ?: "Unable to load chat history.", Toast.LENGTH_SHORT).show()
      }
    isLoadingDirectMsgs = false
  }

  LaunchedEffect(activeCommentsPost?.id) {
    val target = activeCommentsPost ?: return@LaunchedEffect
    isLoadingComments = true
    RoamingRepository.fetchPostCommentsFromBackend(target.id)
      .onSuccess {
        activeCommentsPost = RoamingRepository.postsFlow.value.find { it.id == target.id } ?: target
      }
      .onFailure { err ->
        Toast.makeText(context, err.message ?: "Unable to load comments.", Toast.LENGTH_SHORT).show()
      }
    isLoadingComments = false
  }

  // Android Photo Picker Launcher (compliant with Play policy)
  val photoPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia()
  ) { uri: Uri? ->
    if (uri != null) {
      selectedImageUri = uri
    }
  }

  BackHandler(enabled = activeChatId != null || activeDirectConv != null || activeReelPost != null || activeCommentsPost != null || showCreateDialog || reportPostTarget != null || blockUserTarget != null) {
    when {
      reportPostTarget != null -> reportPostTarget = null
      blockUserTarget != null -> blockUserTarget = null
      activeCommentsPost != null -> activeCommentsPost = null
      activeReelPost != null -> activeReelPost = null
      showCreateDialog -> showCreateDialog = false
      activeDirectConv != null -> activeDirectConv = null
      activeChatId != null -> activeChatId = null
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("RoamingIQ Community", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = TextPrimary)
            Text("Stories, Trip Groups & Traveler Chat", fontSize = 11.sp, color = TextSecondary)
          }
        },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("community_back_button")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
          }
        },
        actions = {
          if (selectedTab == 0) {
            IconButton(
              onClick = { showCreateDialog = true },
              modifier = Modifier.testTag("create_post_button")
            ) {
              Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Create Post", tint = ElectricOrange)
            }
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = DarkNavyBg)
      )
    },
    bottomBar = {
      RoamingBottomNavigationBar(
        currentTab = RoamingNavTab.COMMUNITY,
        onNavigateToHome = onNavigateToHome,
        onNavigateToExplore = onNavigateToExplore,
        onNavigateToPlan = onNavigateToPlan,
        onNavigateToCommunity = {},
        onNavigateToTrips = onNavigateToTrips,
        onNavigateToProfile = onNavigateToProfile
      )
    }
  ) { padding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding)
        .background(DarkNavyBg)
    ) {
      val sectionTabs = listOf(
        Triple(0, "Stories", "tab_feed"),
        Triple(3, "Reels", "tab_reels"),
        Triple(1, "Messages", "tab_messages"),
        Triple(2, "Alerts", "tab_announcements")
      )
      val visualTabIndex = sectionTabs.indexOfFirst { it.first == selectedTab }.coerceAtLeast(0)
      TabRow(
        selectedTabIndex = visualTabIndex,
        containerColor = DarkNavyCard,
        contentColor = ElectricOrange
      ) {
        sectionTabs.forEach { (tabCode, title, tag) ->
          Tab(
            selected = selectedTab == tabCode,
            onClick = {
              selectedTab = tabCode
              if (tabCode != 1) {
                activeChatId = null
                activeDirectConv = null
              }
            },
            text = {
              Text(
                title,
                fontSize = 12.sp,
                fontWeight = if (selectedTab == tabCode) FontWeight.Bold else FontWeight.Medium,
                color = if (selectedTab == tabCode) ElectricOrange else TextSecondary
              )
            },
            modifier = Modifier.testTag(tag).defaultMinSize(minHeight = 48.dp)
          )
        }
      }

      Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
      when (selectedTab) {
        0 -> { // FEED
          LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
          ) {
            // Stories Row
            item {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Traveler Stories", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                val storyAuthors = remember(posts) {
                  posts.filter { it.authorAvatar.isNotBlank() }.distinctBy { it.authorHandle }.take(8)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                  // Add Story item
                  item {
                    Column(
                      horizontalAlignment = Alignment.CenterHorizontally,
                      verticalArrangement = Arrangement.spacedBy(4.dp),
                      modifier = Modifier.clickable {
                        photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                      }
                    ) {
                      Box(
                        modifier = Modifier
                          .size(56.dp)
                          .clip(CircleShape)
                          .background(DarkNavyCard)
                          .border(1.5.dp, ElectricOrange, CircleShape),
                        contentAlignment = Alignment.Center
                      ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Story", tint = ElectricOrange)
                      }
                      Text("Your Story", fontSize = 10.5.sp, color = TextSecondary)
                    }
                  }
                  items(storyAuthors, key = { it.id }) { storyPost ->
                    Column(
                      horizontalAlignment = Alignment.CenterHorizontally,
                      verticalArrangement = Arrangement.spacedBy(4.dp),
                      modifier = Modifier.clickable {
                        onNavigateToTravellerProfile(storyPost.authorHandle.removePrefix("@"))
                      }
                    ) {
                      AsyncImage(
                        model = storyPost.authorAvatar,
                        contentDescription = storyPost.authorName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                          .size(56.dp)
                          .clip(CircleShape)
                          .border(2.dp, TealAccent, CircleShape)
                      )
                      Text(storyPost.authorName.split(" ").firstOrNull() ?: storyPost.authorName, fontSize = 10.5.sp, color = TextPrimary)
                    }
                  }
                }
              }
            }

            // Share Story Trigger Bar
            item {
              Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
                border = BorderStroke(1.dp, CardBorder)
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showCreateDialog = true }
                    .padding(14.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                  Box(
                    modifier = Modifier
                      .size(38.dp)
                      .clip(CircleShape)
                      .background(ElectricOrange.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                  ) {
                    Icon(Icons.Default.Edit, contentDescription = null, tint = ElectricOrange, modifier = Modifier.size(18.dp))
                  }
                  Column(modifier = Modifier.weight(1f)) {
                    Text("Share your travel adventure...", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = TextPrimary)
                    Text("Multi-photo albums, hashtags & package tags", fontSize = 11.sp, color = TextSecondary)
                  }
                  Icon(Icons.Default.AddAPhoto, contentDescription = null, tint = ElectricOrange)
                }
              }
            }

            // Posts Stream
            items(posts, key = { it.id }) { post ->
              val isFollowing = followingUsers.contains(post.authorHandle)

              Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier.fillMaxWidth().testTag("community_post_${post.id}")
              ) {
                Column {
                  // Post Author Header
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                  ) {
                    AsyncImage(
                      model = post.authorAvatar,
                      contentDescription = post.authorName,
                      modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, if (post.isVerifiedTraveller) TealAccent else Color.Gray, CircleShape)
                        .clickable { onNavigateToTravellerProfile(post.authorHandle.removePrefix("@")) },
                      contentScale = ContentScale.Crop
                    )
                    Column(
                      modifier = Modifier
                        .weight(1f)
                        .clickable { onNavigateToTravellerProfile(post.authorHandle.removePrefix("@")) }
                    ) {
                      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(post.authorName, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                        // Verified traveler badge: ONLY if user has confirmed booking
                        if (post.isVerifiedTraveller) {
                          Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = TealAccent.copy(alpha = 0.2f)
                          ) {
                            Row(
                              verticalAlignment = Alignment.CenterVertically,
                              horizontalArrangement = Arrangement.spacedBy(2.dp),
                              modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                              Icon(Icons.Default.Verified, contentDescription = "Verified Traveler", tint = TealAccent, modifier = Modifier.size(12.dp))
                              Text("Verified", fontSize = 9.sp, color = TealAccent, fontWeight = FontWeight.Bold)
                            }
                          }
                        }
                      }
                      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(post.authorHandle, fontSize = 11.sp, color = TextSecondary)
                        Text("•", fontSize = 11.sp, color = TextSecondary)
                        Text(post.timestamp, fontSize = 11.sp, color = TextSecondary)
                      }
                    }

                    // Follow / Unfollow Button
                    TextButton(
                      onClick = {
                        coroutineScope.launch {
                          val targetUid = post.authorId.ifBlank { post.authorHandle.removePrefix("@") }
                          RoamingRepository.toggleFollowUserWithBackend(targetUid, post.authorHandle)
                            .onSuccess { nowFollowing ->
                              Toast.makeText(
                                context,
                                if (nowFollowing) "Following ${post.authorName}" else "Unfollowed ${post.authorName}",
                                Toast.LENGTH_SHORT
                              ).show()
                            }
                            .onFailure { err ->
                              Toast.makeText(context, err.message ?: "Unable to update follow status.", Toast.LENGTH_SHORT).show()
                            }
                        }
                      },
                      contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                      Text(if (isFollowing) "Following" else "+ Follow", fontSize = 11.sp, color = if (isFollowing) TextSecondary else TealAccent, fontWeight = FontWeight.Bold)
                    }

                    // More Menu (Report / Block)
                    var showMenu by remember { mutableStateOf(false) }
                    Box {
                      IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Options", tint = TextSecondary)
                      }
                      DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        modifier = Modifier.background(DarkNavySecondary)
                      ) {
                        DropdownMenuItem(
                          text = { Text("Report Content", color = TextPrimary, fontSize = 12.sp) },
                          onClick = {
                            showMenu = false
                            reportPostTarget = post
                          },
                          leadingIcon = { Icon(Icons.Default.Flag, contentDescription = null, tint = StatusRed, modifier = Modifier.size(16.dp)) }
                        )
                        DropdownMenuItem(
                          text = { Text("Block ${post.authorName}", color = TextPrimary, fontSize = 12.sp) },
                          onClick = {
                            showMenu = false
                            blockUserTarget = post
                          },
                          leadingIcon = { Icon(Icons.Default.Block, contentDescription = null, tint = StatusRed, modifier = Modifier.size(16.dp)) }
                        )
                      }
                    }
                  }

                  // Media Section: Multi-photo carousel or single image (when URL present)
                  val mediaList = (if (post.mediaUrls.isNotEmpty()) post.mediaUrls else listOf(post.imageUrl)).filter { it.isNotBlank() }
                  if (mediaList.size > 1) {
                    LazyRow(
                      horizontalArrangement = Arrangement.spacedBy(4.dp),
                      modifier = Modifier.fillMaxWidth().height(260.dp)
                    ) {
                      items(mediaList) { mUrl ->
                        AsyncImage(
                          model = mUrl,
                          contentDescription = post.caption,
                          contentScale = ContentScale.Crop,
                          modifier = Modifier.width(300.dp).fillMaxHeight()
                        )
                      }
                    }
                  } else if (mediaList.size == 1) {
                    Box(modifier = Modifier.fillMaxWidth().height(260.dp)) {
                      AsyncImage(
                        model = mediaList.first(),
                        contentDescription = post.caption,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                      )
                      if (post.isVideo) {
                        Box(
                          modifier = Modifier
                            .align(Alignment.Center)
                            .size(48.dp)
                            .background(Color.Black.copy(alpha = 0.6f), CircleShape),
                          contentAlignment = Alignment.Center
                        ) {
                          Icon(Icons.Default.PlayArrow, contentDescription = "Play Video", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                      }
                    }
                  }

                  // Caption, Tags & Action Bar
                  Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Package Tag / Destination Tag Pill
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                      Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = TealAccent.copy(alpha = 0.15f)
                      ) {
                        Text(
                          "#${post.destinationTag}",
                          color = TealAccent,
                          fontSize = 11.sp,
                          fontWeight = FontWeight.Bold,
                          modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                      }
                      if (post.packageTagTitle.isNotBlank()) {
                        Surface(
                          shape = RoundedCornerShape(6.dp),
                          color = ElectricOrange.copy(alpha = 0.15f)
                        ) {
                          Text(
                            "Trip: ${post.packageTagTitle}",
                            color = ElectricOrange,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                          )
                        }
                      }
                    }

                    Text(post.caption, fontSize = 13.5.sp, color = TextPrimary, lineHeight = 18.sp)

                    Divider(color = CardBorder, modifier = Modifier.padding(vertical = 4.dp))

                    // Social Interaction Bar
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically
                    ) {
                      Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Like Button
                        Row(
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(4.dp),
                          modifier = Modifier.clickable {
                            coroutineScope.launch {
                              RoamingRepository.togglePostLikeWithBackend(post.id)
                                .onFailure { err ->
                                  Toast.makeText(context, err.message ?: "Unable to update like.", Toast.LENGTH_SHORT).show()
                                }
                            }
                          }
                        ) {
                          Icon(
                            if (post.isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Like",
                            tint = if (post.isLiked) StatusRed else TextSecondary,
                            modifier = Modifier.size(20.dp)
                          )
                          Text("${post.likesCount}", fontSize = 12.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        }

                        // Comment Button
                        Row(
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(4.dp),
                          modifier = Modifier.clickable { activeCommentsPost = post }
                        ) {
                          Icon(Icons.Default.ModeComment, contentDescription = "Comments", tint = TealAccent, modifier = Modifier.size(19.dp))
                          Text("${post.commentsCount}", fontSize = 12.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        }

                        // Share
                        IconButton(
                          onClick = {
                            val shareText = buildString {
                              append("${post.authorName} (${post.authorHandle}) on RoamingIQ:\n")
                              append(post.caption)
                              if (post.destinationTag.isNotBlank()) append("\n#${post.destinationTag}")
                              if (post.imageUrl.startsWith("https://")) append("\n${post.imageUrl}")
                            }
                            try {
                              val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "RoamingIQ Travel Story: ${post.destinationTag}")
                                putExtra(Intent.EXTRA_TEXT, shareText)
                              }
                              context.startActivity(Intent.createChooser(sendIntent, "Share Travel Story"))
                            } catch (e: Exception) {
                              Toast.makeText(context, "Unable to open share sheet: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                          },
                          modifier = Modifier.size(28.dp).testTag("share_post_${post.id}")
                        ) {
                          Icon(Icons.Default.Share, contentDescription = "Share", tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                      }

                      TextButton(onClick = { activeCommentsPost = post }) {
                        Text("View ${post.commentsCount} comments", fontSize = 11.sp, color = TextSecondary)
                      }
                    }
                  }
                }
              }
            }
          }
        }

        1 -> { // DIRECT & GROUP MESSAGES
          val activeConv = conversations.find { it.conversationId == activeChatId }
          val currentDirect = activeDirectConv
          if (currentDirect != null) {
            Column(modifier = Modifier.fillMaxSize()) {
              Surface(color = DarkNavyCard, modifier = Modifier.fillMaxWidth()) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                  IconButton(onClick = { activeDirectConv = null }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                  }
                  Column(modifier = Modifier.weight(1f)) {
                    Text(currentDirect.otherUserName, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                    Text("Direct Message • Backend Synced", fontSize = 11.sp, color = TealAccent)
                  }
                }
              }

              if (isLoadingDirectMsgs) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ElectricOrange)
              }

              LazyColumn(
                modifier = Modifier
                  .weight(1f)
                  .fillMaxWidth()
                  .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
              ) {
                if (directMessages.isEmpty() && !isLoadingDirectMsgs) {
                  item {
                    Text("No messages yet. Say hello to ${currentDirect.otherUserName}!", fontSize = 12.sp, color = TextSecondary)
                  }
                }
                items(directMessages, key = { it.id }) { msg ->
                  Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (msg.isOutgoing) Alignment.End else Alignment.Start
                  ) {
                    if (!msg.isOutgoing) {
                      Text(msg.senderName, fontSize = 10.sp, color = TextSecondary, modifier = Modifier.padding(bottom = 2.dp, start = 4.dp))
                    }
                    Surface(
                      shape = RoundedCornerShape(12.dp),
                      color = if (msg.isOutgoing) ElectricOrange else DarkNavySecondary
                    ) {
                      Column(modifier = Modifier.padding(10.dp)) {
                        Text(msg.messageText, fontSize = 13.sp, color = if (msg.isOutgoing) Color.White else TextPrimary)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                          msg.timestamp,
                          fontSize = 9.sp,
                          color = if (msg.isOutgoing) Color.White.copy(alpha = 0.7f) else TextSecondary,
                          modifier = Modifier.align(Alignment.End)
                        )
                      }
                    }
                  }
                }
              }

              Surface(color = DarkNavyCard, modifier = Modifier.fillMaxWidth()) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  OutlinedTextField(
                    value = chatInputText,
                    onValueChange = { chatInputText = it },
                    placeholder = { Text("Type a message...", color = TextSecondary, fontSize = 13.sp) },
                    modifier = Modifier
                      .weight(1f)
                      .testTag("chat_input_field"),
                    shape = RoundedCornerShape(20.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                      focusedContainerColor = DarkNavySecondary,
                      unfocusedContainerColor = DarkNavySecondary,
                      focusedBorderColor = TealAccent,
                      unfocusedBorderColor = CardBorder,
                      focusedTextColor = TextPrimary,
                      unfocusedTextColor = TextPrimary
                    ),
                    singleLine = true
                  )
                  IconButton(
                    onClick = {
                      val text = chatInputText.trim()
                      if (text.isNotBlank() && !isSendingMessage) {
                        isSendingMessage = true
                        coroutineScope.launch {
                          val res = RoamingRepository.sendDirectChatMessageWithBackend(currentDirect.otherUserId, text)
                          isSendingMessage = false
                          res.onSuccess { (_, sentMsg) ->
                            directMessages = directMessages + sentMsg
                            chatInputText = ""
                            RoamingRepository.fetchConversationsFromBackend()
                          }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "Unable to send message.", Toast.LENGTH_LONG).show()
                          }
                        }
                      }
                    },
                    enabled = !isSendingMessage,
                    modifier = Modifier
                      .size(44.dp)
                      .clip(CircleShape)
                      .background(ElectricOrange)
                      .testTag("send_chat_button")
                  ) {
                    if (isSendingMessage) {
                      CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                      Icon(Icons.Default.Send, contentDescription = "Send", tint = Color.White)
                    }
                  }
                }
              }
            }
          } else if (activeConv == null) {
            LazyColumn(
              modifier = Modifier.fillMaxSize(),
              contentPadding = PaddingValues(16.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
              item {
                Text("Traveler Messages & Trip Groups", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary)
                Spacer(modifier = Modifier.height(2.dp))
                Text("Private 1-to-1 chats and confirmed group departures", fontSize = 12.sp, color = TextSecondary)
                Spacer(modifier = Modifier.height(8.dp))
              }
              if (isLoadingMessagesTab) {
                item {
                  LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ElectricOrange)
                }
              }
              if (messagesTabError != null) {
                item {
                  Card(
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = StatusRed.copy(alpha = 0.12f)),
                    border = BorderStroke(1.dp, StatusRed.copy(alpha = 0.4f))
                  ) {
                    Text(messagesTabError!!, color = StatusRed, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                  }
                }
              }
              items(directConversations, key = { "direct_${it.id}" }) { dConv ->
                Card(
                  shape = RoundedCornerShape(14.dp),
                  colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
                  border = BorderStroke(1.dp, TealAccent.copy(alpha = 0.4f)),
                  modifier = Modifier
                    .fillMaxWidth()
                    .clickable { activeDirectConv = dConv }
                    .testTag("direct_chat_item_${dConv.id}")
                ) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                  ) {
                    Box(
                      modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(TealAccent.copy(alpha = 0.2f)),
                      contentAlignment = Alignment.Center
                    ) {
                      Icon(Icons.Default.Person, contentDescription = null, tint = TealAccent)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(dConv.otherUserName, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                        Text(dConv.lastMessageTime, fontSize = 11.sp, color = TextSecondary)
                      }
                      Spacer(modifier = Modifier.height(2.dp))
                      Text(dConv.lastMessageText, fontSize = 12.sp, color = TextSecondary, maxLines = 1)
                    }
                    if (dConv.unreadCount > 0) {
                      Badge(containerColor = ElectricOrange) {
                        Text("${dConv.unreadCount}", color = Color.White)
                      }
                    }
                  }
                }
              }
              items(conversations, key = { it.conversationId }) { conv ->
                Card(
                  shape = RoundedCornerShape(14.dp),
                  colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
                  border = BorderStroke(1.dp, CardBorder),
                  modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                      if (conv.isGroup) {
                        onNavigateToGroupTrip(conv.conversationId)
                      } else {
                        activeChatId = conv.conversationId
                      }
                    }
                    .testTag("chat_item_${conv.conversationId}")
                ) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                  ) {
                    Box(
                      modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(if (conv.isGroup) ElectricOrange.copy(alpha = 0.2f) else TealAccent.copy(alpha = 0.2f)),
                      contentAlignment = Alignment.Center
                    ) {
                      Icon(
                        if (conv.isGroup) Icons.Default.Groups else Icons.Default.Person,
                        contentDescription = null,
                        tint = if (conv.isGroup) ElectricOrange else TealAccent
                      )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                      ) {
                        Text(conv.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                        Text(conv.timestamp, fontSize = 11.sp, color = TextSecondary)
                      }
                      Spacer(modifier = Modifier.height(2.dp))
                      Text(conv.lastMessage, fontSize = 12.sp, color = TextSecondary, maxLines = 1)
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
          } else {
            // Active Group / Thread Conversation View
            Column(modifier = Modifier.fillMaxSize()) {
              Surface(color = DarkNavyCard, modifier = Modifier.fillMaxWidth()) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                  IconButton(onClick = { activeChatId = null }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                  }
                  Column(modifier = Modifier.weight(1f)) {
                    Text(activeConv.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                    Text(if (activeConv.isGroup) "Trip Group Community" else "Direct Message • Backend Synced", fontSize = 11.sp, color = TealAccent)
                  }
                }
              }

              LazyColumn(
                modifier = Modifier
                  .weight(1f)
                  .fillMaxWidth()
                  .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
              ) {
                items(activeConv.messages, key = { it.messageId }) { msg ->
                  Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (msg.isMe) Alignment.End else Alignment.Start
                  ) {
                    if (!msg.isMe) {
                      Text(msg.senderName, fontSize = 10.sp, color = TextSecondary, modifier = Modifier.padding(bottom = 2.dp, start = 4.dp))
                    }
                    Surface(
                      shape = RoundedCornerShape(12.dp),
                      color = if (msg.isMe) ElectricOrange else DarkNavySecondary
                    ) {
                      Column(modifier = Modifier.padding(10.dp)) {
                        Text(msg.text, fontSize = 13.sp, color = if (msg.isMe) Color.White else TextPrimary)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                          msg.timestamp,
                          fontSize = 9.sp,
                          color = if (msg.isMe) Color.White.copy(alpha = 0.7f) else TextSecondary,
                          modifier = Modifier.align(Alignment.End)
                        )
                      }
                    }
                  }
                }
              }

              // Input Bar
              Surface(color = DarkNavyCard, modifier = Modifier.fillMaxWidth()) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  OutlinedTextField(
                    value = chatInputText,
                    onValueChange = { chatInputText = it },
                    placeholder = { Text("Type a message...", color = TextSecondary, fontSize = 13.sp) },
                    modifier = Modifier
                      .weight(1f)
                      .testTag("chat_input_field"),
                    shape = RoundedCornerShape(20.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                      focusedContainerColor = DarkNavySecondary,
                      unfocusedContainerColor = DarkNavySecondary,
                      focusedBorderColor = TealAccent,
                      unfocusedBorderColor = CardBorder,
                      focusedTextColor = TextPrimary,
                      unfocusedTextColor = TextPrimary
                    ),
                    singleLine = true
                  )
                  IconButton(
                    onClick = {
                      val text = chatInputText.trim()
                      if (text.isNotBlank() && !isSendingMessage) {
                        isSendingMessage = true
                        coroutineScope.launch {
                          val res = if (activeConv.isGroup) {
                            RoamingRepository.postGroupTripMessageWithBackend(activeConv.conversationId, text)
                              .map { Unit }
                          } else {
                            RoamingRepository.sendDirectChatMessageWithBackend(activeConv.conversationId, text)
                              .map { Unit }
                          }
                          isSendingMessage = false
                          res.onSuccess {
                            RoamingRepository.sendCommunityMessage(activeConv.conversationId, text)
                            chatInputText = ""
                          }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "Unable to deliver message to backend.", Toast.LENGTH_LONG).show()
                          }
                        }
                      }
                    },
                    enabled = !isSendingMessage,
                    modifier = Modifier
                      .size(44.dp)
                      .clip(CircleShape)
                      .background(ElectricOrange)
                      .testTag("send_chat_button")
                  ) {
                    if (isSendingMessage) {
                      CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                      Icon(Icons.Default.Send, contentDescription = "Send", tint = Color.White)
                    }
                  }
                }
              }
            }
          }
        }

        2 -> { // ANNOUNCEMENTS
          LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
          ) {
            item {
              Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = AccentGold.copy(alpha = 0.12f)),
                border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.3f))
              ) {
                Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                  Icon(Icons.Default.Campaign, contentDescription = null, tint = AccentGold)
                  Column {
                    Text("Official Platform Broadcasts", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                    Text("Verified trip notices, itinerary updates and community safety advisories.", fontSize = 11.sp, color = TextSecondary)
                  }
                }
              }
            }
            if (isLoadingAnnouncements) {
              item {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = AccentGold)
              }
            }
            if (announcementsError != null) {
              item {
                Card(
                  shape = RoundedCornerShape(10.dp),
                  colors = CardDefaults.cardColors(containerColor = StatusRed.copy(alpha = 0.12f)),
                  border = BorderStroke(1.dp, StatusRed.copy(alpha = 0.4f))
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Text(announcementsError!!, color = StatusRed, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                      coroutineScope.launch {
                        isLoadingAnnouncements = true
                        announcementsError = null
                        RoamingRepository.fetchCommunityAnnouncementsFromBackend()
                          .onFailure { announcementsError = it.message }
                        isLoadingAnnouncements = false
                      }
                    }) {
                      Text("Retry", color = TealAccent, fontWeight = FontWeight.Bold)
                    }
                  }
                }
              }
            }
            items(announcements, key = { it.announcementId }) { ann ->
              Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
                border = BorderStroke(1.dp, CardBorder)
              ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(ann.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                    Text(ann.timestamp, fontSize = 11.sp, color = TextSecondary)
                  }
                  Text(ann.content, fontSize = 13.sp, color = TextSecondary, lineHeight = 19.sp)
                  Text("Posted by ${ann.author}", fontSize = 11.sp, color = PrimaryTeal, fontWeight = FontWeight.SemiBold)
                }
              }
            }
          }
        }

        3 -> { // TRAVEL REELS / SHORT VIDEOS FEED
          val reelPosts = remember(posts) {
            posts.filter { it.postType == "VIDEO" || it.destinationTag.isNotBlank() }
          }
          LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
          ) {
            item {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column {
                  Text("Travel Reels & Shorts", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary)
                  Text("Quick highlights, trail videos & drone footage", fontSize = 11.sp, color = TextSecondary)
                }
                Surface(
                  shape = RoundedCornerShape(8.dp),
                  color = ElectricOrange.copy(alpha = 0.15f)
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                  ) {
                    Icon(Icons.Default.Videocam, contentDescription = null, tint = ElectricOrange, modifier = Modifier.size(14.dp))
                    Text("HD", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = ElectricOrange)
                  }
                }
              }
            }

            items(reelPosts, key = { "reel_${it.id}" }) { reel ->
              Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier.fillMaxWidth().testTag("reel_card_${reel.id}")
              ) {
                Column {
                  Box(
                    modifier = Modifier
                      .fillMaxWidth()
                      .height(260.dp)
                      .clickable { activeReelPost = reel }
                      .testTag("watch_reel_${reel.id}")
                  ) {
                    AsyncImage(
                      model = reel.imageUrl,
                      contentDescription = reel.caption,
                      contentScale = ContentScale.Crop,
                      modifier = Modifier.fillMaxSize()
                    )
                    // Gradient overlay
                    Box(
                      modifier = Modifier
                        .fillMaxSize()
                        .background(
                          androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))
                          )
                        )
                    )
                    // Play Reel Indicator Badge
                    Surface(
                      color = DarkNavyBg.copy(alpha = 0.8f),
                      shape = RoundedCornerShape(20.dp),
                      modifier = Modifier.align(Alignment.Center)
                    ) {
                      Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                      ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Play Reel", tint = ElectricOrange, modifier = Modifier.size(20.dp))
                        Text("Watch Reel", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                      }
                    }

                    // Package Tag Chip on Reel
                    if (reel.packageTagTitle.isNotBlank()) {
                      Surface(
                        color = PrimaryTeal.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                          .align(Alignment.TopStart)
                          .padding(12.dp)
                      ) {
                        Row(
                          modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                          Icon(Icons.Default.ShoppingBag, contentDescription = null, tint = DarkNavyBg, modifier = Modifier.size(12.dp))
                          Text(reel.packageTagTitle, color = DarkNavyBg, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        }
                      }
                    }

                    // Audio track note
                    Row(
                      modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                      Icon(Icons.Default.MusicNote, contentDescription = null, tint = AccentGold, modifier = Modifier.size(14.dp))
                      Text("Original Audio • ${reel.destinationTag} Travel Soundtrack", fontSize = 11.sp, color = Color.White, maxLines = 1)
                    }
                  }

                  // Reel Caption & Author
                  Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically
                    ) {
                      Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.clickable { onNavigateToTravellerProfile(reel.authorHandle.removePrefix("@")) }
                      ) {
                        AsyncImage(
                          model = reel.authorAvatar,
                          contentDescription = reel.authorName,
                          contentScale = ContentScale.Crop,
                          modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .border(1.dp, if (reel.isVerifiedTraveller) TealAccent else Color.Gray, CircleShape)
                        )
                        Column {
                          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(reel.authorName, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                            if (reel.isVerifiedTraveller) {
                              Icon(Icons.Default.Verified, contentDescription = "Verified Traveler", tint = TealAccent, modifier = Modifier.size(12.dp))
                            }
                          }
                          Text(reel.authorHandle, fontSize = 10.5.sp, color = TextSecondary)
                        }
                      }

                      // Action Counter Buttons
                      Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(4.dp),
                          modifier = Modifier.clickable {
                            coroutineScope.launch {
                              RoamingRepository.togglePostLikeWithBackend(reel.id)
                                .onFailure { err ->
                                  Toast.makeText(context, err.message ?: "Unable to update like.", Toast.LENGTH_SHORT).show()
                                }
                            }
                          }
                        ) {
                          Icon(Icons.Default.Favorite, contentDescription = "Like", tint = ElectricOrange, modifier = Modifier.size(18.dp))
                          Text("${reel.likesCount}", fontSize = 12.sp, color = TextPrimary, fontWeight = FontWeight.Bold)
                        }
                        Row(
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(4.dp),
                          modifier = Modifier.clickable { activeCommentsPost = reel }
                        ) {
                          Icon(Icons.Default.Comment, contentDescription = "Comment", tint = TextSecondary, modifier = Modifier.size(18.dp))
                          Text("${reel.commentsCount}", fontSize = 12.sp, color = TextSecondary)
                        }
                      }
                    }

                    Text(reel.caption, fontSize = 13.sp, color = TextPrimary, lineHeight = 18.sp)
                  }
                }
              }
            }
          }
        }
      }
      }
    }
  }

  // Comments Bottom Sheet Dialog
  if (activeCommentsPost != null) {
    val currentPost = activeCommentsPost!!
    AlertDialog(
      onDismissRequest = { activeCommentsPost = null },
      title = {
        Text("Comments (${currentPost.commentsList.size})", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
      },
      text = {
        Column(
          modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            if (currentPost.commentsList.isEmpty()) {
              item {
                Text("No comments yet. Start the conversation!", fontSize = 12.sp, color = TextSecondary)
              }
            } else {
              items(currentPost.commentsList, key = { it.id }) { cItem ->
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.Top
                ) {
                  AsyncImage(
                    model = cItem.authorAvatar,
                    contentDescription = cItem.authorName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(30.dp).clip(CircleShape)
                  )
                  Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                      Text(cItem.authorName, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TextPrimary)
                      if (cItem.isVerifiedTraveller) {
                        Icon(Icons.Default.Verified, contentDescription = "Verified Traveler", tint = TealAccent, modifier = Modifier.size(11.dp))
                      }
                      Text("• ${cItem.timestamp}", fontSize = 10.sp, color = TextSecondary)
                    }
                    Text(cItem.commentText, fontSize = 12.sp, color = TextSecondary)
                  }
                }
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            OutlinedTextField(
              value = commentInputText,
              onValueChange = { commentInputText = it },
              placeholder = { Text("Write a comment...", fontSize = 12.sp, color = TextSecondary) },
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(12.dp),
              singleLine = true
            )
            IconButton(
              onClick = {
                val trimmed = commentInputText.trim()
                if (trimmed.isNotBlank() && !isPostingComment) {
                  isPostingComment = true
                  coroutineScope.launch {
                    val res = RoamingRepository.addPostCommentWithBackend(currentPost.id, trimmed)
                    isPostingComment = false
                    res.onSuccess {
                      commentInputText = ""
                      activeCommentsPost = RoamingRepository.postsFlow.value.find { it.id == currentPost.id } ?: currentPost
                    }.onFailure { err ->
                      Toast.makeText(context, err.message ?: "Unable to post comment.", Toast.LENGTH_LONG).show()
                    }
                  }
                }
              },
              enabled = !isPostingComment,
              modifier = Modifier.background(TealAccent, CircleShape).size(40.dp)
            ) {
              if (isPostingComment) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
              } else {
                Icon(Icons.Default.Send, contentDescription = "Post Comment", tint = Color.White, modifier = Modifier.size(18.dp))
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { activeCommentsPost = null }) {
          Text("Close", color = TealAccent)
        }
      },
      containerColor = DarkNavyCard
    )
  }

  // Create Post Modal Dialog (with Photo Picker)
  if (showCreateDialog) {
    AlertDialog(
      onDismissRequest = { showCreateDialog = false },
      title = {
        Text("Share Travel Experience", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color.White)
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          // 4-Role Media Upload RBAC: only ADMIN/SUPERADMIN may upload app content media
          val canUploadCommunityMedia = RoamingRepository.currentSessionRole.uppercase() in setOf("ADMIN", "SUPERADMIN")
          if (canUploadCommunityMedia) {
            OutlinedButton(
              onClick = {
                photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
              },
              modifier = Modifier.fillMaxWidth().testTag("community_pick_photo_button")
            ) {
              Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, tint = ElectricOrange)
              Spacer(modifier = Modifier.width(8.dp))
              Text(if (selectedImageUri != null) "Change Selected Photo" else "Pick Photo From Gallery", color = Color.White, fontSize = 13.sp)
            }

            if (selectedImageUri != null) {
              AsyncImage(
                model = selectedImageUri,
                contentDescription = "Selected Photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(8.dp))
              )
            }
          } else {
            Text(
              "Community travel stories are text-only for traveler & operator accounts.",
              color = TextMuted,
              fontSize = 11.sp
            )
          }

          val pUploadErr = postUploadError
          if (pUploadErr != null) {
            Surface(
              color = StatusRed.copy(alpha = 0.15f),
              shape = RoundedCornerShape(8.dp),
              border = BorderStroke(1.dp, StatusRed)
            ) {
              Text(pUploadErr, color = StatusRed, fontSize = 11.sp, modifier = Modifier.padding(8.dp))
            }
          }

          OutlinedTextField(
            value = newCaption,
            onValueChange = { newCaption = it },
            label = { Text("Caption & Story") },
            placeholder = { Text("Describe your experience, budget tips, must-try food...") },
            modifier = Modifier.fillMaxWidth(),
            maxLines = 4
          )

          OutlinedTextField(
            value = newDestination,
            onValueChange = { newDestination = it },
            label = { Text("Destination Tag") },
            placeholder = { Text("e.g. Goa, Gokarna, Manali") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
          )

          OutlinedTextField(
            value = newPackageTag,
            onValueChange = { newPackageTag = it },
            label = { Text("Associated Package (Optional)") },
            placeholder = { Text("e.g. Goa Coastal Explorer") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (newCaption.isNotBlank() && !isPublishingPost) {
              isPublishingPost = true
              postUploadError = null
              coroutineScope.launch {
                val canUpload = RoamingRepository.currentSessionRole.uppercase() in setOf("ADMIN", "SUPERADMIN")
                val uploadedUrl: String? = if (canUpload && selectedImageUri != null) {
                  val uri = selectedImageUri!!
                  val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                  }
                  if (bytes == null || bytes.isEmpty()) {
                    postUploadError = "Unable to read selected image bytes."
                    null
                  } else {
                    val mimeType = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val uploadRes = RoamingRepository.uploadMediaViaBackend(
                      fileName = "community_${System.currentTimeMillis()}.jpg",
                      bytes = bytes,
                      mimeType = mimeType,
                      folder = "cms"
                    )
                    val url = uploadRes.getOrNull()
                    if (uploadRes.isSuccess && url != null && url.startsWith("https://")) {
                      url
                    } else {
                      postUploadError = uploadRes.exceptionOrNull()?.message ?: "Media upload failed; post not published."
                      null
                    }
                  }
                } else {
                  ""
                }

                if (selectedImageUri != null && uploadedUrl.isNullOrBlank()) {
                  isPublishingPost = false
                  return@launch
                }

                val mediaList = if (!uploadedUrl.isNullOrBlank()) listOf(uploadedUrl) else emptyList()
                val res = RoamingRepository.createCommunityPostWithBackend(
                  caption = newCaption.trim(),
                  mediaUrls = mediaList,
                  postType = if (mediaList.isNotEmpty()) "PHOTO" else "TEXT",
                  destinationTag = newDestination.ifBlank { "ExploreIndia" },
                  packageTagTitle = newPackageTag.takeIf { it.isNotBlank() }
                )
                isPublishingPost = false
                res.onSuccess {
                  showCreateDialog = false
                  newCaption = ""
                  selectedImageUri = null
                  Toast.makeText(context, "Travel story published!", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                  postUploadError = err.message ?: "Unable to publish travel story."
                }
              }
            }
          },
          enabled = !isPublishingPost,
          colors = ButtonDefaults.buttonColors(containerColor = ElectricOrange),
          modifier = Modifier.testTag("submit_community_post")
        ) {
          if (isPublishingPost) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
          } else {
            Text("Publish Story", color = Color.White, fontWeight = FontWeight.Bold)
          }
        }
      },
      dismissButton = {
        TextButton(onClick = { showCreateDialog = false; postUploadError = null }, enabled = !isPublishingPost) {
          Text("Cancel", color = TextSecondary)
        }
      },
      containerColor = DarkNavyCard
    )
  }

  // Report Dialog
  if (reportPostTarget != null) {
    val postToReport = reportPostTarget!!
    AlertDialog(
      onDismissRequest = { if (!isSubmittingModeration) reportPostTarget = null },
      title = { Text("Report Post", fontWeight = FontWeight.Bold, color = Color.White) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Select why you are reporting this post:", fontSize = 12.sp, color = TextSecondary)
          listOf("Spam or misleading", "Harassment or hate speech", "Inappropriate content", "False safety advice").forEach { r ->
            Row(
              modifier = Modifier.fillMaxWidth().clickable { reportReason = r },
              verticalAlignment = Alignment.CenterVertically
            ) {
              RadioButton(selected = reportReason == r, onClick = { reportReason = r })
              Spacer(modifier = Modifier.width(6.dp))
              Text(r, fontSize = 13.sp, color = TextPrimary)
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (!isSubmittingModeration) {
              isSubmittingModeration = true
              coroutineScope.launch {
                val res = RoamingRepository.reportPostWithBackend(postToReport.id, reportReason)
                isSubmittingModeration = false
                res.onSuccess {
                  reportPostTarget = null
                  Toast.makeText(context, "Report submitted for admin moderation", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                  Toast.makeText(context, err.message ?: "Unable to submit report.", Toast.LENGTH_LONG).show()
                }
              }
            }
          },
          enabled = !isSubmittingModeration,
          colors = ButtonDefaults.buttonColors(containerColor = StatusRed)
        ) {
          Text("Submit Report", color = Color.White)
        }
      },
      dismissButton = {
        TextButton(onClick = { reportPostTarget = null }, enabled = !isSubmittingModeration) {
          Text("Cancel", color = TextSecondary)
        }
      },
      containerColor = DarkNavyCard
    )
  }

  // Block User Dialog
  if (blockUserTarget != null) {
    val targetPost = blockUserTarget!!
    val handle = targetPost.authorHandle
    AlertDialog(
      onDismissRequest = { if (!isSubmittingModeration) blockUserTarget = null },
      title = { Text("Block User $handle?", fontWeight = FontWeight.Bold, color = Color.White) },
      text = {
        Text("You will no longer see posts or messages from this traveler.", color = TextSecondary, fontSize = 13.sp)
      },
      confirmButton = {
        Button(
          onClick = {
            if (!isSubmittingModeration) {
              isSubmittingModeration = true
              coroutineScope.launch {
                val blockedUid = targetPost.authorId.ifBlank { handle.removePrefix("@") }
                val res = RoamingRepository.blockUserWithBackend(blockedUid, handle)
                isSubmittingModeration = false
                res.onSuccess {
                  blockUserTarget = null
                  Toast.makeText(context, "Blocked $handle", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                  Toast.makeText(context, err.message ?: "Unable to block user.", Toast.LENGTH_LONG).show()
                }
              }
            }
          },
          enabled = !isSubmittingModeration,
          colors = ButtonDefaults.buttonColors(containerColor = StatusRed)
        ) {
          Text("Block", color = Color.White)
        }
      },
      dismissButton = {
        TextButton(onClick = { blockUserTarget = null }, enabled = !isSubmittingModeration) {
          Text("Cancel", color = TextSecondary)
        }
      },
      containerColor = DarkNavyCard
    )
  }

  // Reel Preview Modal Viewer
  if (activeReelPost != null) {
    val reel = activeReelPost!!
    val videoUrl = reel.mediaUrls.firstOrNull {
      it.endsWith(".mp4", ignoreCase = true) || it.endsWith(".webm", ignoreCase = true) || it.contains("/video/", ignoreCase = true)
    }
    AlertDialog(
      onDismissRequest = { activeReelPost = null },
      title = {
        Column {
          Text("${reel.authorName} • ${reel.destinationTag}", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
          Text(reel.authorHandle, fontSize = 11.sp, color = TextSecondary)
        }
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          AsyncImage(
            model = reel.imageUrl,
            contentDescription = reel.caption,
            contentScale = ContentScale.Crop,
            modifier = Modifier
              .fillMaxWidth()
              .height(220.dp)
              .clip(RoundedCornerShape(12.dp))
          )
          Surface(
            color = if (videoUrl != null) PrimaryTeal.copy(alpha = 0.16f) else AccentGold.copy(alpha = 0.14f),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, if (videoUrl != null) PrimaryTeal.copy(alpha = 0.5f) else AccentGold.copy(alpha = 0.4f))
          ) {
            Text(
              if (videoUrl != null) "Video highlight stream ready" else "Photo-backed travel highlight — no native video stream attached",
              fontSize = 11.sp,
              color = if (videoUrl != null) PrimaryTeal else AccentGold,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
          }
          Text(reel.caption, fontSize = 13.sp, color = TextPrimary, lineHeight = 18.sp)
          if (videoUrl != null) {
            Button(
              onClick = {
                try {
                  context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(videoUrl)))
                } catch (e: Exception) {
                  Toast.makeText(context, "Unable to open video URL: ${e.message}", Toast.LENGTH_SHORT).show()
                }
              },
              colors = ButtonDefaults.buttonColors(containerColor = ElectricOrange),
              modifier = Modifier.fillMaxWidth()
            ) {
              Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
              Spacer(modifier = Modifier.width(6.dp))
              Text("Open Video Stream", color = Color.White, fontWeight = FontWeight.Bold)
            }
          }
        }
      },
      confirmButton = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          TextButton(onClick = {
            activeCommentsPost = reel
            activeReelPost = null
          }) {
            Text("Comments (${reel.commentsCount})", color = PrimaryTeal)
          }
          TextButton(onClick = { activeReelPost = null }) {
            Text("Close", color = TextSecondary)
          }
        }
      },
      containerColor = DarkNavyCard
    )
  }
}
