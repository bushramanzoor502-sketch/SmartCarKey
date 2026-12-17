package com.smartgarage.db

import java.net.URI
import java.net.URLDecoder
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.SQLException

/** A user account. The password is stored only as a PBKDF2 hash (see `auth/Passwords`). */
data class AccountRow(val id: String, val email: String, val passwordHash: String, val createdAt: Long)

/** One signed-in device. Its refresh token is stored only as a SHA-256 hash and rotates on every use. */
data class SessionRow(val id: String, val accountId: String, val refreshHash: String, val refreshExpiresAt: Long, val createdAt: Long)

/** A pending password-reset code (hashed), with a failed-attempt counter. */
data class ResetRow(val accountId: String, val codeHash: String, val expiresAt: Long, val attempts: Int)

/**
 * A vehicle this account connected through Smartcar Connect. `scUserId` is the Smartcar user id
 * (`sc-user-id`); it is never logged and never returned to the app.
 */
data class VehicleLinkRow(
    val ownerId: String, val vehicleId: String, val scUserId: String, val connectionId: String,
    val permissions: List<String>, val make: String?, val model: String?, val year: Int?,
    val powertrainType: String?, val mode: String?, val linkedAt: Long,
)

/** A command sent to Smartcar for one of the account's vehicles (for status lookups and audit). */
data class CommandRow(val executionId: String, val ownerId: String, val vehicleId: String, val type: String, val status: String, val at: Long)

/**
 * Plain-JDBC persistence that runs on H2 (local runs, tests) and Postgres (production, e.g. Neon).
 * Only portable SQL is used: upserts are delete+insert in one transaction. Every vehicle query is
 * scoped to an owner, so other accounts' vehicles look like "not found".
 */
class Store(private val jdbcUrl: String, private val user: String? = "sa", private val password: String? = "") {
    private val lock = Any()
    private var conn: Connection? = null

    init {
        listOf(
            """CREATE TABLE IF NOT EXISTS accounts(id VARCHAR(36) PRIMARY KEY, email VARCHAR(254) NOT NULL UNIQUE,
               password_hash VARCHAR(200) NOT NULL, created_at BIGINT NOT NULL)""",
            """CREATE TABLE IF NOT EXISTS sessions(id VARCHAR(36) PRIMARY KEY, account_id VARCHAR(36) NOT NULL,
               refresh_hash VARCHAR(64) NOT NULL, refresh_expires_at BIGINT NOT NULL, created_at BIGINT NOT NULL)""",
            "CREATE INDEX IF NOT EXISTS idx_sessions_refresh ON sessions(refresh_hash)",
            "CREATE INDEX IF NOT EXISTS idx_sessions_account ON sessions(account_id)",
            """CREATE TABLE IF NOT EXISTS password_resets(account_id VARCHAR(36) PRIMARY KEY, code_hash VARCHAR(64) NOT NULL,
               expires_at BIGINT NOT NULL, attempts INT NOT NULL)""",
            """CREATE TABLE IF NOT EXISTS owner_vehicles(owner_id VARCHAR(36) NOT NULL, vehicle_id VARCHAR(80) NOT NULL,
               sc_user_id VARCHAR(80) NOT NULL, connection_id VARCHAR(80) NOT NULL, permissions VARCHAR(2000) NOT NULL,
               make VARCHAR(60), model VARCHAR(60), model_year INT, powertrain VARCHAR(20), mode VARCHAR(16),
               linked_at BIGINT NOT NULL, PRIMARY KEY(owner_id, vehicle_id))""",
            "CREATE INDEX IF NOT EXISTS idx_owner_vehicles_vehicle ON owner_vehicles(vehicle_id)",
            """CREATE TABLE IF NOT EXISTS owner_commands(execution_id VARCHAR(80) PRIMARY KEY, owner_id VARCHAR(36) NOT NULL,
               vehicle_id VARCHAR(80) NOT NULL, type VARCHAR(40) NOT NULL, status VARCHAR(16) NOT NULL, at BIGINT NOT NULL)""",
        ).forEach { sql -> tx { c -> c.createStatement().use { it.execute(sql) } } }
    }

    private fun open(): Connection =
        (if (user != null) DriverManager.getConnection(jdbcUrl, user, password) else DriverManager.getConnection(jdbcUrl))

