package com.smartgarage.android.data.remote

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.functions.FirebaseFunctionsException
import java.io.IOException
import java.io.InterruptedIOException
import kotlinx.serialization.SerializationException

/** A failed backend call. The message can be shown to the user. */
class BackendException(message: String, val code: String? = null) : RuntimeException(message) {
    /** The answer didn't arrive, so what happened on the server is unknown. */
    val isNetwork: Boolean get() = code == "timeout" || code == "unreachable" || code == "offline"
}

internal fun sessionExpired() = BackendException("Your session expired. Log in again.", "session_expired")

/** Any failure from Firebase as a [BackendException] in plain language. */
internal fun explain(e: Exception): BackendException = when (e) {
    is BackendException -> e
    is FirebaseFunctionsException -> explainFunction(e)
    is FirebaseAuthWeakPasswordException -> BackendException("Choose a stronger password, with at least 8 characters.", "weak_password")
    is FirebaseAuthUserCollisionException -> BackendException("An account with this email already exists. Sign in instead.", "email_taken")
    is FirebaseAuthInvalidUserException, is FirebaseAuthInvalidCredentialsException ->
        if ((e as FirebaseAuthException).errorCode == "ERROR_INVALID_EMAIL") BackendException("Enter a valid email address.", "invalid_email")
        else BackendException("The email or password isn't right.", "invalid_credentials")
    is FirebaseTooManyRequestsException -> BackendException("Too many attempts. Wait a few minutes and try again.", "too_many_attempts")
    is FirebaseNetworkException, is IOException -> unreachable()
    is SerializationException, is IllegalArgumentException -> BackendException("The server sent an answer the app can't read. Update the app and try again.", "bad_answer")
    else -> BackendException("Something went wrong. Try again in a moment.")
}

private fun unreachable() = BackendException("Can't reach the server right now. Try again in a moment.", "unreachable")
private fun timeout() = BackendException("The server is taking too long to answer. Wait a moment and try again.", "timeout")

private fun explainFunction(e: FirebaseFunctionsException): BackendException {
    // Our own errors carry a code and an HTTP-like status (functions/src/errors.ts).
    val details = e.details as? Map<*, *>
    val code = details?.get("code") as? String
    if (code != null) return BackendException(friendlyError((details["status"] as? Number)?.toInt() ?: 0, code) ?: e.message ?: "Request failed", code)
    return when (e.code) {
        FirebaseFunctionsException.Code.DEADLINE_EXCEEDED -> timeout()
        FirebaseFunctionsException.Code.UNAUTHENTICATED -> BackendException("The server couldn't verify this copy of the app. Install it from Google Play.", "app_check")
        else -> when (e.cause) {
            is InterruptedIOException -> timeout()
            is IOException -> unreachable()
            else -> BackendException("The server has a problem right now. Try again in a few minutes.", "server_error")
        }
    }
}

/** Plain-language messages for the errors a real car commonly returns. Null keeps the server's own message. */
private fun friendlyError(status: Int, code: String): String? {
    val c = code.uppercase()
    return when {
        c == "RATE_LIMITED" -> "Too many requests to this car. Wait a minute and try again."
        c == "COMMAND_IN_PROGRESS" -> "Another command is still running on this car. Wait a few seconds and try again."
        c == "VEHICLE_UNREACHABLE" -> "The car is asleep or out of coverage. Try again in a moment."
        c == "ACCESS_REVOKED" -> "Smartcar access to this car was revoked or expired. Connect it again."
        c == "PERMISSION_MISSING" -> "This car's owner didn't allow that in Smartcar Connect. Connect it again to allow it."
        c == "NOT_CAPABLE" || status == 501 -> "This vehicle's make doesn't support this command through Smartcar."
        else -> null
    }
}
