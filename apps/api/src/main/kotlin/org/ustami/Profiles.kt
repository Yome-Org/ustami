package org.ustami

import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/**
 * Codes waiting to be entered. They live in process memory like the request counters: an address is written to the
 * database only after its owner has confirmed it, and a restart asks for a new code.
 */
@Component
class LoginCodes(private val limiter: Limiter, private val limits: LimitSettings) {
    class Issued(val id: UUID, val email: String, val code: String, val expiresAt: Instant, val resendAt: Instant) { internal var wrong = 0 }
    private val random = SecureRandom()
    private val pending = LinkedHashMap<UUID, Issued>()
    internal var clock: () -> Instant = Instant::now

    @Synchronized
    fun issue(email: String): Issued {
        val now = clock()
        pending.values.removeIf { it.expiresAt <= now }
        pending.values.filter { it.email == email }.maxOfOrNull { it.resendAt }?.takeIf { it > now }
            ?.let { throw ApiError(HttpStatus.TOO_MANY_REQUESTS, "code_already_sent", it.atOffset(ZoneOffset.UTC)) }
        limiter.take("login-email:$email", limits.loginEmail)
        if (pending.size >= MAX_PENDING) throw ApiError(HttpStatus.TOO_MANY_REQUESTS, "rate_limited", now.plus(LIFETIME).atOffset(ZoneOffset.UTC))
        val at = now.truncatedTo(ChronoUnit.SECONDS)
        return Issued(UUID.randomUUID(), email, "%06d".format(Locale.ROOT, random.nextInt(1_000_000)), at.plus(LIFETIME), at.plus(PAUSE)).also { pending[it.id] = it }
    }

    /** The email was not sent, so nobody can enter this code and asking again needs no pause. */
    @Synchronized
    fun withdraw(id: UUID) { pending.remove(id) }

    /** The confirmed address. A code works once and allows [MAX_WRONG] mistakes. */
    @Synchronized
    fun redeem(id: UUID, code: String): String {
        val issued = pending[id]?.takeIf { it.expiresAt > clock() && it.wrong < MAX_WRONG } ?: throw ApiError(HttpStatus.GONE, "code_expired")
        if (MessageDigest.isEqual(issued.code.toByteArray(), code.toByteArray())) {
            pending.remove(id)
            return issued.email
        }
        // A spent entry stays until it expires, so the pause before the next email still applies.
        if (++issued.wrong >= MAX_WRONG) throw ApiError(HttpStatus.GONE, "code_expired")
        invalid("code_invalid")
    }

    companion object {
        val LIFETIME: Duration = Duration.ofMinutes(15)
        val PAUSE: Duration = Duration.ofSeconds(60)
        const val MAX_WRONG = 5
        private const val MAX_PENDING = 10_000
    }
}

/** A profile is an email address attached to a learner's history. A guest has the same history without the address. */
@Component
class Profiles(private val db: JdbcClient, private val sessions: Sessions, private val attempts: Attempts, private val transcripts: Transcripts,
               private val levels: SkillLevels) {
    fun email(learner: UUID): String? =
        db.sql("select email from account where learner=:learner").param("learner", learner).query(String::class.java).optional().orElse(null)

    /**
     * Opens the profile of a confirmed address and creates it on the first sign-in. What the learner did as a guest
     * on this device joins the profile. The history of another profile never does.
     */
    @Transactional
    fun signIn(email: String, authorization: String?): String {
        db.sql("select 1 from pg_advisory_xact_lock(hashtextextended(:email, 3))").param("email", email).query(Int::class.javaObjectType).single()
        // The row lock keeps a deletion of this profile from another device before or after the whole sign-in.
        val known = db.sql("select learner from account where email=:email for update").param("email", email).query(UUID::class.java).optional().orElse(null)
        val current = sessions.find(authorization)
        val guest = current?.takeIf { email(it) == null }?.let { sessions.alone(authorization) }
        guest?.let(db::lockPaidCalls)
        val learner = known ?: (guest ?: UUID.randomUUID()).also {
            db.sql("insert into account(learner,email) values(:learner,:email)").param("learner", it).param("email", email).update()
        }
        if (guest != null && guest != learner) {
            // Call records are locked before attempts, as in Attempts.delete.
            fun move(table: String) = db.sql("update $table set learner=:learner where learner=:guest").param("learner", learner).param("guest", guest).update()
            move("ai_call")
            attempts.join(guest, learner)
            listOf("deck", "note", "deck_import", "note_type").forEach(::move)
            levels.join(guest, learner)
            db.sql("insert into joined_guest(learner,number) values(:learner,${number(":guest")}) on conflict do nothing")
                .param("learner", learner).param("guest", guest).update()
        }
        // The key from before the sign-in stops working, and so does every other key of a guest who no longer exists.
        if (guest != null) sessions.forget(guest) else if (current != null) sessions.revoke(authorization)
        return sessions.issue(learner)
    }

    /** Deletes the address, the whole history and the access from every device. */
    @Transactional
    fun delete(learner: UUID) {
        if (email(learner) == null) missing()
        erase(learner)
    }

    /**
     * The row of the profile goes first: a sign-in holds it and adds a session. The sessions go before the history, so nothing
     * is added to it afterwards.
     */
    private fun erase(learner: UUID) {
        db.sql("delete from account where learner=:learner").param("learner", learner).update()
        sessions.forget(learner)
        transcripts.forget(attempts.delete(learner, null))
    }

    /**
     * [id] is the [number] of the learner. Another profile with the same address, created after a deletion, has its own.
     * [joined] are the numbers of guests whose history is part of the profile now. [createdAt] is null for a guest.
     */
    class Found(val id: UUID, val createdAt: Instant?, val joined: List<UUID>) {
        /** Changes with [joined] and stays short, however many guests there are. */
        val version: String = sha256(joined.joinToString())
    }

    fun find(email: String): Found? = db.sql("select learner from account where email=:email").param("email", email)
        .query(UUID::class.java).optional().orElse(null)?.let(::found)

    /** Also finds a guest: a backup may be older than the sign-in that made the profile. */
    fun find(id: UUID): Found? = learner(id)?.let(::found)

    private fun learner(id: UUID): UUID? = db.sql("select learner from (${HOLDERS.joinToString(" union ") { "select learner from $it" }}) known where ${number("learner")}=:id")
        .param("id", id).query(UUID::class.java).optional().orElse(null)

    private fun found(learner: UUID) = Found(
        db.sql("select ${number(":learner")}").param("learner", learner).query(UUID::class.java).single(),
        db.sql("select created_at from account where learner=:learner").param("learner", learner).query(OffsetDateTime::class.java).optional().orElse(null)?.toInstant(),
        db.sql("select number from joined_guest where learner=:learner order by number").param("learner", learner)
            .query { rs, _ -> rs.getObject(1, UUID::class.java) }.list())

    /**
     * The same deletion for a request that came by email, without a session of the learner. Repeating it changes nothing.
     * [version] is the one [find] told. The support list has to name every guest, so a guest who joined since then stops the deletion.
     */
    @Transactional
    fun delete(id: UUID, version: String) {
        val learner = learner(id) ?: missing()
        // A sign-in holds this row while a guest joins.
        db.sql("select 1 from account where learner=:learner for update").param("learner", learner).query(Int::class.javaObjectType).optional()
        if (found(learner).version != version) throw ApiError(HttpStatus.CONFLICT, "profile_changed")
        erase(learner)
    }

    companion object {
        /** Every table that names a learner, apart from the call records, which outlive a deletion until the end of the day. */
        internal val HOLDERS = listOf("account", "learner_session", "attempt", "deck", "note", "deck_import", "note_type", "skill_level")

        /**
         * The number of a learner for a request to delete a profile. It follows from the learner, who stays the same for the life
         * of a profile, so a profile restored from any backup has the number of the confirmed request. Never change the formula.
         * The learner itself was a session key once and is not shown.
         */
        private fun number(learner: String) = "cast(encode(substr(sha256(convert_to('profile:' || cast($learner as text), 'UTF8')), 1, 16), 'hex') as uuid)"
    }
}

