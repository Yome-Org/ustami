package org.ustami

import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

class ProfileTests : ApiTest() {
    @Autowired lateinit var codes: LoginCodes
    @Autowired lateinit var alerts: Alerts
    @Autowired lateinit var tx: TransactionTemplate

    @BeforeEach fun clean() {
        Provider.reset()
        db.sql("delete from mail_delivery").update()
        db.sql("delete from admin_alert").update()
    }
    @AfterEach fun restoreClock() { codes.clock = Instant::now }

    private fun address() = "learner-${UUID.randomUUID()}@example.org"
    private fun sentCode() = Regex("^\\d{6}$", RegexOption.MULTILINE).find(Provider.mails.last().path("text").asString())!!.value
    private fun ask(email: String, language: String? = null) = call("POST", "/api/login/codes", null, mapOf("email" to email), language)
    private fun enter(asked: Reply, code: String, token: String? = null) = call("POST", "/api/login", token, mapOf("id" to asked.body.path("id").asString(), "code" to code))
    private fun signIn(email: String, token: String? = null): String {
        codes.clock = codes.clock().plus(Duration.ofMinutes(2)).let { now -> { now } }
        val asked = ask(email).also { assertEquals(200, it.status, "$it") }
        return enter(asked, sentCode(), token).also { assertEquals(200, it.status, "$it") }.body.path("token").asString()
    }
    private fun history(token: String) = call("GET", "/api/attempts", token).body
    private fun attempts(token: String) = history(token).path("attempts").values().map { it.path("id").asString() }.toSet()

    @Test
    fun `guest history joins the profile and opens on another device`() {
        val email = address()
        val guest = session()
        val first = id(letter(guest))
        assertTrue(history(guest).path("profile").isNull)

        val phone = signIn(" ${email.uppercase()} ", guest)
        assertEquals(email, history(phone).path("profile").path("email").asString())
        assertEquals(setOf(first), attempts(phone))
        assertEquals(401, call("GET", "/api/attempts", guest).status)

        // On the second device the learner has already practised as a guest.
        val other = session()
        val second = id(letter(other))
        assertEquals(200, review(other, second).status)
        val tablet = signIn(email, other)
        assertEquals(setOf(first, second), attempts(tablet))
        assertEquals(setOf(first, second), attempts(phone))
        assertEquals(401, call("GET", "/api/attempts", other).status)
        val learner = db.sql("select learner from account where email=:email").param("email", email).query(UUID::class.java).single()
        assertEquals(learner, db.sql("select learner from ai_call where attempt_id=:id").param("id", UUID.fromString(second)).query(UUID::class.java).single())

        // Signing out ends this device only.
        assertEquals(200, call("DELETE", "/api/sessions/current", tablet).status)
        assertEquals(401, call("GET", "/api/attempts", tablet).status)
        assertEquals(200, call("GET", "/api/attempts", phone).status)
    }

    @Test
    fun `a task opened as a guest and in the profile counts once`() {
        val email = address()
        val guest = session()
        val first = id(letter(guest))
        review(guest, first)
        val phone = signIn(email, guest)
        val other = session()
        val second = id(letter(other))
        review(other, second)
        // Each learner gets the topics in another order, so the same one is set here.
        fun column(id: String, name: String) = db.sql("select $name::text from attempt_task where attempt_id=:id").param("id", UUID.fromString(id)).query(String::class.java).single()
        db.sql("update attempt_task set task=:task where attempt_id=:id").param("task", column(first, "task")).param("id", UUID.fromString(second)).update()
        assertEquals("false", column(second, "repeated"))

        signIn(email, other)
        assertEquals(listOf("false", "true"), listOf(first, second).map { column(it, "repeated") })
        val counted = history(phone).path("progress").single().path("writing").path("parts").values().map { part -> part.path("results").values().map { it.path("attempt").asString() } }
        assertEquals(List(3) { listOf(first) }, counted)
    }

