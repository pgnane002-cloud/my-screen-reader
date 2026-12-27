package com.example.community

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

object GoogleAuthHelper {

    /**
     * Silent auto sign-in attempt using already-authorized Google credentials.
     * Fails quietly without prompting if the user hasn't signed in before.
     */
    suspend fun attemptAutoSignIn(context: Context): Result<String?> {
        if (!CommunityFirebaseProvider.isConfigured(context)) {
            return Result.success(null)
        }
        val existingUid = CommunityFirebaseProvider.safeCurrentUid(context)
        if (existingUid != null) {
            return Result.success(existingUid)
        }
        val activity = context.findActivity() ?: return Result.success(null)
        val serverClientId = CommunityFirebaseProvider.getWebClientId(context)
        if (serverClientId.isNullOrBlank()) return Result.success(null)

        return try {
            val credentialManager = CredentialManager.create(activity)
            val option = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(true)
                .setServerClientId(serverClientId)
                .setAutoSelectEnabled(true)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(option)
                .build()
            val response = credentialManager.getCredential(activity, request)
            val credential = response.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                val authResult = Firebase.auth
                    .signInWithCredential(GoogleAuthProvider.getCredential(googleIdToken, null))
                    .await()
                Result.success(authResult.user?.uid)
            } else {
                Result.success(null)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: NoCredentialException) {
            Result.success(null)
        } catch (_: GetCredentialCancellationException) {
            Result.success(null)
        } catch (_: Exception) {
            Result.success(null)
        }
    }

    /**
     * Explicit interactive Google Sign-In triggered by the user tapping Sign In.
     */
    suspend fun signInWithGoogle(context: Context): Result<String> {
        val activity = context.findActivity()
            ?: return Result.failure(IllegalStateException("Could not open sign-in screen. Please restart the app and try again."))
        val serverClientId = CommunityFirebaseProvider.getWebClientId(context)
        if (!CommunityFirebaseProvider.isConfigured(context) || serverClientId.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Community is not connected yet. Firebase is not set up in this build."))
        }

        return try {
            val credentialManager = CredentialManager.create(activity)
            val option = GetSignInWithGoogleOption.Builder(serverClientId).build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(option)
                .build()
            val response = credentialManager.getCredential(activity, request)
            val credential = response.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val idToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                val authResult = Firebase.auth
                    .signInWithCredential(GoogleAuthProvider.getCredential(idToken, null))
                    .await()
                val uid = authResult.user?.uid
                    ?: return Result.failure(IllegalStateException("Sign-in did not return an account ID."))
                Result.success(uid)
            } else {
                Result.failure(IllegalStateException("That account type is not supported. Please pick a Google account."))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: GetCredentialCancellationException) {
            Result.failure(IllegalStateException("Sign-in cancelled."))
        } catch (_: GoogleIdTokenParsingException) {
            Result.failure(IllegalStateException("Could not verify your Google sign-in. Please try again."))
        } catch (e: GetCredentialException) {
            Result.failure(IllegalStateException(e.errorMessage?.toString() ?: "Google sign-in is unavailable right now."))
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Sign-in failed. Please check your internet and try again."))
        }
    }

    suspend fun signOut(context: Context) {
        withContext(NonCancellable) {
            runCatching { Firebase.auth.signOut() }
            runCatching {
                CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
            }
        }
    }
}
