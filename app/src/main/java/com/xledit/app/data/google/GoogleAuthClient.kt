package com.xledit.app.data.google

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.xledit.app.core.result.AppError
import com.xledit.app.core.result.AppResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume

class GoogleAuthClient(private val context: Context) {

    private val authMutex = Mutex()
    private val _pendingConsent = MutableSharedFlow<IntentSender>(extraBufferCapacity = 1)
    val pendingConsent: SharedFlow<IntentSender> = _pendingConsent.asSharedFlow()

    @Volatile
    private var inFlightResolution: CompletableDeferred<AppResult<String>>? = null

    suspend fun requestDriveAccessToken(): AppResult<String> = authMutex.withLock {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive")))
            .build()

        val initialResult = suspendCancellableCoroutine { cont ->
            Identity.getAuthorizationClient(context)
                .authorize(request)
                .addOnSuccessListener { authResult ->
                    if (!cont.isActive) return@addOnSuccessListener
                    if (authResult.hasResolution()) {
                        val pi = authResult.pendingIntent
                        if (pi == null) {
                            cont.resume(AppResult.Failure(AppError.AuthNotConfigured()))
                        } else {
                            cont.resume(AppResult.Success(ResolutionNeeded(pi.intentSender)))
                        }
                    } else {
                        val token = authResult.accessToken
                        if (token.isNullOrBlank()) {
                            cont.resume(AppResult.Failure(AppError.AuthRequired("No access token returned.")))
                        } else {
                            cont.resume(AppResult.Success(TokenReady(token)))
                        }
                    }
                }
                .addOnFailureListener { ex ->
                    if (!cont.isActive) return@addOnFailureListener
                    cont.resume(AppResult.Failure(mapAuthException(ex)))
                }
        }

        return@withLock when (initialResult) {
            is AppResult.Failure -> initialResult
            is AppResult.Success -> when (val step = initialResult.data) {
                is TokenReady -> AppResult.Success(step.token)
                is ResolutionNeeded -> {
                    val deferred = CompletableDeferred<AppResult<String>>()
                    inFlightResolution = deferred
                    _pendingConsent.tryEmit(step.intentSender)
                    try {
                        deferred.await()
                    } finally {
                        inFlightResolution = null
                    }
                }
            }
        }
    }

    fun onActivityResult(resultCode: Int, data: Intent?) {
        val deferred = inFlightResolution ?: return
        if (resultCode != Activity.RESULT_OK) {
            deferred.complete(AppResult.Failure(AppError.AuthRequired("Google sign-in was cancelled.")))
            return
        }
        try {
            val authResult = Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(data)
            val token = authResult.accessToken
            if (token.isNullOrBlank()) {
                deferred.complete(AppResult.Failure(AppError.AuthRequired("Google sign-in did not provide an access token.")))
            } else {
                deferred.complete(AppResult.Success(token))
            }
        } catch (ex: ApiException) {
            deferred.complete(AppResult.Failure(mapAuthException(ex)))
        } catch (t: Throwable) {
            deferred.complete(AppResult.Failure(AppError.AuthRequired("Google sign-in failed: ${t.message}")))
        }
    }

    private fun mapAuthException(ex: Exception): AppError {
        if (ex is ApiException) {
            return AppError.AuthNotConfigured(details = "ApiException statusCode=${ex.statusCode}: ${ex.message}")
        }
        return AppError.AuthNotConfigured(details = ex.message)
    }

    private sealed interface AuthStep
    private data class TokenReady(val token: String) : AuthStep
    private data class ResolutionNeeded(val intentSender: IntentSender) : AuthStep
}