    @Test
    fun `the levels of a profile win over the ones a guest chose`() {
        fun choose(token: String, level: String) = assertEquals(200, call("PUT", "/api/levels", token, mapOf("level" to level)).status)
        fun levels(token: String) = history(token).path("levels").values().map { it.path("level").asString() }.toSet()
        val email = address()
        val guest = session()
        choose(guest, "A2")
        val phone = signIn(email, guest)
        assertEquals(setOf("A2"), levels(phone))

        val other = session()
        choose(other, "C1")
        val tablet = signIn(email, other)
        assertEquals(setOf("A2"), levels(tablet))
        assertEquals(setOf("A2"), levels(phone))

        // Nothing of a deleted profile stays.
        val learner = db.sql("select learner from account where email=:email").param("email", email).query(UUID::class.java).single()
        assertEquals(204, call("DELETE", "/api/profile", phone).status)
        assertEquals(0, db.sql("select count(*) from skill_level where learner=:learner").param("learner", learner).query(Int::class.java).single())
    }

    @Test
    fun `signing out other devices keeps this one and other learners`() {
        val email = address()
        val phone = signIn(email, session())
        val lost = listOf(signIn(email), signIn(email))
        val stranger = signIn(address())
        val attempt = id(letter(lost.first()))
        assertEquals(204, call("DELETE", "/api/sessions/others", phone).status)
        for (token in lost) {
            assertEquals(401, call("GET", "/api/attempts", token).status)
            // An ended session cannot end the others in return.
            assertEquals(401, call("DELETE", "/api/sessions/others", token).status)
        }
        assertEquals(setOf(attempt), attempts(phone))
        assertEquals(200, call("GET", "/api/attempts", stranger).status)
        assertEquals(401, call("DELETE", "/api/sessions/others", null).status)
        // The profile opens on another device again after a new sign-in.
        assertEquals(setOf(attempt), attempts(signIn(email)))
        assertEquals(setOf(attempt), attempts(phone))
    }

    /** Holds the rows of the sessions until every request waits, so the requests always overlap. */
    private fun overlap(email: String, vararg requests: () -> Reply): List<Reply> {
        val waiting = "select count(distinct pid) from pg_locks where not granted"
        val replies = mutableListOf<CompletableFuture<Reply>>()
        tx.executeWithoutResult {
            db.sql("select 1 from learner_session join account using (learner) where email=:email for update of learner_session").param("email", email)
                .query(Int::class.javaObjectType).list()
            for (request in requests) {
                replies += CompletableFuture.supplyAsync(request)
                val limit = System.nanoTime() + Duration.ofSeconds(10).toNanos()
                while (db.sql(waiting).query(Int::class.javaObjectType).single() < replies.size) {
                    check(System.nanoTime() < limit) { "The request did not wait: ${replies.last().getNow(null)}" }
                    Thread.sleep(20)
                }
            }
        }
        return replies.map { it.join() }
    }

    @Test
    fun `devices that sign each other out at once leave one of them signed in`() {
        val email = address()
        val devices = listOf(signIn(email), signIn(email))
        val replies = overlap(email, *devices.map { { call("DELETE", "/api/sessions/others", it) } }.toTypedArray())
        assertEquals(listOf(204, 401), replies.map { it.status })
        assertEquals(listOf(200, 401), devices.map { call("GET", "/api/attempts", it).status })
    }

    @Test
    fun `a session that is being rotated does not outlive signing out other devices`() {
        val email = address()
        val (phone, lost) = listOf(signIn(email), signIn(email))
        val (rotated, revoked) = overlap(email, { call("POST", "/api/sessions/rotate", lost) }, { call("DELETE", "/api/sessions/others", phone) })
        assertEquals(listOf(200, 204), listOf(rotated.status, revoked.status))
        assertEquals(401, call("GET", "/api/attempts", rotated.body.path("token").asString()).status)
        assertEquals(200, call("GET", "/api/attempts", phone).status)
    }

    @Test
    fun `another address never receives the history of a profile`() {
        val token = signIn(address(), session())
        val own = id(letter(token))
        val stranger = signIn(address(), token)
        assertEquals(emptySet(), attempts(stranger))
        assertEquals(401, call("GET", "/api/attempts", token).status)
        assertEquals(404, call("GET", "/api/attempts/$own", stranger).status)
    }

