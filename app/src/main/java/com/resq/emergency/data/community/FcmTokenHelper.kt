package com.resq.emergency.data.community

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

object FcmTokenHelper {
    fun isFirebaseInitialized(context: Context): Boolean =
        runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)

    suspend fun fetchToken(context: Context): Result<String> {
        if (!isFirebaseInitialized(context)) {
            return Result.failure(
                IllegalStateException("Push notifications require Firebase configuration (google-services.json)."),
            )
        }
        return suspendCancellableCoroutine { continuation ->
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (!continuation.isActive) return@addOnCompleteListener
                if (task.isSuccessful && !task.result.isNullOrBlank()) {
                    continuation.resume(Result.success(task.result))
                } else {
                    continuation.resume(
                        Result.failure(
                            task.exception ?: IllegalStateException("Could not obtain push notification token."),
                        ),
                    )
                }
            }
        }
    }
}

