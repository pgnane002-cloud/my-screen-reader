package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

object CommunityIds {
    fun pairId(uidA: String, uidB: String): String {
        return if (uidA < uidB) "${uidA}_${uidB}" else "${uidB}_${uidA}"
    }

    fun requestId(fromUid: String, toUid: String): String = "${fromUid}_${toUid}"

    fun blockId(blockerUid: String, blockedUid: String): String = "${blockerUid}_${blockedUid}"

    fun sortedMembers(uidA: String, uidB: String): List<String> {
        return if (uidA < uidB) listOf(uidA, uidB) else listOf(uidB, uidA)
    }

    fun isSafeDisplayName(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed.isNotEmpty() && trimmed.length <= 60
    }
}

@Keep
@IgnoreExtraProperties
data class CommunityProfile(
    @DocumentId val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val displayNameLower: String = "",
    val visibility: String = "visible",
    val bio: String = "",
    val language: String = "te",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun isVisibleToOthers(): Boolean = visibility == "visible"

    fun toCreateMap(ownerUid: String): Map<String, Any> {
        val cleanName = displayName.trim().take(60)
        return mapOf(
            "uid" to ownerUid,
            "displayName" to cleanName,
            "displayNameLower" to cleanName.lowercase(),
            "visibility" to if (visibility == "hidden") "hidden" else "visible",
            "bio" to bio.trim().take(200),
            "language" to language.trim().take(16).ifBlank { "en" },
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    fun toUpdateMap(): Map<String, Any> {
        val cleanName = displayName.trim().take(60)
        return mapOf(
            "displayName" to cleanName,
            "displayNameLower" to cleanName.lowercase(),
            "visibility" to if (visibility == "hidden") "hidden" else "visible",
            "bio" to bio.trim().take(200),
            "language" to language.trim().take(16).ifBlank { "en" },
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

@Keep
@IgnoreExtraProperties
data class ContactRequest(
    @DocumentId val id: String = "",
    val fromUid: String = "",
    val toUid: String = "",
    val fromName: String = "",
    val toName: String = "",
    val memberUids: List<String> = emptyList(),
    val status: String = "pending",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CommunityConnection(
    @DocumentId val id: String = "",
    val userAUid: String = "",
    val userBUid: String = "",
    val userAName: String = "",
    val userBName: String = "",
    val memberUids: List<String> = emptyList(),
    val status: String = "accepted",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun otherUid(myUid: String): String = if (userAUid == myUid) userBUid else userAUid
    fun otherName(myUid: String): String = if (userAUid == myUid) userBName else userAName
}

@Keep
@IgnoreExtraProperties
data class BlockEntry(
    @DocumentId val id: String = "",
    val blockerUid: String = "",
    val blockedUid: String = "",
    val reason: String = "",
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val senderUid: String = "",
    val recipientUid: String = "",
    val memberUids: List<String> = emptyList(),
    val type: String = "text",
    val text: String = "",
    val audioBase64: String? = null,
    val durationMs: Long? = null,
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CallSession(
    @DocumentId val id: String = "",
    val pairId: String = "",
    val callerUid: String = "",
    val calleeUid: String = "",
    val callerName: String = "",
    val calleeName: String = "",
    val memberUids: List<String> = emptyList(),
    val callType: String = "voice",
    val status: String = "ringing",
    val cameraOn: Boolean = false,
    val micMuted: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun otherUid(myUid: String): String = if (callerUid == myUid) calleeUid else callerUid
    fun otherName(myUid: String): String = if (callerUid == myUid) calleeName else callerName
}
