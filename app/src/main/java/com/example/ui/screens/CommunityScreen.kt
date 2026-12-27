package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Message
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.community.CommunityFirebaseProvider
import com.example.community.CommunityRepository
import com.example.community.GoogleAuthHelper
import com.example.data.model.CommunityProfile
import com.example.ui.CommunityViewModel
import com.example.ui.MainViewModel
import com.example.ui.theme.StatusActiveGreen
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

@Composable
fun CommunityEntryScreen(
    mainViewModel: MainViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { CommunityFirebaseProvider.getDatabase(context) }

    if (db == null) {
        LaunchedEffect(Unit) {
            mainViewModel.speak("Community is not connected yet. Firebase is not set up in this build. Demo Phone and all other features work normally.")
        }
        Column(
            modifier = modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("community_unconnected_back")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Text(
                    "Community",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() }
                )
            }
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Community is not connected yet",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Firebase is not set up in this build. This app never shows fake or dummy members. Demo Phone, Grantha Library, Gestures, and all other features work normally.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(
                        onClick = onBack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("community_unconnected_go_back")
                    ) {
                        Text("Go Back")
                    }
                }
            }
        }
        return
    }

    var currentUid by remember { mutableStateOf(CommunityFirebaseProvider.safeCurrentUid(context)) }
    var authBusy by remember { mutableStateOf(false) }
    var authMessage by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUid = auth.currentUser?.uid
        }
        runCatching { Firebase.auth.addAuthStateListener(listener) }
        onDispose { runCatching { Firebase.auth.removeAuthStateListener(listener) } }
    }

    LaunchedEffect(Unit) {
        if (currentUid == null) {
            val res = GoogleAuthHelper.attemptAutoSignIn(context)
            res.getOrNull()?.let { currentUid = it }
        }
    }

    val activeUid = currentUid
    if (activeUid == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("community_back")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Text(
                    "Community",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() }
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        "Connect safely with real members",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Sign in with your Google account to join. You choose your own name and whether to be visible or hidden. Nobody can message or call you unless you accept their request.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "No fake or dummy users are ever shown.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    if (authMessage.isNotBlank()) {
                        Text(authMessage, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                authBusy = true
                                authMessage = ""
                                val res = GoogleAuthHelper.signInWithGoogle(context)
                                authBusy = false
                                res.onSuccess {
                                    currentUid = it
                                    mainViewModel.speak("Signed in to Community.")
                                }.onFailure {
                                    val msg = it.message ?: "Sign-in failed."
                                    authMessage = msg
                                    mainViewModel.speak(msg)
                                }
                            }
                        },
                        enabled = !authBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .testTag("community_google_sign_in")
                    ) {
                        Text(if (authBusy) "Signing in..." else "Sign in with Google")
                    }
                }
            }
        }
        return
    }

    val repository = remember(db) { CommunityRepository(db) }
    key(activeUid) {
        val communityVm: CommunityViewModel = viewModel(
            key = activeUid,
            factory = viewModelFactory {
                initializer {
                    CommunityViewModel(
                        uid = activeUid,
                        repository = repository,
                        onSpeak = mainViewModel::speak
                    )
                }
            }
        )
        var activeChat by remember { mutableStateOf<Pair<String, String>?>(null) }
        var activeCallId by remember { mutableStateOf<String?>(null) }

        when {
            activeCallId != null -> {
                CommunityCallScreen(
                    callId = activeCallId!!,
                    communityVm = communityVm,
                    mainViewModel = mainViewModel,
                    onBack = { activeCallId = null },
                    modifier = modifier
                )
            }
            activeChat != null -> {
                CommunityChatScreen(
                    otherUid = activeChat!!.first,
                    otherName = activeChat!!.second,
                    communityVm = communityVm,
                    mainViewModel = mainViewModel,
                    onBack = { activeChat = null },
                    onOpenCall = { callId -> activeCallId = callId },
                    modifier = modifier
                )
            }
            else -> {
                CommunityDashboard(
                    uid = activeUid,
                    communityVm = communityVm,
                    mainViewModel = mainViewModel,
                    onBack = onBack,
                    onSignOut = {
                        scope.launch {
                            activeChat = null
                            activeCallId = null
                            GoogleAuthHelper.signOut(context)
                            currentUid = null
                            mainViewModel.speak("Signed out of Community.")
                        }
                    },
                    onOpenChat = { otherUid, otherName -> activeChat = otherUid to otherName },
                    onOpenCall = { callId -> activeCallId = callId },
                    modifier = modifier
                )
            }
        }
    }
}