    @Test
    fun `a code works once, expires and allows five mistakes`() {
        val email = address()
        val asked = ask(email)
        val code = sentCode()
        val wrong = if (code == "000000") "111111" else "000000"
        assertEquals("code_already_sent", ask(email).code)
        assertEquals(1, Provider.mails.size)
        assertEquals("code_invalid", enter(asked, wrong).code)
        assertEquals("code_invalid", enter(asked, "").code)
        assertEquals(200, enter(asked, code).status)
        assertEquals("code_expired", enter(asked, code).code)

        val start = Instant.now().plusSeconds(120)
        codes.clock = { start }
        val guessed = ask(email)
        repeat(4) { assertEquals("code_invalid", enter(guessed, "x").code) }
        assertEquals("code_expired", enter(guessed, "x").code)
        assertEquals("code_expired", enter(guessed, sentCode()).code)
        assertEquals("code_already_sent", ask(email).code)

        codes.clock = { start.plusSeconds(61) }
        val late = ask(email)
        codes.clock = { start.plusSeconds(61).plus(LoginCodes.LIFETIME) }
        assertEquals("code_expired", enter(late, sentCode()).code)
        assertEquals("invalid_email", ask("not an address").code)
        // One address gets five emails an hour, whatever the pauses between them are.
        repeat(2) { round -> codes.clock = { start.plusSeconds(4_000L + round * 100) }; assertEquals(200, ask(email).status) }
        codes.clock = { start.plusSeconds(5_000) }
        assertEquals("rate_limited", ask(email).code)
    }

    @Test
    fun `email failures and the daily limit are recorded without the address`() {
        Provider.mailStatus = 403
        val email = address()
        assertEquals("mail_failed", ask(email).code)
        assertEquals("http_403 validation_error", db.sql("select error from mail_delivery").query(String::class.java).single())
        Provider.mailStatus = 200
        // Nothing arrived, so asking again needs no pause.
        assertEquals(200, ask(email).status)
        db.sql("insert into mail_delivery(template,language,day,status) select 'login-code','en',(now() at time zone 'UTC')::date,'sent' from generate_series(1,99)").update()
        assertEquals("mail_daily_limit", ask(address()).code)
        assertEquals(2, Provider.mails.size)
        alerts.deliver()
        assertEquals(2, Provider.messages.size)
        assertFalse(Provider.messages.any { "example.org" in it })
    }

    @Test
    fun `emails follow the language of the app and the owner sees the same ones`() {
        ask(address(), "ru")
        val sent = Provider.mails.last()
        assertEquals("Ustami <login@example.org>", sent.path("from").asString())
        val list = call("GET", "/internal/mail/v1/templates", "owner").body
        assertEquals(403, call("GET", "/internal/mail/v1/templates", "agent").status)
        assertEquals(1, list.path("sent_today").asInt())
        val template = list.path("templates").values().single { it.path("id").asString() == "login-code" }
        val previews = template.path("previews").values().associateBy { it.path("language").asString() }
        assertTrue(previews.keys.containsAll(listOf("en", "ru")))
        for (part in listOf("subject", "html", "text")) {
            assertEquals(previews.getValue("ru").path(part).asString(), sent.path(part).asString().replace(sentCode(), "482913"), part)
            assertFalse("{{" in previews.getValue("en").path(part).asString())
        }
        assertNotEquals(previews.getValue("en").path("subject"), previews.getValue("ru").path("subject"))
    }

    @Test
    fun `deleting a profile removes the address, the history and every session`() {
        val email = address()
        val phone = signIn(email, session())
        val tablet = signIn(email)
        val attempt = id(letter(phone))
        assertEquals(404, call("DELETE", "/api/profile", session()).status)
        assertEquals(204, call("DELETE", "/api/profile", tablet).status)
        for (token in listOf(phone, tablet)) assertEquals(401, call("GET", "/api/attempts", token).status)
        assertEquals(0, db.sql("select (select count(*) from account where email='$email') + (select count(*) from attempt where id='$attempt')").query(Long::class.javaObjectType).single())
        assertEquals(emptySet(), attempts(signIn(email)))
    }

