package com.example.community

import android.content.Context
import com.example.data.model.BlockEntry
import com.example.data.model.CallSession
import com.example.data.model.ChatMessage
import com.example.data.model.CommunityConnection
import com.example.data.model.CommunityIds
import com.example.data.model.CommunityProfile
import com.example.data.model.ContactRequest
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

object CommunityFirebaseProvider {
    private fun lookupStringResource(context: Context, name: String): String? {
        return runCatching {
            val resId = context.resources.getIdentifier(name, "string", context.packageName)
            if (resId == 0) return null
            context.getString(resId).trim().takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun getWebClientId(context: Context): String? =
        lookupStringResource(context, "default_web_client_id")

    fun getDatabaseId(context: Context): String? =
        lookupStringResource(context, "firestore_database_id")

    fun isConfigured(context: Context): Boolean {
        return runCatching {
            val hasApp = FirebaseApp.getApps(context).isNotEmpty()
            hasApp && getDatabaseId(context) != null && getWebClientId(context) != null
        }.getOrDefault(false)
    }

    fun getDatabase(context: Context): FirebaseFirestore? {
        return runCatching {
            if (!isConfigured(context)) return null
            val dbId = getDatabaseId(context) ?: return null
            FirebaseFirestore.getInstance(dbId)
        }.getOrNull()
    }

    fun safeCurrentUid(context: Context): String? {
        return runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) return null
            Firebase.auth.currentUser?.uid
        }.getOrNull()
    }

    fun safeCurrentDisplayName(context: Context): String {
        return runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) return ""
            Firebase.auth.currentUser?.displayName?.take(60).orEmpty()
        }.getOrDefault("")
    }
}

