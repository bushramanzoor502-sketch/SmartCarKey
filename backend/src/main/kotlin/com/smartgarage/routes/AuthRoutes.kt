package com.smartgarage.routes

import com.smartgarage.AccountDto
import com.smartgarage.ApiException
import com.smartgarage.AppConfigDto
import com.smartgarage.ChangePasswordRequest
import com.smartgarage.ForgotPasswordRequest
import com.smartgarage.LoginRequest
import com.smartgarage.PasswordConfirmRequest
import com.smartgarage.RefreshRequest
import com.smartgarage.ResetPasswordRequest
import com.smartgarage.SignupRequest
import com.smartgarage.auth.AccountAuth
import com.smartgarage.service.GarageService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.plugins.origin
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post

/** The signed-in account (JWT `sub`). Every vehicle belongs to exactly one account. */
fun ApplicationCall.ownerId(): String =
    principal<JWTPrincipal>()?.payload?.subject ?: throw ApiException(401, "session_expired", "Sign in again.")

/** This device's session (JWT `sid`). */
fun ApplicationCall.sessionId(): String =
    principal<JWTPrincipal>()?.payload?.getClaim("sid")?.asString() ?: throw ApiException(401, "session_expired", "Sign in again.")

/** Client IP for rate limiting. Render and most hosts put the real client first in X-Forwarded-For. */
fun ApplicationCall.clientIp(): String =
    request.headers["X-Forwarded-For"]?.substringBefore(',')?.trim()?.takeIf { it.isNotEmpty() } ?: request.origin.remoteHost

/** Email + password accounts. Still behind the X-App-Key check like every /api route. */
fun Route.authRoutes(auth: AccountAuth, garage: GarageService, connectMode: String) {
    get("/api/config") { call.respond(AppConfigDto(passwordReset = auth.passwordResetEnabled, connectMode = connectMode)) }

    post("/api/auth/signup") {
        val r = call.receive<SignupRequest>()
        call.respond(HttpStatusCode.Created, auth.signup(r.email, r.password, call.clientIp()))
    }
    post("/api/auth/login") {
        val r = call.receive<LoginRequest>()
        call.respond(auth.login(r.email, r.password, call.clientIp()))
    }
    post("/api/auth/refresh") {
        val token = call.receive<RefreshRequest>().refreshToken
        call.respond(auth.refresh(token) ?: throw ApiException(401, "session_expired", "Your session expired. Log in again."))
    }
    post("/api/auth/password/forgot") {
        auth.requestPasswordReset(call.receive<ForgotPasswordRequest>().email, call.clientIp())
        call.respond(HttpStatusCode.Accepted, mapOf("status" to "sent_if_registered"))
    }
    post("/api/auth/password/reset") {
        val r = call.receive<ResetPasswordRequest>()
        call.respond(auth.resetPassword(r.email, r.code, r.newPassword))
    }

    authenticate("user") {
        get("/api/account") { call.respond(AccountDto(auth.email(call.ownerId()))) }
        post("/api/auth/logout") {
            auth.logout(call.sessionId())
            call.respond(HttpStatusCode.NoContent)
        }
        post("/api/auth/password/change") {
            val r = call.receive<ChangePasswordRequest>()
            auth.changePassword(call.ownerId(), call.sessionId(), r.currentPassword, r.newPassword)
            call.respond(HttpStatusCode.NoContent)
        }
        // Account deletion (required by Google Play): password re-entry, Smartcar connections revoked, all data removed.
        delete("/api/account") {
            val owner = call.ownerId()
            auth.confirmPassword(owner, call.receive<PasswordConfirmRequest>().password)
            garage.disconnectAll(owner)
            auth.deleteAccount(owner)
            call.respond(HttpStatusCode.NoContent)
        }
    }
}
