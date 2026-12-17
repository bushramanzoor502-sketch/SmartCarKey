package com.smartgarage.auth

import com.auth0.jwt.JWT
import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.algorithms.Algorithm
import com.smartgarage.ApiException
import com.smartgarage.SessionDto
import com.smartgarage.db.AccountRow
import com.smartgarage.db.ResetRow
import com.smartgarage.db.SessionRow
import com.smartgarage.db.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** PBKDF2-HMAC-SHA256 password hashes, stored as `pbkdf2_sha256$iterations$salt$hash` (JDK only, no extra dependency). */
class Passwords(private val iterations: Int = 310_000) {
    private val random = SecureRandom()

    fun hash(password: String): String {
        val salt = ByteArray(16).also(random::nextBytes)
        return "pbkdf2_sha256\$$iterations\$${b64(salt)}\$${b64(derive(password, salt, iterations))}"
    }

    fun verify(password: String, stored: String): Boolean {
        val parts = stored.split('$')
        if (parts.size != 4 || parts[0] != "pbkdf2_sha256") return false
        val iters = parts[1].toIntOrNull() ?: return false
        val salt = runCatching { Base64.getDecoder().decode(parts[2]) }.getOrNull() ?: return false
        val expected = runCatching { Base64.getDecoder().decode(parts[3]) }.getOrNull() ?: return false
        return MessageDigest.isEqual(derive(password, salt, iters), expected)
    }

    private fun derive(password: String, salt: ByteArray, iters: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iters, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun b64(b: ByteArray) = Base64.getEncoder().withoutPadding().encodeToString(b)
}

/** Counts failures per key in a fixed window; a key is blocked once it reaches [max] failures. */
class RateLimiter(private val max: Int, private val windowMs: Long, private val clock: () -> Long = System::currentTimeMillis) {
    private data class Bucket(val start: Long, val count: Int)
    private val buckets = ConcurrentHashMap<String, Bucket>()

    fun blocked(key: String): Boolean {
        val b = buckets[key] ?: return false
        if (clock() - b.start > windowMs) { buckets.remove(key); return false }
        return b.count >= max
    }

    fun hit(key: String) {
        val now = clock()
        if (buckets.size > 50_000) buckets.entries.removeIf { now - it.value.start > windowMs }
        buckets.compute(key) { _, b -> if (b == null || now - b.start > windowMs) Bucket(now, 1) else b.copy(count = b.count + 1) }
    }

