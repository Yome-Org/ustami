package org.ustami

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Component
class Sessions(private val db: JdbcClient,
               @Value("\${USTAMI_OWNER_TOKEN:}") private val owner: String,
               @Value("\${USTAMI_AGENT_TOKEN:}") private val agent: String) {
    private val random = SecureRandom()

    fun issue(learner: UUID = UUID.randomUUID()): String {
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
        db.sql("insert into learner_session(token_hash,learner,expires_at) values(:hash,:learner,now()+interval '180 days')")
            .param("hash", sha256(token)).param("learner", learner).update()
        return token
    }

    /** The learner of a valid session or null. */
    fun find(authorization: String?): UUID? = bearer(authorization)?.let { token ->
        db.sql("select learner from learner_session where token_hash=:hash and revoked_at is null and expires_at>now()")
            .param("hash", sha256(token)).query(UUID::class.java).optional().orElse(null)
    }

    /** The learner of a valid session. The expiry moves forward while the app is in use. */
    fun learner(authorization: String?): UUID {
        val hash = sha256(bearer(authorization) ?: unauthorized())
        val learner = find(authorization) ?: throw ApiError(HttpStatus.UNAUTHORIZED, "session_expired")
        db.sql("update learner_session set expires_at=now()+interval '180 days' where token_hash=:hash and expires_at<now()+interval '150 days'")
            .param("hash", hash).update()
        return learner
    }

    /**
     * The learner of a request that adds something to the history, called first in its transaction. The session stays in place
     * until the transaction ends: [forget] waits for it, and whatever moves or deletes the history after that finds the new rows.
     * A request that comes later has no session anymore.
     */
    fun writer(authorization: String?): UUID {
        check(TransactionSynchronizationManager.isActualTransactionActive()) { "A write needs a transaction" }
        // This lock lets other requests of the same session pass and stops only the deletion of the row.
        db.sql("select 1 from learner_session where token_hash=:hash for key share")
            .param("hash", sha256(bearer(authorization) ?: unauthorized())).query(Int::class.javaObjectType).optional()
        return learner(authorization)
    }

    /** The learner of a valid session or null, after everything that is being saved with any session of the learner. New requests wait. */
    fun alone(authorization: String?): UUID? {
        val learner = find(authorization) ?: return null
        db.sql("select 1 from learner_session where learner=:learner order by token_hash for update").param("learner", learner).query(Int::class.javaObjectType).list()
        return find(authorization)
    }

    fun revoke(authorization: String?) {
        db.sql("update learner_session set revoked_at=coalesce(revoked_at,now()) where token_hash=:hash")
            .param("hash", sha256(bearer(authorization) ?: unauthorized())).update()
    }

    /**
     * The learner of a session that is about to change the sessions of the profile. Such changes go one by one: the row
     * of the profile stays locked until the end of the transaction, and the session is checked under that lock, because
     * the change before this one may have ended it. A guest has one session and no row to lock.
     */
    private fun learnerAlone(authorization: String?): UUID {
        find(authorization)?.let { learner ->
            db.sql("select 1 from account where learner=:learner for update").param("learner", learner).query(Int::class.javaObjectType).optional()
        }
        return writer(authorization)
    }

    /** A new token for the same learner, the previous one stops working. */
    @Transactional
    fun rotate(authorization: String?): String {
        val learner = learnerAlone(authorization)
        revoke(authorization)
        return issue(learner)
    }

    /** Ends the access of every other device of the learner. The session of the request stays. */
    @Transactional
    fun revokeOthers(authorization: String?) {
        val learner = learnerAlone(authorization)
        db.sql("update learner_session set revoked_at=now() where learner=:learner and token_hash<>:hash and revoked_at is null")
            .param("learner", learner).param("hash", sha256(bearer(authorization) ?: unauthorized())).update()
    }

    /** Removes every session of a learner whose history moves or goes. It waits for each [writer], so it comes before the history. */
    fun forget(learner: UUID) {
        db.sql("delete from learner_session where learner=:learner").param("learner", learner).update()
    }

    fun requireAnalytics(authorization: String?) = require(authorization, owner, agent)
    fun requireOwner(authorization: String?) = require(authorization, owner)

    private fun require(authorization: String?, vararg keys: String) {
        val token = bearer(authorization)
        if (token == null || keys.none { it.isNotBlank() && MessageDigest.isEqual(it.toByteArray(), token.toByteArray()) })
            throw ApiError(HttpStatus.FORBIDDEN, "forbidden")
    }

    private fun bearer(value: String?) = value?.takeIf { it.startsWith("Bearer ") }?.removePrefix("Bearer ")?.trim()?.takeIf { it.isNotEmpty() }
    private fun unauthorized(): Nothing = throw ApiError(HttpStatus.UNAUTHORIZED, "session_required")
}

@RestController
class SessionController(private val sessions: Sessions) {
    @PostMapping("/api/sessions")
    fun create() = mapOf("token" to sessions.issue())

    @PostMapping("/api/sessions/rotate")
    fun rotate(@RequestHeader("Authorization", required = false) auth: String?) = mapOf("token" to sessions.rotate(auth))

    @DeleteMapping("/api/sessions/current")
    fun revoke(@RequestHeader("Authorization", required = false) auth: String?) {
        sessions.learner(auth)
        sessions.revoke(auth)
    }

    @DeleteMapping("/api/sessions/others")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun revokeOthers(@RequestHeader("Authorization", required = false) auth: String?) = sessions.revokeOthers(auth)
}