    private fun find(email: String, token: String? = "owner") = call("POST", "/internal/profiles/v1/find", token, mapOf("email" to email))
    private fun findNumber(id: String) = call("POST", "/internal/profiles/v1/find", "owner", mapOf("id" to id))
    /** Without a [version] it takes the current one, as the panel does after a search. */
    private fun remove(id: String, token: String? = "owner", version: String = runCatching { UUID.fromString(id) }.map { findNumber(id).body.path("version").asString("") }.getOrDefault("")) =
        call("POST", "/internal/profiles/v1/delete", token, mapOf("id" to id, "version" to version)).status

    @Test
    fun `the owner deletes a profile by its address and nobody else can`() {
        val email = address()
        val phone = signIn(email, session())
        val neighbour = signIn(address(), session())
        val attempt = id(letter(phone))
        val kept = id(letter(neighbour))
        assertEquals(200, deck(phone).status)
        assertEquals(200, level(phone).status)
        val learner = learner(phone)
        val found = find(" ${email.uppercase()} ").body
        assertEquals(setOf("id", "created_at", "joined", "version"), found.propertyNames().toSet())
        val id = found.path("id").asString()
        // The learner was a key to the history once, so it is not the number of the profile.
        assertNotEquals(learner.toString(), id)
        for (token in listOf(null, "agent", phone)) assertEquals(listOf(403, 403), listOf(find(email, token).status, remove(id, token)), "$token")
        assertEquals(listOf(404, 400), listOf(find(address()).status, find("not an address").status))
        assertEquals(listOf(404, 400), listOf(remove(UUID.randomUUID().toString()), remove("not a number")))
        assertEquals(setOf(attempt), attempts(phone))

        assertEquals(204, remove(id))
        assertEquals(404, find(email).status)
        assertEquals(401, call("GET", "/api/attempts", phone).status)
        assertEquals(emptyList(), left(learner))
        assertEquals(setOf(kept), attempts(neighbour))
    }

    @Test
    fun `a repeated deletion does not reach a new profile with the same address`() {
        val email = address()
        signIn(email, session())
        val id = find(email).body.path("id").asString()
        assertEquals(204, remove(id))
        // The answer got lost, and the person signs in again before the deletion is repeated.
        val again = signIn(email, session())
        val attempt = id(letter(again))
        assertEquals(404, remove(id))
        assertEquals(setOf(attempt), attempts(again))
        assertNotEquals(id, find(email).body.path("id").asString())
    }

    @Test
    fun `a profile restored from a backup keeps the number of its request`() {
        val email = address()
        val phone = signIn(email, session())
        val learner = learner(phone)
        val before = find(email).body
        val id = before.path("id").asString()
        val backup = db.sql("select created_at from account where learner=:learner").param("learner", learner).query(OffsetDateTime::class.java).single()
        assertEquals(204, remove(id))
        fun restore(learner: UUID, email: String) = db.sql("insert into account(learner,email,created_at) values(:learner,:email,:at)")
            .param("learner", learner).param("email", email).param("at", backup).update()
        restore(learner, email)
        db.sql("insert into deck(id,learner,name) values(gen_random_uuid(),:learner,'Arbeit')").param("learner", learner).update()
        assertEquals(before, find(email).body)
        // The address may be forgotten by now. The number alone is enough.
        assertEquals(before, findNumber(id).body)
        assertEquals(204, remove(id))
        assertEquals(emptyList(), left(learner))
        assertEquals(404, findNumber(id).status)

        // Numbers in sent emails have to stay valid, so the formula is fixed.
        val fixed = UUID.fromString("00000000-0000-4000-8000-000000000001")
        val other = address()
        restore(fixed, other)
        assertEquals("f007017f-2d49-ef92-2c9d-328a01716dfe", find(other).body.path("id").asString())
        assertEquals(204, remove("f007017f-2d49-ef92-2c9d-328a01716dfe"))
    }