class CommunityRepository(
    private val db: FirebaseFirestore
) {
    private val estimate = DocumentSnapshot.ServerTimestampBehavior.ESTIMATE

    private fun requireUid(): String {
        return runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
            ?: throw IllegalStateException("Please sign in with Google first.")
    }

    fun currentUid(): String? = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()

    fun observeMyProfile(uid: String): Flow<CommunityProfile?> = callbackFlow {
        val reg = db.collection("community_profiles").document(uid)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val profile = snap?.takeIf { it.exists() }
                    ?.toObject(CommunityProfile::class.java, estimate)
                trySend(profile)
            }
        awaitClose { reg.remove() }
    }

    fun observeVisibleProfiles(): Flow<List<CommunityProfile>> = callbackFlow {
        val reg = db.collection("community_profiles")
            .whereEqualTo("visibility", "visible")
            .limit(100)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val items = snap?.documents
                    ?.mapNotNull { it.toObject(CommunityProfile::class.java, estimate) }
                    ?.sortedBy { it.displayNameLower }
                    .orEmpty()
                trySend(items)
            }
        awaitClose { reg.remove() }
    }

    fun observeMyRequests(uid: String): Flow<List<ContactRequest>> = callbackFlow {
        val reg = db.collection("contact_requests")
            .whereArrayContains("memberUids", uid)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val items = snap?.documents
                    ?.mapNotNull { it.toObject(ContactRequest::class.java, estimate) }
                    ?.sortedByDescending { it.updatedAt?.seconds ?: 0L }
                    .orEmpty()
                trySend(items)
            }
        awaitClose { reg.remove() }
    }

    fun observeMyConnections(uid: String): Flow<List<CommunityConnection>> = callbackFlow {
        val reg = db.collection("connections")
            .whereArrayContains("memberUids", uid)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val items = snap?.documents
                    ?.mapNotNull { it.toObject(CommunityConnection::class.java, estimate) }
                    ?.filter { it.status == "accepted" }
                    ?.sortedByDescending { it.updatedAt?.seconds ?: 0L }
                    .orEmpty()
                trySend(items)
            }
        awaitClose { reg.remove() }
    }

    fun observeMyBlocks(uid: String): Flow<List<BlockEntry>> = callbackFlow {
        val reg = db.collection("blocks")
            .whereEqualTo("blockerUid", uid)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val items = snap?.documents
                    ?.mapNotNull { it.toObject(BlockEntry::class.java, estimate) }
                    .orEmpty()
                trySend(items)
            }
        awaitClose { reg.remove() }
    }

    fun observeMessages(myUid: String, otherUid: String): Flow<List<ChatMessage>> = callbackFlow {
        val pair = CommunityIds.pairId(myUid, otherUid)
        val reg = db.collection("conversations").document(pair)
            .collection("messages")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .limit(150)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val items = snap?.documents
                    ?.mapNotNull { it.toObject(ChatMessage::class.java, estimate) }
                    .orEmpty()
                trySend(items)
            }
        awaitClose { reg.remove() }
    }

    fun observeMyCalls(uid: String): Flow<List<CallSession>> = callbackFlow {
        val reg = db.collection("calls")
            .whereArrayContains("memberUids", uid)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val items = snap?.documents
                    ?.mapNotNull { it.toObject(CallSession::class.java, estimate) }
                    ?.sortedByDescending { it.updatedAt?.seconds ?: 0L }
                    .orEmpty()
                trySend(items)
            }
        awaitClose { reg.remove() }
    }

    suspend fun saveProfile(
        displayName: String,
        visibleToOthers: Boolean,
        bio: String,
        language: String,
        isExisting: Boolean
    ): Result<Unit> {
        val uid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        if (!CommunityIds.isSafeDisplayName(displayName)) {
            return Result.failure(IllegalArgumentException("Please enter a name between 1 and 60 characters."))
        }
        val path = "community_profiles/$uid"
        val profile = CommunityProfile(
            uid = uid,
            displayName = displayName.trim().take(60),
            visibility = if (visibleToOthers) "visible" else "hidden",
            bio = bio.trim().take(200),
            language = language
        )
        return try {
            val docRef = db.collection("community_profiles").document(uid)
            if (isExisting) {
                docRef.update(profile.toUpdateMap()).await()
            } else {
                docRef.set(profile.toCreateMap(uid)).await()
            }
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    FirestoreErrorHandler.logAndFriendlyMessage(
                        e,
                        if (isExisting) OperationType.UPDATE else OperationType.CREATE,
                        path,
                        uid
                    )
                )
            )
        }
    }

    suspend fun sendContactRequest(
        myName: String,
        targetProfile: CommunityProfile
    ): Result<Unit> {
        val myUid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        val toUid = targetProfile.uid
        if (myUid == toUid) {
            return Result.failure(IllegalArgumentException("You cannot send a request to yourself."))
        }
        val reqId = CommunityIds.requestId(myUid, toUid)
        val path = "contact_requests/$reqId"
        return try {
            val ref = db.collection("contact_requests").document(reqId)
            val snap = ref.get().await()
            if (snap.exists()) {
                val existingStatus = snap.getString("status").orEmpty()
                if (existingStatus == "rejected" || existingStatus == "cancelled") {
                    ref.update(
                        mapOf(
                            "status" to "pending",
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    return Result.success(Unit)
                }
            } else {
                ref.set(
                    mapOf(
                        "fromUid" to myUid,
                        "toUid" to toUid,
                        "fromName" to myName.trim().ifBlank { "Member" }.take(60),
                        "toName" to targetProfile.displayName.trim().ifBlank { "Member" }.take(60),
                        "memberUids" to CommunityIds.sortedMembers(myUid, toUid),
                        "status" to "pending",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    FirestoreErrorHandler.logAndFriendlyMessage(e, OperationType.CREATE, path, myUid)
                )
            )
        }
    }

    suspend fun acceptRequest(request: ContactRequest): Result<Unit> {
        val myUid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        val pair = CommunityIds.pairId(request.fromUid, request.toUid)
        val (userAUid, userAName, userBUid, userBName) = if (request.fromUid < request.toUid) {
            listOf(request.fromUid, request.fromName, request.toUid, request.toName)
        } else {
            listOf(request.toUid, request.toName, request.fromUid, request.fromName)
        }
        return try {
            val batch = db.batch()
            val reqRef = db.collection("contact_requests").document(request.id)
            batch.update(
                reqRef,
                mapOf(
                    "status" to "accepted",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val connRef = db.collection("connections").document(pair)
            batch.set(
                connRef,
                mapOf(
                    "userAUid" to userAUid,
                    "userBUid" to userBUid,
                    "userAName" to userAName.take(60).ifBlank { "Member" },
                    "userBName" to userBName.take(60).ifBlank { "Member" },
                    "memberUids" to listOf(userAUid, userBUid),
                    "status" to "accepted",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    FirestoreErrorHandler.logAndFriendlyMessage(
                        e,
                        OperationType.WRITE,
                        "contact_requests/${request.id}",
                        myUid
                    )
                )
            )
        }
    }

    suspend fun updateRequestStatus(requestId: String, status: String): Result<Unit> {
        val myUid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        return try {
            db.collection("contact_requests").document(requestId)
                .update(
                    mapOf(
                        "status" to status,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    FirestoreErrorHandler.logAndFriendlyMessage(
                        e,
                        OperationType.UPDATE,
                        "contact_requests/$requestId",
                        myUid
                    )
                )
            )
        }
    }

    suspend fun blockUser(targetUid: String, reason: String = "Blocked by member"): Result<Unit> {
        val myUid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        val blockId = CommunityIds.blockId(myUid, targetUid)
        val pair = CommunityIds.pairId(myUid, targetUid)
        return try {
            db.collection("blocks").document(blockId).set(
                mapOf(
                    "blockerUid" to myUid,
                    "blockedUid" to targetUid,
                    "reason" to reason.trim().take(200),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            runCatching {
                val connRef = db.collection("connections").document(pair)
                val connSnap = connRef.get().await()
                if (connSnap.exists()) {
                    connRef.update(
                        mapOf(
                            "status" to "blocked",
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    FirestoreErrorHandler.logAndFriendlyMessage(e, OperationType.CREATE, "blocks/$blockId", myUid)
                )
            )
        }
    }

    suspend fun unblockUser(targetUid: String): Result<Unit> {
        val myUid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        val blockId = CommunityIds.blockId(myUid, targetUid)
        return try {
            db.collection("blocks").document(blockId).delete().await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    FirestoreErrorHandler.logAndFriendlyMessage(e, OperationType.DELETE, "blocks/$blockId", myUid)
                )
            )
        }
    }

    suspend fun reportUser(targetUid: String, reason: String, details: String): Result<Unit> {
        val myUid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        return try {
            db.collection("reports").add(
                mapOf(
                    "reporterUid" to myUid,
                    "reportedUid" to targetUid,
                    "reason" to reason.trim().ifBlank { "Safety concern" }.take(80),
                    "details" to details.trim().take(400),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    FirestoreErrorHandler.logAndFriendlyMessage(e, OperationType.CREATE, "reports", myUid)
                )
            )
        }
    }

    suspend fun sendTextMessage(otherUid: String, text: String): Result<Unit> {
        val myUid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        val clean = text.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Please type or speak a message first."))
        val pair = CommunityIds.pairId(myUid, otherUid)
        return try {
            db.collection("conversations").document(pair).collection("messages").add(
                mapOf(
                    "senderUid" to myUid,
                    "recipientUid" to otherUid,
                    "memberUids" to CommunityIds.sortedMembers(myUid, otherUid),
                    "type" to "text",
                    "text" to clean.take(2000),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    FirestoreErrorHandler.logAndFriendlyMessage(
                        e,
                        OperationType.CREATE,
                        "conversations/$pair/messages",
                        myUid
                    )
                )
            )
        }
    }

    suspend fun sendVoiceMessage(
        otherUid: String,
        transcript: String,
        audioBase64: String?,
        durationMs: Long
    ): Result<Unit> {
        val myUid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        val pair = CommunityIds.pairId(myUid, otherUid)
        val payload = linkedMapOf<String, Any?>(
            "senderUid" to myUid,
            "recipientUid" to otherUid,
            "memberUids" to CommunityIds.sortedMembers(myUid, otherUid),
            "type" to "voice",
            "text" to transcript.trim().ifBlank { "Voice message (${durationMs / 1000}s)" }.take(2000),
            "audioBase64" to audioBase64?.takeIf { it.length <= 120_000 },
            "durationMs" to durationMs.coerceIn(0L, 120_000L),
            "createdAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null }.mapValues { it.value!! }

        return try {
            db.collection("conversations").document(pair).collection("messages").add(payload).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    FirestoreErrorHandler.logAndFriendlyMessage(
                        e,
                        OperationType.CREATE,
                        "conversations/$pair/messages",
                        myUid
                    )
                )
            )
        }
    }

    suspend fun startCall(
        myName: String,
        otherUid: String,
        otherName: String,
        callType: String
    ): Result<String> {
        val myUid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        val pair = CommunityIds.pairId(myUid, otherUid)
        val safeType = if (callType == "video") "video" else "voice"
        return try {
            val docRef = db.collection("calls").add(
                mapOf(
                    "pairId" to pair,
                    "callerUid" to myUid,
                    "calleeUid" to otherUid,
                    "callerName" to myName.trim().ifBlank { "Member" }.take(60),
                    "calleeName" to otherName.trim().ifBlank { "Member" }.take(60),
                    "memberUids" to CommunityIds.sortedMembers(myUid, otherUid),
                    "callType" to safeType,
                    "status" to "ringing",
                    "cameraOn" to (safeType == "video"),
                    "micMuted" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(docRef.id)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    FirestoreErrorHandler.logAndFriendlyMessage(e, OperationType.CREATE, "calls", myUid)
                )
            )
        }
    }

    suspend fun updateCall(
        callId: String,
        status: String? = null,
        cameraOn: Boolean? = null,
        micMuted: Boolean? = null
    ): Result<Unit> {
        val myUid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        val updates = linkedMapOf<String, Any>(
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (status != null) updates["status"] = status
        if (cameraOn != null) updates["cameraOn"] = cameraOn
        if (micMuted != null) updates["micMuted"] = micMuted
        return try {
            db.collection("calls").document(callId).update(updates).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    FirestoreErrorHandler.logAndFriendlyMessage(e, OperationType.UPDATE, "calls/$callId", myUid)
                )
            )
        }
    }
}