    fun clear(key: String) { buckets.remove(key) }
}

/** Sends transactional email (password-reset codes). */
fun interface Mailer {
    suspend fun send(to: String, subject: String, text: String)
}

/**
 * Email + password accounts. Access tokens are short-lived JWTs carrying the account id (`sub`)
 * and the device session (`sid`), so signing out or changing the password takes effect at once.
 * Refresh tokens rotate on every use and are stored only as hashes. A Smartcar vehicle belongs to
 * the account, so it survives reinstalls and shows up on every device the user signs in on.
 */
class AccountAuth(
    private val store: Store,
    secret: String,
    private val mailer: Mailer? = null,
    private val passwords: Passwords = Passwords(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val log = LoggerFactory.getLogger("auth")
    private val algorithm = Algorithm.HMAC256(secret)
    val verifier: JWTVerifier = JWT.require(algorithm).withIssuer(ISSUER).withAudience(AUDIENCE).build()
    private val random = SecureRandom()

    private val loginByEmail = RateLimiter(8, 15 * 60_000L, clock)
    private val loginByIp = RateLimiter(40, 15 * 60_000L, clock)
    private val signupByIp = RateLimiter(10, 60 * 60_000L, clock)
    private val resetByEmail = RateLimiter(3, 15 * 60_000L, clock)
    private val resetByIp = RateLimiter(10, 15 * 60_000L, clock)

    /** A hash to verify against when the email is unknown, so timing doesn't reveal which emails exist. */
    private val dummyHash by lazy { passwords.hash(UUID.randomUUID().toString()) }

    val passwordResetEnabled: Boolean get() = mailer != null

    suspend fun signup(email: String, password: String, ip: String): SessionDto = io {
        val e = normalize(email)
        checkPassword(password)
        if (signupByIp.blocked(ip)) throw tooMany()
        signupByIp.hit(ip)
        val row = AccountRow(UUID.randomUUID().toString(), e, passwords.hash(password), clock())
        if (!store.createAccount(row)) throw ApiException(409, "email_taken", "An account with this email already exists. Log in instead.")
        log.info("account_created")
        newSession(row)
    }

    suspend fun login(email: String, password: String, ip: String): SessionDto = io {
        val e = email.trim().lowercase()
        if (loginByEmail.blocked(e) || loginByIp.blocked(ip)) throw tooMany()
        val row = store.accountByEmail(e)
        val ok = passwords.verify(password, row?.passwordHash ?: dummyHash) && row != null
        if (!ok) {
            loginByEmail.hit(e); loginByIp.hit(ip)
            throw ApiException(401, "invalid_credentials", "Wrong email or password.")
        }
        loginByEmail.clear(e)
        newSession(row!!)
    }

    /** Rotating refresh: the old token stops working the moment a new one is issued. Null when invalid or expired. */
    suspend fun refresh(token: String): SessionDto? = io {
        val s = store.sessionByRefresh(sha256(token)) ?: return@io null
        if (s.refreshExpiresAt < clock()) { store.deleteSession(s.id); return@io null }
        val account = store.account(s.accountId) ?: return@io null
        val next = newRefresh()
        if (!store.rotateSession(s.id, s.refreshHash, sha256(next), clock() + REFRESH_TTL_MS)) return@io null
        issue(account, s.id, next)
    }

    suspend fun logout(sessionId: String) = io { store.deleteSession(sessionId) }

    fun sessionValid(sessionId: String, accountId: String) = store.sessionValid(sessionId, accountId)

    suspend fun email(accountId: String): String = io { store.account(accountId)?.email } ?: throw ApiException(401, "session_expired", "Sign in again.")

    /** Changes the password and signs out every other device. */
    suspend fun changePassword(accountId: String, sessionId: String, current: String, new: String) = io {
        val row = store.account(accountId) ?: throw ApiException(401, "session_expired", "Sign in again.")
        if (!passwords.verify(current, row.passwordHash)) throw ApiException(401, "invalid_credentials", "Your current password is wrong.")
        checkPassword(new)
        store.updatePassword(accountId, passwords.hash(new))
        store.deleteSessions(accountId, keep = sessionId)
    }

    /** For destructive actions (account deletion): the password must be re-entered. */
    suspend fun confirmPassword(accountId: String, password: String) = io {
        val row = store.account(accountId) ?: throw ApiException(401, "session_expired", "Sign in again.")
        if (!passwords.verify(password, row.passwordHash)) throw ApiException(401, "invalid_credentials", "Wrong password.")
    }

    /** Always succeeds from the caller's view, so it can't be used to find out which emails have accounts. */
    suspend fun requestPasswordReset(email: String, ip: String) {
        val m = mailer ?: throw ApiException(501, "reset_unavailable", "Password reset isn't available yet. Contact support.")
        val e = email.trim().lowercase()
        if (resetByEmail.blocked(e) || resetByIp.blocked(ip)) throw tooMany()
        resetByEmail.hit(e); resetByIp.hit(ip)
        val row = io { store.accountByEmail(e) } ?: return
        val code = (random.nextInt(900_000) + 100_000).toString()
        io { store.saveReset(ResetRow(row.id, sha256(code), clock() + RESET_TTL_MS, 0)) }
        try {
            m.send(
                row.email, "Your SmartGarage password reset code",
                "Your SmartGarage password reset code is $code\n\nIt expires in 15 minutes. If you didn't ask for this, ignore this email.",
            )
        } catch (t: Throwable) {
            log.warn("reset_email_failed {}", t.javaClass.simpleName)
            throw ApiException(502, "email_failed", "We couldn't send the email. Try again later.")
        }
    }

    /** Sets a new password from an emailed code, signs out every device, and signs this one in. */
    suspend fun resetPassword(email: String, code: String, newPassword: String): SessionDto = io {
        mailer ?: throw ApiException(501, "reset_unavailable", "Password reset isn't available yet. Contact support.")
        val invalid = ApiException(400, "invalid_code", "That code is wrong or has expired. Ask for a new one.")
        val row = store.accountByEmail(email.trim().lowercase()) ?: throw invalid
        val r = store.reset(row.id) ?: throw invalid
        if (r.expiresAt < clock() || r.attempts >= 5) { store.deleteReset(row.id); throw invalid }
        if (!MessageDigest.isEqual(sha256(code.trim()).toByteArray(), r.codeHash.toByteArray())) { store.bumpResetAttempts(row.id); throw invalid }
        checkPassword(newPassword)
        store.updatePassword(row.id, passwords.hash(newPassword))
        store.deleteReset(row.id)
        store.deleteSessions(row.id)
        newSession(row)
    }

    suspend fun deleteAccount(accountId: String) = io { store.deleteAccount(accountId) }

    // ---------------- internals ----------------

    private fun newSession(row: AccountRow): SessionDto {
        val sid = UUID.randomUUID().toString()
        val refresh = newRefresh()
        store.createSession(SessionRow(sid, row.id, sha256(refresh), clock() + REFRESH_TTL_MS, clock()))
        return issue(row, sid, refresh)
    }

    private fun issue(row: AccountRow, sid: String, refresh: String) = SessionDto(
        accessToken = JWT.create().withIssuer(ISSUER).withAudience(AUDIENCE).withSubject(row.id).withClaim("sid", sid)
            .withExpiresAt(Date(clock() + ACCESS_TTL_MS)).sign(algorithm),
        refreshToken = refresh,
        expiresInSeconds = ACCESS_TTL_MS / 1000,
        email = row.email,
    )

    private fun normalize(email: String): String {
        val e = email.trim().lowercase()
        if (e.length > 254 || !EMAIL.matches(e)) throw ApiException(400, "invalid_email", "Enter a valid email address.")
        return e
    }

    private fun checkPassword(p: String) {
        if (p.length < 8) throw ApiException(400, "weak_password", "Use at least 8 characters for your password.")
        if (p.length > 128) throw ApiException(400, "weak_password", "Use at most 128 characters for your password.")
    }

    private fun tooMany() = ApiException(429, "too_many_attempts", "Too many attempts. Wait a few minutes and try again.", retryAfterSeconds = 15 * 60)

    private fun newRefresh(): String = ByteArray(32).also(random::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    companion object {
        const val ISSUER = "smartgarage"
        const val AUDIENCE = "smartgarage-app"
        const val ACCESS_TTL_MS = 60 * 60_000L
        const val REFRESH_TTL_MS = 180L * 24 * 60 * 60_000
        const val RESET_TTL_MS = 15 * 60_000L
        private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

        fun sha256(t: String): String = MessageDigest.getInstance("SHA-256").digest(t.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