private val address = Regex("[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9-]+(\\.[a-z0-9-]+)+")

/** The address in the form the server uses. */
fun emailAddress(raw: String): String {
    val email = raw.trim().lowercase(Locale.ROOT)
    if (email.length > 254 || !address.matches(email)) invalid("invalid_email")
    return email
}

data class CodeRequest(val email: String = "")
data class SignInRequest(val id: UUID, val code: String = "")

@RestController
class ProfileController(private val codes: LoginCodes, private val mailer: Mailer, private val profiles: Profiles, private val sessions: Sessions) {
    /** The answer is the same for a known and an unknown address. */
    @PostMapping("/api/login/codes")
    fun code(@RequestBody request: CodeRequest, locale: Locale): Map<String, Any> {
        val email = emailAddress(request.email)
        val issued = codes.issue(email)
        try {
            mailer.send(email, MailTemplate.LOGIN_CODE, locale.language,
                mapOf("code" to issued.code, "minutes" to LoginCodes.LIFETIME.toMinutes().toString()))
        } catch (error: Exception) {
            codes.withdraw(issued.id)
            throw error
        }
        return mapOf("id" to issued.id, "email" to email, "expires_at" to issued.expiresAt.toString(), "resend_at" to issued.resendAt.toString())
    }

    /** With a guest session the guest's history joins the profile. */
    @PostMapping("/api/login")
    fun signIn(@RequestBody request: SignInRequest, @RequestHeader("Authorization", required = false) auth: String?): Map<String, String> {
        val email = codes.redeem(request.id, request.code.trim())
        return mapOf("token" to profiles.signIn(email, auth), "email" to email)
    }

    @DeleteMapping("/api/profile")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@RequestHeader("Authorization", required = false) auth: String?) = profiles.delete(sessions.learner(auth))
}

/** One of the two. The number finds a profile again after a restore, when the emails with the address may be gone. */
data class FindRequest(val email: String? = null, val id: UUID? = null)
data class DeletionRequest(val id: UUID, val version: String = "")

/**
 * Requests to delete a profile that reach support by email, for the admin panel. The address travels in the body, so it
 * does not get into the logs of a proxy. The answer tells only the numbers of the profile and since when it exists. The deletion names
 * the profile and not the address: the address may have a new profile by the time a deletion is repeated.
 */
@RestController
class ProfileRequestController(private val profiles: Profiles, private val sessions: Sessions) {
    @PostMapping("/internal/profiles/v1/find")
    fun find(@RequestBody request: FindRequest, @RequestHeader("Authorization", required = false) auth: String?): Map<String, Any?> {
        sessions.requireOwner(auth)
        val found = (request.id?.let(profiles::find) ?: request.email?.let { profiles.find(emailAddress(it)) }) ?: missing()
        return mapOf("id" to found.id, "created_at" to found.createdAt?.truncatedTo(ChronoUnit.SECONDS)?.toString(), "joined" to found.joined, "version" to found.version)
    }

    @PostMapping("/internal/profiles/v1/delete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@RequestBody request: DeletionRequest, @RequestHeader("Authorization", required = false) auth: String?) {
        sessions.requireOwner(auth)
        profiles.delete(request.id, request.version)
    }
}