    @Test
    fun `a deletion is repeated for guests who joined after the backup`() {
        val email = address()
        val first = session()
        val second = session()
        val guests = listOf(first, second)
        val learners = guests.map(::learner)
        for (guest in guests) assertEquals(200, deck(guest).status)
        fun rows(table: String) = db.sql("select to_jsonb(t)::text from $table t where learner in (:learners)").param("learners", learners).query(String::class.java).list()
        val backup = listOf("learner_session", "deck").associateWith(::rows)

        // The first guest becomes the profile, the second one joins it.
        signIn(email, first)
        val before = find(email).body
        val id = before.path("id").asString()
        assertEquals(0, before.path("joined").size())
        signIn(email, second)
        val joined = find(email).body.path("joined").values().map { it.asString() }
        assertEquals(1, joined.size)
        // The list of support would not have the second number, so the earlier answer is not enough.
        assertEquals(listOf(409, 409), listOf(remove(id, version = before.path("version").asString()), remove(id, version = "")))
        assertEquals(204, remove(id))
        for (number in joined + id) assertEquals(404, findNumber(number).status)

        for ((table, rows) in backup) for (row in rows) db.sql("insert into $table select * from jsonb_populate_record(null::$table, cast(:row as jsonb))").param("row", row).update()
        for (guest in guests) assertEquals(1, call("GET", "/api/decks", guest).body.path("decks").size())
        assertEquals(404, find(email).status)
        for (number in joined + id) {
            val found = findNumber(number)
            assertEquals(200, found.status)
            assertTrue(found.body.path("created_at").isNull)
            assertEquals(204, remove(number))
        }
        for (guest in guests) assertEquals(401, call("GET", "/api/decks", guest).status)
        for (learner in learners) assertEquals(emptyList(), left(learner))
    }

    @Test
    fun `a learner is found in every table that names one`() {
        val tables = db.sql("select table_name from information_schema.columns where table_schema='public' and column_name='learner'").query(String::class.java).list().toSet()
        assertEquals(tables - setOf("ai_call", "joined_guest"), Profiles.HOLDERS.toSet())
    }

    @Test
    fun `nothing is paid for a deck of a profile that has just been deleted`() {
        val phone = signIn(address(), session())
        val learner = learner(phone)
        val deck = deck(phone).body.path("id").asString()
        Provider.beforeCount = { assertEquals(204, call("DELETE", "/api/profile", phone).status) }
        assertEquals(404, call("POST", "/api/phrases", phone, mapOf("id" to UUID.randomUUID(), "deck" to deck, "phrases" to listOf("im Voraus"))).status)
        assertEquals(0, Provider.requests.size)
        assertEquals(0, db.sql("select count(*) from ai_call where learner=:learner").param("learner", learner).query(Int::class.java).single())
        assertEquals(emptyList(), left(learner))
    }

    /**
     * Stops [write] behind its session check at the advisory lock with this [seed], then starts [end] and lets both finish.
     * [end] may wait for the write or be done before it. Both are fine, as long as nothing is left behind.
     */
    private fun during(learner: UUID, seed: Int, write: () -> Reply, end: () -> Reply): Pair<Reply, Reply> = holding({
        db.sql("select 1 from pg_advisory_xact_lock(hashtextextended(:learner, $seed))").param("learner", learner.toString()).query(Int::class.javaObjectType).single()
    }, write, end)

    /** The same for any lock that [hold] takes. */
    private fun holding(hold: () -> Unit, write: () -> Reply, end: () -> Reply): Pair<Reply, Reply> {
        fun waiting() = db.sql("select count(distinct pid) from pg_locks where not granted").query(Int::class.javaObjectType).single()
        fun until(what: String, done: () -> Boolean) {
            val limit = System.nanoTime() + Duration.ofSeconds(10).toNanos()
            while (!done()) { check(System.nanoTime() < limit) { what }; Thread.sleep(20) }
        }
        return tx.execute {
            hold()
            val first = CompletableFuture.supplyAsync(write)
            until("The write did not wait") { first.isDone || waiting() == 1 }
            check(!first.isDone) { "The write did not wait: ${first.join()}" }
            val second = CompletableFuture.supplyAsync(end)
            until("The end neither waited nor finished") { second.isDone || waiting() == 2 }
            first to second
        }.let { (first, second) -> first.join() to second.join() }
    }

    private fun learner(token: String) = db.sql("select learner from learner_session where token_hash=:hash").param("hash", sha256(token)).query(UUID::class.java).single()
    private fun deck(token: String) = call("POST", "/api/decks", token, mapOf("id" to UUID.randomUUID(), "name" to "Arbeit"))
    private fun level(token: String) = call("PUT", "/api/levels", token, mapOf("level" to "A2"))
    private fun left(learner: UUID) = (Profiles.HOLDERS + "joined_guest")
        .filter { db.sql("select exists(select 1 from $it where learner=:learner)").param("learner", learner).query(Boolean::class.javaObjectType).single() }

