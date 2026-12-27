package com.example.community

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestoreException
import org.json.JSONObject

enum class OperationType {
    CREATE,
    UPDATE,
    DELETE,
    LIST,
    GET,
    WRITE
}

object FirestoreErrorHandler {
    private const val TAG = "CommunityFirestore"

    fun logAndFriendlyMessage(
        error: Throwable,
        operation: OperationType,
        path: String,
        uid: String?
    ): String {
        val code = (error as? FirebaseFirestoreException)?.code?.name ?: error::class.java.simpleName
        val info = runCatching {
            JSONObject()
                .put("error", error.message ?: "Unknown error")
                .put("code", code)
                .put("operationType", operation.name)
                .put("path", path)
                .put("uid", uid ?: "")
                .toString()
        }.getOrDefault("$operation $path: ${error.message}")
        Log.e(TAG, info, error)

        return when ((error as? FirebaseFirestoreException)?.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                "Access blocked. You can only message or call accepted contacts who have not blocked you."
            FirebaseFirestoreException.Code.UNAVAILABLE ->
                "Cannot reach Community server right now. Check your internet connection."
            FirebaseFirestoreException.Code.UNAUTHENTICATED ->
                "Please sign in with Google first to use Community."
            FirebaseFirestoreException.Code.FAILED_PRECONDITION ->
                "Community could not complete that request right now. Please try again."
            FirebaseFirestoreException.Code.NOT_FOUND ->
                "That item is no longer available."
            else ->
                "Could not finish that action. Please check your internet and try again."
        }
    }
}
