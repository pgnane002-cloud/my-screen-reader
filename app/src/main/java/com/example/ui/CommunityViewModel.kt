package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.community.CommunityRepository
import com.example.community.FirestoreErrorHandler
import com.example.community.OperationType
import com.example.data.model.BlockEntry
import com.example.data.model.CallSession
import com.example.data.model.ChatMessage
import com.example.data.model.CommunityConnection
import com.example.data.model.CommunityProfile
import com.example.data.model.ContactRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/**
 * Plain ViewModel scoped to the signed-in user's uid via viewModel(key = uid, factory = ...).
 * Speaks real-time notifications for incoming requests, accepts/rejects, messages, and calls.
 */
class CommunityViewModel(
    private val uid: String,
    private val repository: CommunityRepository,
    private val onSpeak: (String) -> Unit
) : ViewModel() {

    private val _myProfile = MutableStateFlow<CommunityProfile?>(null)
    val myProfile: StateFlow<CommunityProfile?> = _myProfile.asStateFlow()

    private val _profileLoaded = MutableStateFlow(false)
    val profileLoaded: StateFlow<Boolean> = _profileLoaded.asStateFlow()

    private val _visibleProfiles = MutableStateFlow<List<CommunityProfile>>(emptyList())
    val visibleProfiles: StateFlow<List<CommunityProfile>> = _visibleProfiles.asStateFlow()

    private val _requests = MutableStateFlow<List<ContactRequest>>(emptyList())
    val requests: StateFlow<List<ContactRequest>> = _requests.asStateFlow()

    private val _connections = MutableStateFlow<List<CommunityConnection>>(emptyList())
    val connections: StateFlow<List<CommunityConnection>> = _connections.asStateFlow()

    private val _blocks = MutableStateFlow<List<BlockEntry>>(emptyList())
    val blocks: StateFlow<List<BlockEntry>> = _blocks.asStateFlow()

    private val _calls = MutableStateFlow<List<CallSession>>(emptyList())
    val calls: StateFlow<List<CallSession>> = _calls.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _notice = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val notice: SharedFlow<String> = _notice.asSharedFlow()

    private var messagesJob: Job? = null
    private var initialRequestsSeen = false
    private var initialCallsSeen = false
    private val knownRequestStatuses = mutableMapOf<String, String>()
    private val knownCallStatuses = mutableMapOf<String, String>()

    init {
        startListeners()
    }

    private fun startListeners() {
        viewModelScope.launch {
            repository.observeMyProfile(uid)
                .catch { e -> handleStreamError(e, OperationType.GET, "community_profiles/$uid") }
                .collect {
                    _myProfile.value = it
                    _profileLoaded.value = true
                }
        }
        viewModelScope.launch {
            repository.observeVisibleProfiles()
                .catch { e -> handleStreamError(e, OperationType.LIST, "community_profiles") }
                .collect { _visibleProfiles.value = it.filter { p -> p.uid != uid } }
        }
        viewModelScope.launch {
            repository.observeMyRequests(uid)
                .catch { e -> handleStreamError(e, OperationType.LIST, "contact_requests") }
                .collect { list ->
                    notifyRequestChanges(list)
                    _requests.value = list
                }
        }
        viewModelScope.launch {
            repository.observeMyConnections(uid)
                .catch { e -> handleStreamError(e, OperationType.LIST, "connections") }
                .collect { _connections.value = it }
        }
        viewModelScope.launch {
            repository.observeMyBlocks(uid)
                .catch { e -> handleStreamError(e, OperationType.LIST, "blocks") }
                .collect { _blocks.value = it }
        }
        viewModelScope.launch {
            repository.observeMyCalls(uid)
                .catch { e -> handleStreamError(e, OperationType.LIST, "calls") }
                .collect { list ->
                    notifyCallChanges(list)
                    _calls.value = list
                }
        }
    }

    private fun notifyRequestChanges(list: List<ContactRequest>) {
        if (!initialRequestsSeen) {
            list.forEach { knownRequestStatuses[it.id] = it.status }
            initialRequestsSeen = true
            return
        }
        for (req in list) {
            val prev = knownRequestStatuses[req.id]
            knownRequestStatuses[req.id] = req.status
            if (prev == req.status) continue
            when {
                req.toUid == uid && req.status == "pending" ->
                    emitAndSpeak("New contact request from ${req.fromName}. Open Requests to accept or reject.")
                req.fromUid == uid && req.status == "accepted" ->
                    emitAndSpeak("${req.toName} accepted your contact request. You can now message and call.")
                req.fromUid == uid && req.status == "rejected" ->
                    emitAndSpeak("${req.toName} rejected your contact request.")
            }
        }
    }

    private fun notifyCallChanges(list: List<CallSession>) {
        if (!initialCallsSeen) {
            list.forEach { knownCallStatuses[it.id] = it.status }
            initialCallsSeen = true
            return
        }
        for (call in list) {
            val prev = knownCallStatuses[call.id]
            knownCallStatuses[call.id] = call.status
            if (prev == call.status) continue
            val kind = if (call.callType == "video") "video share call" else "voice call"
            when {
                call.calleeUid == uid && call.status == "ringing" ->
                    emitAndSpeak("Incoming $kind from ${call.callerName}.")
                call.callerUid == uid && call.status == "accepted" ->
                    emitAndSpeak("${call.calleeName} answered your call.")
                call.callerUid == uid && call.status == "rejected" ->
                    emitAndSpeak("${call.calleeName} declined your call.")
                call.status == "ended" && prev in setOf("ringing", "accepted") ->
                    emitAndSpeak("Call ended.")
            }
        }
    }

    private fun handleStreamError(e: Throwable, op: OperationType, path: String) {
        if (e is CancellationException) throw e
        val msg = FirestoreErrorHandler.logAndFriendlyMessage(e, op, path, uid)
        _notice.tryEmit(msg)
    }

    private fun emitAndSpeak(msg: String) {
        _notice.tryEmit(msg)
        onSpeak(msg)
    }

    fun isBlockedByMe(otherUid: String): Boolean {
        return _blocks.value.any { it.blockedUid == otherUid }
    }

    fun saveProfile(displayName: String, visibleToOthers: Boolean, bio: String, language: String) {
        viewModelScope.launch {
            _busy.value = true
            val isExisting = _myProfile.value != null
            val result = repository.saveProfile(displayName, visibleToOthers, bio, language, isExisting)
            _busy.value = false
            result.onSuccess {
                val visText = if (visibleToOthers) "visible to other members" else "hidden from search"
                emitAndSpeak("Profile saved as $displayName. You are $visText.")
            }.onFailure {
                emitAndSpeak(it.message ?: "Could not save profile.")
            }
        }
    }

    fun sendRequest(target: CommunityProfile) {
        viewModelScope.launch {
            _busy.value = true
            val myName = _myProfile.value?.displayName ?: "Member"
            val result = repository.sendContactRequest(myName, target)
            _busy.value = false
            result.onSuccess {
                emitAndSpeak("Contact request sent to ${target.displayName}. Waiting for acceptance.")
            }.onFailure {
                emitAndSpeak(it.message ?: "Could not send request.")
            }
        }
    }

    fun acceptRequest(request: ContactRequest) {
        viewModelScope.launch {
            _busy.value = true
            val result = repository.acceptRequest(request)
            _busy.value = false
            result.onSuccess {
                emitAndSpeak("Accepted ${request.fromName}. You can now message and call each other.")
            }.onFailure {
                emitAndSpeak(it.message ?: "Could not accept request.")
            }
        }
    }

    fun rejectRequest(request: ContactRequest) {
        viewModelScope.launch {
            val result = repository.updateRequestStatus(request.id, "rejected")
            result.onSuccess {
                emitAndSpeak("Rejected request from ${request.fromName}.")
            }.onFailure {
                emitAndSpeak(it.message ?: "Could not reject request.")
            }
        }
    }

    fun cancelRequest(request: ContactRequest) {
        viewModelScope.launch {
            val result = repository.updateRequestStatus(request.id, "cancelled")
            result.onSuccess {
                emitAndSpeak("Cancelled request to ${request.toName}.")
            }.onFailure {
                emitAndSpeak(it.message ?: "Could not cancel request.")
            }
        }
    }

    fun blockUser(otherUid: String, otherName: String, reason: String = "Blocked by user") {
        viewModelScope.launch {
            val result = repository.blockUser(otherUid, reason)
            result.onSuccess {
                emitAndSpeak("Blocked $otherName. They can no longer message or call you.")
            }.onFailure {
                emitAndSpeak(it.message ?: "Could not block member.")
            }
        }
    }

    fun unblockUser(otherUid: String, otherName: String) {
        viewModelScope.launch {
            val result = repository.unblockUser(otherUid)
            result.onSuccess {
                emitAndSpeak("Unblocked $otherName.")
            }.onFailure {
                emitAndSpeak(it.message ?: "Could not unblock member.")
            }
        }
    }

    fun reportUser(otherUid: String, otherName: String, reason: String, details: String) {
        viewModelScope.launch {
            val result = repository.reportUser(otherUid, reason, details)
            result.onSuccess {
                emitAndSpeak("Report submitted for $otherName. Thank you for keeping Community safe.")
            }.onFailure {
                emitAndSpeak(it.message ?: "Could not submit report.")
            }
        }
    }

    fun openConversation(otherUid: String) {
        messagesJob?.cancel()
        _messages.value = emptyList()
        var initialSeen = false
        var lastCount = 0
        messagesJob = viewModelScope.launch {
            repository.observeMessages(uid, otherUid)
                .catch { e -> handleStreamError(e, OperationType.LIST, "conversations/messages") }
                .collect { list ->
                    if (initialSeen && list.size > lastCount) {
                        val latest = list.last()
                        if (latest.senderUid != uid) {
                            val spoken = if (latest.type == "voice") {
                                "New voice message: ${latest.text}"
                            } else {
                                "New message: ${latest.text}"
                            }
                            onSpeak(spoken)
                        }
                    }
                    initialSeen = true
                    lastCount = list.size
                    _messages.value = list
                }
        }
    }

    fun closeConversation() {
        messagesJob?.cancel()
        messagesJob = null
    }

    fun sendTextMessage(otherUid: String, text: String, onSent: () -> Unit = {}) {
        viewModelScope.launch {
            val result = repository.sendTextMessage(otherUid, text)
            result.onSuccess {
                onSent()
                onSpeak("Message sent.")
            }.onFailure {
                emitAndSpeak(it.message ?: "Could not send message.")
            }
        }
    }

    fun sendVoiceMessage(
        otherUid: String,
        transcript: String,
        audioBase64: String?,
        durationMs: Long,
        onSent: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.sendVoiceMessage(otherUid, transcript, audioBase64, durationMs)
            result.onSuccess {
                onSent()
                onSpeak("Voice message sent.")
            }.onFailure {
                emitAndSpeak(it.message ?: "Could not send voice message.")
            }
        }
    }

    fun startCall(otherUid: String, otherName: String, callType: String, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val myName = _myProfile.value?.displayName ?: "Member"
            val result = repository.startCall(myName, otherUid, otherName, callType)
            result.onSuccess { callId ->
                emitAndSpeak(
                    if (callType == "video") "Starting video share call with $otherName."
                    else "Calling $otherName."
                )
                onCreated(callId)
            }.onFailure {
                emitAndSpeak(it.message ?: "Could not start call.")
            }
        }
    }

    fun updateCall(callId: String, status: String? = null, cameraOn: Boolean? = null, micMuted: Boolean? = null) {
        viewModelScope.launch {
            repository.updateCall(callId, status, cameraOn, micMuted)
                .onFailure { emitAndSpeak(it.message ?: "Could not update call.") }
        }
    }
}