    @Test
    fun `a request that is being saved leaves nothing behind a deleted profile`() {
        val writes = mapOf<String, Pair<Int, (String) -> Reply>>("deck" to (4 to ::deck), "level" to (5 to ::level), "attempt" to (0 to { call("POST", "/api/attempts?mode=schreiben&id=${UUID.randomUUID()}", it) }))
        val left = writes.mapValues { (_, write) ->
            val phone = signIn(address(), session())
            val learner = learner(phone)
            val (_, deleted) = during(learner, write.first, { write.second(phone) }, { call("DELETE", "/api/profile", phone) })
            assertEquals(listOf(204, 401), listOf(deleted.status, write.second(phone).status))
            left(learner)
        }
        assertEquals(writes.mapValues { emptyList() }, left)
    }

    @Test
    fun `what a guest is saving during the sign-in joins the profile`() {
        val guest = session()
        val learner = learner(guest)
        val email = address()
        signIn(email)
        var token = ""
        val (saved, _) = during(learner, 4, { deck(guest) }, { token = signIn(email, guest); call("GET", "/api/decks", token) })
        assertEquals(200, saved.status)
        assertEquals(1, call("GET", "/api/decks", token).body.path("decks").size())
        assertEquals(emptyList(), left(learner))
    }

    @Test
    fun `a task opened in the profile during the sign-in of a guest counts once`() {
        val email = address()
        val phone = signIn(email, session())
        fun row(id: String) = UUID.fromString(id)
        fun repeated(id: String) = db.sql("select repeated from attempt_task where attempt_id=:id and type='lesen-1'").param("id", row(id)).query(Boolean::class.javaObjectType).single()
        fun race(run: (guest: String, old: String, open: () -> Reply) -> Pair<Reply, Reply>) {
            val guest = session()
            val old = id(start(guest, "lesen"))
            val mock = id(start(phone, "mock"))
            db.sql("update attempt_task set task=(select task from attempt_task where attempt_id=:old and type='lesen-1') where attempt_id=:mock and type='lesen-1'")
                .param("old", row(old)).param("mock", row(mock)).update()
            val (first, second) = run(guest, old) { call("POST", "/api/attempts/$mock/blocks/0/begin", phone) }
            assertEquals(listOf(200, 200), listOf(first.status, second.status))
            assertEquals(listOf(false, true), listOf(old, mock).map(::repeated))
        }
        fun join(guest: String) = call("GET", "/api/attempts", signIn(email, guest))
        // The task is opened while the sign-in still waits for an attempt of the guest.
        race { guest, old, open -> holding({ db.sql("select 1 from attempt where id=:id for update").param("id", row(old)).query(Int::class.javaObjectType).single() }, { join(guest) }, open) }
        // The sign-in has moved the attempts but is not finished.
        race { guest, _, open -> during(learner(phone), 0, { join(guest) }, open) }
    }