    /**
     * Runs [block] on the shared connection. Hosted Postgres (Neon) drops idle connections, so a
     * connection-class failure (SQLState 08xxx, or a closed connection) reopens once and retries.
     */
    private fun <T> tx(block: (Connection) -> T): T = synchronized(lock) {
        try {
            block(conn ?: open().also { conn = it })
        } catch (e: SQLException) {
            val dead = e.sqlState?.startsWith("08") == true || runCatching { conn?.isClosed != false || conn?.isValid(2) != true }.getOrDefault(true)
            if (!dead) throw e
            runCatching { conn?.close() }
            block(open().also { conn = it })
        }
    }

    /** Several statements atomically. */
    private fun <T> atomic(block: (Connection) -> T): T = tx { c ->
        c.autoCommit = false
        try {
            block(c).also { c.commit() }
        } catch (e: Throwable) {
            runCatching { c.rollback() }
            throw e
        } finally {
            runCatching { c.autoCommit = true }
        }
    }

    private fun <T> Connection.query(sql: String, vararg args: Any?, map: ResultSet.() -> T): List<T> =
        prepareStatement(sql).use { ps ->
            args.forEachIndexed { i, a -> ps.setObject(i + 1, a) }
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.map()) } }
        }

    private fun Connection.update(sql: String, vararg args: Any?): Int =
        prepareStatement(sql).use { ps -> args.forEachIndexed { i, a -> ps.setObject(i + 1, a) }; ps.executeUpdate() }

    private fun <T> query(sql: String, vararg args: Any?, map: ResultSet.() -> T): List<T> = tx { it.query(sql, *args, map = map) }
    private fun update(sql: String, vararg args: Any?): Int = tx { it.update(sql, *args) }

    // ---------------- accounts ----------------

    private fun ResultSet.account() = AccountRow(getString(1), getString(2), getString(3), getLong(4))

    /** False when the email is already registered. */
    fun createAccount(r: AccountRow): Boolean = atomic { c ->
        if (c.query("SELECT 1 FROM accounts WHERE email=?", r.email) { 1 }.isNotEmpty()) return@atomic false
        c.update("INSERT INTO accounts(id,email,password_hash,created_at) VALUES(?,?,?,?)", r.id, r.email, r.passwordHash, r.createdAt)
        true
    }
    fun accountByEmail(email: String) = query("SELECT id,email,password_hash,created_at FROM accounts WHERE email=?", email) { account() }.firstOrNull()
    fun account(id: String) = query("SELECT id,email,password_hash,created_at FROM accounts WHERE id=?", id) { account() }.firstOrNull()
    fun updatePassword(id: String, hash: String) { update("UPDATE accounts SET password_hash=? WHERE id=?", hash, id) }

    /** Removes the account and everything it owns. */
    fun deleteAccount(id: String) = atomic { c ->
        c.update("DELETE FROM owner_commands WHERE owner_id=?", id)
        c.update("DELETE FROM owner_vehicles WHERE owner_id=?", id)
        c.update("DELETE FROM sessions WHERE account_id=?", id)
        c.update("DELETE FROM password_resets WHERE account_id=?", id)
        c.update("DELETE FROM accounts WHERE id=?", id)
    }

    // ---------------- sessions ----------------

    fun createSession(r: SessionRow) {
        update("INSERT INTO sessions(id,account_id,refresh_hash,refresh_expires_at,created_at) VALUES(?,?,?,?,?)", r.id, r.accountId, r.refreshHash, r.refreshExpiresAt, r.createdAt)
    }
    fun sessionByRefresh(hash: String) = query("SELECT id,account_id,refresh_hash,refresh_expires_at,created_at FROM sessions WHERE refresh_hash=?", hash) {
        SessionRow(getString(1), getString(2), getString(3), getLong(4), getLong(5))
    }.firstOrNull()
    /** Compare-and-swap, so a refresh token can be used once only. */
    fun rotateSession(id: String, oldHash: String, newHash: String, expiresAt: Long): Boolean =
        update("UPDATE sessions SET refresh_hash=?, refresh_expires_at=? WHERE id=? AND refresh_hash=?", newHash, expiresAt, id, oldHash) == 1
    fun sessionValid(id: String, accountId: String) = query("SELECT 1 FROM sessions WHERE id=? AND account_id=?", id, accountId) { 1 }.isNotEmpty()
    fun deleteSession(id: String) { update("DELETE FROM sessions WHERE id=?", id) }
    /** Signs out every device except [keep] (null = all). */
    fun deleteSessions(accountId: String, keep: String? = null) {
        if (keep == null) update("DELETE FROM sessions WHERE account_id=?", accountId)
        else update("DELETE FROM sessions WHERE account_id=? AND id<>?", accountId, keep)
    }

    // ---------------- password resets ----------------

    fun saveReset(r: ResetRow) = atomic { c ->
        c.update("DELETE FROM password_resets WHERE account_id=?", r.accountId)
        c.update("INSERT INTO password_resets(account_id,code_hash,expires_at,attempts) VALUES(?,?,?,?)", r.accountId, r.codeHash, r.expiresAt, r.attempts)
    }
    fun reset(accountId: String) = query("SELECT account_id,code_hash,expires_at,attempts FROM password_resets WHERE account_id=?", accountId) {
        ResetRow(getString(1), getString(2), getLong(3), getInt(4))
    }.firstOrNull()
    fun bumpResetAttempts(accountId: String) { update("UPDATE password_resets SET attempts=attempts+1 WHERE account_id=?", accountId) }
    fun deleteReset(accountId: String) { update("DELETE FROM password_resets WHERE account_id=?", accountId) }

    // ---------------- vehicle links ----------------

    private val linkCols = "owner_id,vehicle_id,sc_user_id,connection_id,permissions,make,model,model_year,powertrain,mode,linked_at"
    private fun ResultSet.link() = VehicleLinkRow(
        getString(1), getString(2), getString(3), getString(4), getString(5).split(' ').filter { it.isNotBlank() },
        getString(6), getString(7), getObject(8)?.let { (it as Number).toInt() }, getString(9), getString(10), getLong(11),
    )
    fun saveLink(r: VehicleLinkRow) = atomic { c ->
        c.update("DELETE FROM owner_vehicles WHERE owner_id=? AND vehicle_id=?", r.ownerId, r.vehicleId)
        c.update("INSERT INTO owner_vehicles($linkCols) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
            r.ownerId, r.vehicleId, r.scUserId, r.connectionId, r.permissions.joinToString(" "), r.make, r.model, r.year, r.powertrainType, r.mode, r.linkedAt)
    }
    fun links(ownerId: String) = query("SELECT $linkCols FROM owner_vehicles WHERE owner_id=? ORDER BY linked_at", ownerId) { link() }
    fun link(ownerId: String, vehicleId: String) = query("SELECT $linkCols FROM owner_vehicles WHERE owner_id=? AND vehicle_id=?", ownerId, vehicleId) { link() }.firstOrNull()
    fun linksForVehicle(vehicleId: String) = query("SELECT $linkCols FROM owner_vehicles WHERE vehicle_id=?", vehicleId) { link() }
    fun deleteLink(ownerId: String, vehicleId: String) { update("DELETE FROM owner_vehicles WHERE owner_id=? AND vehicle_id=?", ownerId, vehicleId) }

    // ---------------- commands ----------------

    fun saveCommand(r: CommandRow) = atomic { c ->
        c.update("DELETE FROM owner_commands WHERE execution_id=?", r.executionId)
        c.update("INSERT INTO owner_commands(execution_id,owner_id,vehicle_id,type,status,at) VALUES(?,?,?,?,?,?)", r.executionId, r.ownerId, r.vehicleId, r.type, r.status, r.at)
    }
    fun command(ownerId: String, vehicleId: String, executionId: String) =
        query("SELECT execution_id,owner_id,vehicle_id,type,status,at FROM owner_commands WHERE execution_id=? AND owner_id=? AND vehicle_id=?", executionId, ownerId, vehicleId) {
            CommandRow(getString(1), getString(2), getString(3), getString(4), getString(5), getLong(6))
        }.firstOrNull()

    companion object {
        /**
         * Accepts what hosting dashboards hand out: `postgres(ql)://user:pass@host[:port]/db?sslmode=require`
         * (Neon, Render) or a ready `jdbc:postgresql://...` URL (credentials in its query string).
         */
        fun fromDatabaseUrl(raw: String): Store {
            val url = raw.trim()
            if (url.startsWith("jdbc:")) return Store(url, user = null, password = null)
            require(url.startsWith("postgres://") || url.startsWith("postgresql://")) { "DATABASE_URL must start with postgresql:// or jdbc:postgresql://" }
            val u = URI(url.replaceFirst(Regex("^postgres(ql)?://"), "http://"))
            val (user, pass) = (u.rawUserInfo ?: "").split(":", limit = 2).map { URLDecoder.decode(it, Charsets.UTF_8) }.let { it.getOrNull(0) to it.getOrNull(1) }
            // No query (e.g. Render's internal URL): leave pgjdbc's default sslmode=prefer.
            val query = u.rawQuery?.let { "?$it" } ?: ""
            val port = if (u.port > 0) ":${u.port}" else ""
            return Store("jdbc:postgresql://${u.host}$port${u.rawPath}$query", user, pass)
        }
    }
}