@Composable
private fun CommunityDashboard(
    uid: String,
    communityVm: CommunityViewModel,
    mainViewModel: MainViewModel,
    onBack: () -> Unit,
    onSignOut: () -> Unit,
    onOpenChat: (String, String) -> Unit,
    onOpenCall: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val myProfile by communityVm.myProfile.collectAsStateWithLifecycle()
    val profileLoaded by communityVm.profileLoaded.collectAsStateWithLifecycle()
    val visibleProfiles by communityVm.visibleProfiles.collectAsStateWithLifecycle()
    val requests by communityVm.requests.collectAsStateWithLifecycle()
    val connections by communityVm.connections.collectAsStateWithLifecycle()
    val blocks by communityVm.blocks.collectAsStateWithLifecycle()
    val calls by communityVm.calls.collectAsStateWithLifecycle()
    val busy by communityVm.busy.collectAsStateWithLifecycle()

    var activeTab by remember { mutableIntStateOf(0) } // 0=Chats, 1=People, 2=Requests
    var searchText by remember { mutableStateOf("") }
    var showProfileDialog by remember { mutableStateOf(false) }
    var profileName by remember { mutableStateOf("") }
    var profileBio by remember { mutableStateOf("") }
    var profileVisible by remember { mutableStateOf(true) }
    var reportTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var reportReason by remember { mutableStateOf("Unwanted contact") }
    var reportDetails by remember { mutableStateOf("") }

    val context = LocalContext.current
    LaunchedEffect(profileLoaded, myProfile) {
        if (profileLoaded && myProfile == null) {
            profileName = CommunityFirebaseProvider.safeCurrentDisplayName(context)
            profileVisible = true
            showProfileDialog = true
            mainViewModel.speak("Welcome to Community. Choose your display name and whether others can see you.")
        } else if (myProfile != null) {
            profileName = myProfile!!.displayName
            profileBio = myProfile!!.bio
            profileVisible = myProfile!!.isVisibleToOthers()
        }
    }

    val incomingRingingCall = calls.firstOrNull { it.calleeUid == uid && it.status == "ringing" }
    val pendingIncoming = requests.filter { it.toUid == uid && it.status == "pending" }
    val pendingOutgoing = requests.filter { it.fromUid == uid && it.status == "pending" }
    val blockedUids = blocks.map { it.blockedUid }.toSet()
    val connectedUids = connections.map { it.otherUid(uid) }.toSet()
    val requestedUids = (pendingIncoming.map { it.fromUid } + pendingOutgoing.map { it.toUid }).toSet()

    val filteredPeople = visibleProfiles.filter { p ->
        p.uid !in blockedUids && (
            searchText.isBlank() ||
                p.displayNameLower.contains(searchText.trim().lowercase()) ||
                p.bio.lowercase().contains(searchText.trim().lowercase())
            )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("community_dashboard_back")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Community",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() }
                )
                val visText = if (myProfile?.isVisibleToOthers() == true) "Visible" else "Hidden"
                Text(
                    text = if (myProfile != null) "${myProfile!!.displayName} • $visText" else "Set up your profile",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            IconButton(onClick = { showProfileDialog = true }, modifier = Modifier.testTag("community_edit_profile")) {
                Icon(Icons.Rounded.Edit, contentDescription = "Edit profile and visibility")
            }
            IconButton(onClick = onSignOut, modifier = Modifier.testTag("community_sign_out")) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "Sign out")
            }
        }

        // Incoming Call Banner
        if (incomingRingingCall != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(2.dp, StatusActiveGreen)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Incoming ${if (incomingRingingCall.callType == "video") "video share" else "voice"} call from ${incomingRingingCall.callerName}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                communityVm.updateCall(incomingRingingCall.id, status = "accepted")
                                onOpenCall(incomingRingingCall.id)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Call, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Answer")
                        }
                        OutlinedButton(
                            onClick = { communityVm.updateCall(incomingRingingCall.id, status = "rejected") },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Decline")
                        }
                    }
                }
            }
        }

        // Tabs
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = activeTab == 0,
                onClick = { activeTab = 0 },
                label = { Text("Chats (${connections.size})") },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("community_tab_chats")
            )
            FilterChip(
                selected = activeTab == 1,
                onClick = { activeTab = 1 },
                label = { Text("People") },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("community_tab_people")
            )
            FilterChip(
                selected = activeTab == 2,
                onClick = { activeTab = 2 },
                label = { Text("Requests (${pendingIncoming.size})") },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("community_tab_requests")
            )
        }

        when (activeTab) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (connections.isEmpty()) {
                        item {
                            EmptyCommunityCard(
                                title = "No accepted contacts yet",
                                body = "Go to People to send a contact request, or check Requests to accept someone. Nobody can contact you before acceptance."
                            )
                        }
                    }
                    items(connections, key = { it.id }) { conn ->
                        val otherUid = conn.otherUid(uid)
                        val otherName = conn.otherName(uid)
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(otherName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { onOpenChat(otherUid, otherName) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Message, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Message")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            communityVm.startCall(otherUid, otherName, "voice") { id -> onOpenCall(id) }
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Call, contentDescription = "Voice call $otherName")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            communityVm.startCall(otherUid, otherName, "video") { id -> onOpenCall(id) }
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Videocam, contentDescription = "Video share $otherName")
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        onClick = { communityVm.blockUser(otherUid, otherName) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Block, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Block")
                                    }
                                    TextButton(
                                        onClick = { reportTarget = otherUid to otherName },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Flag, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Report")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                OutlinedTextField(
                    value = searchText,
                    onValueChange = { searchText = it },
                    label = { Text("Search visible members by name") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("community_search_input")
                )
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (filteredPeople.isEmpty()) {
                        item {
                            EmptyCommunityCard(
                                title = "No visible members found",
                                body = "Only real members who set their profile to Visible appear here. No fake or dummy users are added."
                            )
                        }
                    }
                    items(filteredPeople, key = { it.uid }) { member ->
                        val isConnected = member.uid in connectedUids
                        val hasPending = member.uid in requestedUids
                        MemberSearchCard(
                            member = member,
                            isConnected = isConnected,
                            hasPending = hasPending,
                            busy = busy,
                            onSendRequest = { communityVm.sendRequest(member) },
                            onReport = { reportTarget = member.uid to member.displayName },
                            onBlock = { communityVm.blockUser(member.uid, member.displayName) }
                        )
                    }
                }
            }

            2 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (pendingIncoming.isEmpty() && pendingOutgoing.isEmpty()) {
                        item {
                            EmptyCommunityCard(
                                title = "No pending requests",
                                body = "When someone wants to connect with you, it appears here so you can accept or reject."
                            )
                        }
                    }
                    if (pendingIncoming.isNotEmpty()) {
                        item { Text("Incoming Requests", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                        items(pendingIncoming, key = { it.id }) { req ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("${req.fromName} wants to connect", style = MaterialTheme.typography.titleMedium)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { communityVm.acceptRequest(req) },
                                            enabled = !busy,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Check, contentDescription = null)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Accept")
                                        }
                                        OutlinedButton(
                                            onClick = { communityVm.rejectRequest(req) },
                                            enabled = !busy,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Close, contentDescription = null)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Reject")
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = { communityVm.blockUser(req.fromUid, req.fromName) }) { Text("Block") }
                                        TextButton(onClick = { reportTarget = req.fromUid to req.fromName }) { Text("Report") }
                                    }
                                }
                            }
                        }
                    }
                    if (pendingOutgoing.isNotEmpty()) {
                        item { Text("Sent Requests", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                        items(pendingOutgoing, key = { it.id }) { req ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Waiting for ${req.toName}", modifier = Modifier.weight(1f))
                                    TextButton(
                                        onClick = { communityVm.cancelRequest(req) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) { Text("Cancel") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showProfileDialog) {
        AlertDialog(
            onDismissRequest = { if (myProfile != null) showProfileDialog = false },
            title = { Text("Your Community Profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = profileName,
                        onValueChange = { profileName = it.take(60) },
                        label = { Text("Display Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = profileBio,
                        onValueChange = { profileBio = it.take(200) },
                        label = { Text("Short note (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (profileVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (profileVisible) "Visible to other members" else "Hidden from search",
                            modifier = Modifier.weight(1f)
                        )
                        Switch(checked = profileVisible, onCheckedChange = { profileVisible = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        communityVm.saveProfile(
                            displayName = profileName.trim().ifBlank { "Member" },
                            visibleToOthers = profileVisible,
                            bio = profileBio,
                            language = mainViewModel.speechSettings.value.languageCode
                        )
                        showProfileDialog = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Save Profile") }
            },
            dismissButton = {
                if (myProfile != null) {
                    TextButton(onClick = { showProfileDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Close")
                    }
                }
            }
        )
    }

    val rTarget = reportTarget
    if (rTarget != null) {
        AlertDialog(
            onDismissRequest = { reportTarget = null },
            title = { Text("Report ${rTarget.second}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Tell us briefly why you are reporting this member.")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Unwanted contact", "Spam", "Harassment").forEach { reason ->
                            FilterChip(
                                selected = reportReason == reason,
                                onClick = { reportReason = reason },
                                label = { Text(reason) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = reportDetails,
                        onValueChange = { reportDetails = it.take(400) },
                        label = { Text("Details (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        communityVm.reportUser(rTarget.first, rTarget.second, reportReason, reportDetails)
                        reportDetails = ""
                        reportTarget = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Submit Report") }
            },
            dismissButton = {
                TextButton(onClick = { reportTarget = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun MemberSearchCard(
    member: CommunityProfile,
    isConnected: Boolean,
    hasPending: Boolean,
    busy: Boolean,
    onSendRequest: () -> Unit,
    onReport: () -> Unit,
    onBlock: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(member.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (member.bio.isNotBlank()) {
                Text(member.bio, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    isConnected -> Text("Already connected", color = StatusActiveGreen, fontWeight = FontWeight.Medium)
                    hasPending -> Text("Request pending", color = MaterialTheme.colorScheme.secondary)
                    else -> Button(
                        onClick = onSendRequest,
                        enabled = !busy,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.PersonAdd, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Send Request")
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onBlock) {
                    Icon(Icons.Rounded.Block, contentDescription = "Block ${member.displayName}")
                }
                IconButton(onClick = onReport) {
                    Icon(Icons.Rounded.Flag, contentDescription = "Report ${member.displayName}")
                }
            }
        }
    }
}

@Composable
private fun EmptyCommunityCard(title: String, body: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