    @Test
    fun `history tells which problems were found, practised and fixed for a guest too`() {
        val token = session()
        val first = id(letter(token))
        review(token, first)
        val drill = id(start(token, "drill", "&parent=$first"))
        call("PUT", "/api/attempts/$drill/blocks/0", token, emptyMap<String, Any>())
        fun state() = history(token).path("skills").values().single { it.path("id").asString() == "verb_order" }.path("state").asString()
        assertEquals("practised", state())
        val second = id(letter(token, first))
        review(token, second)
        assertEquals("open", state())
        val third = id(letter(token, second, "Hallo, ich komme, weil ich Zeit habe."))
        Provider.reply = { Provider.answer(mapOf("summary" to "Good.", "points" to List(4) { mapOf("covered" to true, "quote" to null) }, "errors" to emptyList<Any>(),
            "focus" to mapOf("status" to "correct", "quote" to "weil ich Zeit habe", "comment" to "Correct."))) }
        review(token, third)
        assertEquals("fixed", state())
        // The list of attempts ends after 200, but what the letter proved stays.
        call("PUT", "/api/levels", token, mapOf("level" to "A1"))
        db.sql("""insert into attempt(id,learner,exam,mode,parent_id,content_hash,answers,result,started_at,submitted_at)
            select gen_random_uuid(),learner,exam,'lesen','$third',content_hash,answers,result,now() + n * interval '1 second',now() + n * interval '1 second'
            from attempt, generate_series(1,200) n where id='$third'""").update()
        assertFalse(third in attempts(token))
        assertEquals("fixed", state())
        assertEquals(10, history(token).path("progress").path(0).path("skills").values().single { it.path("id").asString() == "verb_order" }.path("percent").asInt())
        db.sql("delete from attempt where parent_id='$third'").update()
        val outcomes = history(token).path("attempts").values().associate { it.path("id").asString() to it.path("outcomes").values().single() }
        fun kind(id: String) = outcomes.getValue(id).path("kind").asString()
        assertEquals(listOf("found", "practised", "repeated", "fixed"), listOf(first, drill, second, third).map(::kind))
        assertEquals("Word order", outcomes.getValue(first).path("label").asString())
        assertEquals("weil ich arbeiten muss", outcomes.getValue(first).path("examples").get(0).path("correction").asString())
        assertEquals("weil ich Zeit habe", outcomes.getValue(third).path("examples").get(0).path("quote").asString())
    }
}

class TimelineTests {
    private val json = ObjectMapper()
    private val start = OffsetDateTime.parse("2026-01-01T10:00:00Z")
    private var day = 0L

    private fun attempt(mode: String, skill: String? = null, errors: List<String> = emptyList(), focus: Pair<String, String>? = null, submitted: Boolean = true): Attempt {
        val at = start.plusDays(day++)
        val review: JsonNode = json.valueToTree(mapOf("errors" to errors.map { mapOf("quote" to "a", "correction" to "b", "skill" to it) },
            "focus" to focus?.let { mapOf("skill" to it.first, "status" to it.second, "quote" to "c") }))
        return Attempt(UUID.randomUUID(), "exam", mode, 0, null, json.createObjectNode(), null, review.takeIf { mode != "drill" }, skill, null, null, null, at, at.takeIf { submitted })
    }
    private fun kinds(timeline: Timeline, attempt: Attempt) = timeline.outcomes[attempt.id].orEmpty().map { it.kind to it.skill }

    @Test
    fun `a fixed skill opens again when the mistake returns in any later letter`() {
        val letter = attempt("mock", errors = listOf("cases", "cases", "verbs"))
        val fixed = attempt("schreiben", focus = "cases" to "correct", errors = listOf("cases"))
        val drill = attempt("drill", skill = "cases")
        val back = attempt("schreiben", errors = listOf("cases"))
        val unknown = attempt("schreiben", focus = "verbs" to "not_observed")
        val before = Timeline.of(listOf(drill, fixed, letter))
        assertEquals("fixed", before.skills.getValue("exam" to "cases").state)
        assertEquals(fixed.submittedAt, before.skills.getValue("exam" to "cases").since)
        val after = Timeline.of(listOf(unknown, back, drill, fixed, letter))
        assertEquals("open", after.skills.getValue("exam" to "cases").state)
        assertEquals(listOf("found" to "cases", "found" to "verbs"), kinds(after, letter))
        assertEquals(2, after.outcomes.getValue(letter.id).first().count)
        assertEquals(listOf("fixed" to "cases"), kinds(after, fixed))
        assertEquals(listOf("repeated" to "cases"), kinds(after, back))
        assertEquals(emptyList(), kinds(after, unknown))
    }

    @Test
    fun `practice before the first mistake does not make it a repeated one and unfinished work is left out`() {
        val drill = attempt("drill", skill = "cases")
        val letter = attempt("schreiben", errors = listOf("cases"))
        val open = attempt("schreiben", errors = listOf("verbs"), submitted = false)
        val timeline = Timeline.of(listOf(open, letter, drill))
        assertEquals(listOf("practised" to "cases"), kinds(timeline, drill))
        assertEquals(listOf("found" to "cases"), kinds(timeline, letter))
        assertEquals(setOf("exam" to "cases"), timeline.skills.keys)
    }
}
