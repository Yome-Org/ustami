package org.ustami

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.JsonNode

class PhraseTests : ApiTest() {
    @Autowired lateinit var codes: LoginCodes
    @Autowired lateinit var gateway: AiGateway
    private val today = LocalDate.now(ZoneOffset.UTC)

    @BeforeEach
    fun clean() {
        Provider.reset()
        db.sql("truncate ai_budget, admin_alert, ai_call, speech_usage, speech_day").update()
    }

    private fun deck(token: String, name: String = "Deutsch", parent: String? = null): String {
        val id = UUID.randomUUID().toString()
        val reply = call("POST", "/api/decks", token, mapOf("id" to id, "name" to name, "parent" to parent))
        assertEquals(200, reply.status, "$reply")
        return id
    }
    private fun add(token: String, deck: String, vararg phrases: String, id: UUID = UUID.randomUUID(), language: String? = null) =
        call("POST", "/api/phrases", token, mapOf("id" to id, "deck" to deck, "phrases" to phrases), language)
    private fun queue(token: String, deck: String) = call("GET", "/api/decks/$deck/queue?zone=Europe/Berlin", token).also { assertEquals(200, it.status, "$it") }.body
    private fun cards(node: JsonNode) = node.path("cards").values().toList()
    private fun phrase(card: JsonNode) = card.path("note").path("content").path("phrase").asString()
    private fun answer(token: String, card: JsonNode, rating: Int, id: UUID = UUID.randomUUID()) =
        call("POST", "/api/cards/${card.path("id").asString()}/reviews?zone=Europe/Berlin", token, mapOf("id" to id, "rating" to rating, "reps" to card.path("reps").asInt()))
    private fun counts(token: String, deck: String) = call("GET", "/api/decks", token).body.path("decks").values().single { it.path("id").asString() == deck }
        .path("counts").let { listOf("new", "learning", "review", "total").map { name -> it.path(name).asInt() } }
    private fun count(table: String, where: String = "true") = db.sql("select count(*) from $table where $where").query(Long::class.javaObjectType).single()

    @Test
    fun `phrases become cards once and a repeated request is free`() {
        val token = session()
        val deck = deck(token)
        val id = UUID.randomUUID()
        val first = add(token, deck, "warten auf", "  ", "xyzzy", "sich   freuen", id = id, language = "ru")
        assertEquals(200, first.status, "$first")
        assertEquals(listOf("warten auf", "sich freuen"), first.body.path("notes").values().map { it.path("content").path("phrase").asString() })
        assertEquals(listOf("xyzzy"), first.body.path("rejected").values().map { it.asString() })
        val note = first.body.path("notes").get(0)
        assertEquals("B1", note.path("content").path("level").asString())
        assertEquals("ru", note.path("language").asString())
        assertTrue(note.path("generated").asBoolean())
        assertTrue("correct Russian" in Provider.requests.single().path("instructions").asString())
        assertEquals(first.body, add(token, deck, "warten auf", "xyzzy", "sich freuen", id = id).body)
        assertEquals(1, Provider.requests.size)
        assertEquals(listOf(2, 0, 0, 2), counts(token, deck))

        // Also when every phrase was refused and there is no card to find.
        val refused = UUID.randomUUID()
        repeat(2) { assertEquals(listOf("xyzzy"), add(token, deck, "xyzzy", id = refused).body.path("rejected").values().map { it.asString() }) }
        assertEquals(2, Provider.requests.size)

        assertEquals("empty_phrases", add(token, deck, " ").code)
        assertEquals("too_many_phrases", add(token, deck, *Array(11) { "a$it" }).code)
        assertEquals("phrase_too_long", add(token, deck, "a".repeat(121)).code)
        assertEquals(404, add(session(), deck, "warten").status)
        assertEquals(2, Provider.requests.size)
    }

    @Test
    fun `the card language can differ from the app but is never German`() {
        val token = session()
        val deck = deck(token)
        fun ask(language: String?, app: String) = call("POST", "/api/phrases", token,
            mapOf("id" to UUID.randomUUID(), "deck" to deck, "phrases" to listOf("warten"), "language" to language), app)
        assertEquals("invalid_card_language", ask(null, "de").code)
        assertEquals("invalid_card_language", ask("de", "ru").code)
        assertEquals("invalid_card_language", ask("fr", "ru").code)
        assertEquals(0, Provider.requests.size)
        assertEquals("uk", ask("uk", "de").body.path("notes").get(0).path("language").asString())
        assertTrue("correct Ukrainian" in Provider.requests.single().path("instructions").asString())
    }

    @Test
    fun `phrase cards leave the rest of the day to letters`() {
        val token = session()
        val deck = deck(token)
        db.sql("insert into ai_budget(day,spent_micros) values(:day,199500)").param("day", today).update()
        db.sql("insert into ai_call(learner,operation,day,op_key,status,model,cost_micros) values(:other,'phrase_cards',:day,'x','done','m',199500)")
            .param("other", UUID.randomUUID()).param("day", today).update()
        val refused = add(token, deck, "warten")
        assertEquals(429, refused.status)
        assertEquals("ai_phrase_budget_exhausted", refused.code)
        assertEquals(0, count("ai_budget", "reserved_micros>0"))
        assertEquals(200, review(token, id(letter(token))).status)

        // The two learner limits do not touch each other.
        db.sql("delete from ai_call").update()
        val learner = db.sql("select learner from deck where id='$deck'").query(UUID::class.java).single()
        db.sql("insert into ai_call(learner,operation,day,op_key,status,model,cost_micros) select :learner,'phrase_cards',:day,'x'||n,'done','m',1 from generate_series(1,30) n")
            .param("learner", learner).param("day", today).update()
        assertEquals("ai_learner_limit", add(token, deck, "warten").code)
        assertEquals(200, review(token, id(letter(token))).status)
    }

    @Test
    fun `a card goes through learning steps to a review on another day`() {
        val token = session()
        val deck = deck(token)
        add(token, deck, "warten", "freuen")
        val card = cards(queue(token, deck)).first()
        assertEquals("warten", phrase(card))
        assertEquals(listOf(1.0, 5.5, 10.0), card.path("answers").values().take(3).map { it.path("minutes").asDouble() })
        val promised = card.path("answers").get(3).path("days").asLong()

        val answer = UUID.randomUUID()
        val learning = answer(token, card, Fsrs.GOOD, answer).body
        assertEquals("learning", learning.path("state").asString())
        assertEquals(learning, answer(token, card, Fsrs.GOOD, answer).body)
        // Another device still shows the card as new.
        assertEquals("card_changed", answer(token, card, Fsrs.EASY).code)
        assertEquals("invalid_answer", answer(token, learning, 5).code)
        assertEquals(1, count("card_review", "card_id='${card.path("id").asString()}'"))
        // The step comes in ten minutes, so the other new card goes first.
        assertEquals("freuen", phrase(cards(queue(token, deck)).first()))
        val easy = answer(token, cards(queue(token, deck)).first(), Fsrs.EASY).body
        assertEquals("review", easy.path("state").asString())
        assertTrue(promised in 6..10, "$promised")
        assertEquals(listOf("warten"), cards(queue(token, deck)).map(::phrase))
        assertEquals(listOf(0, 1, 0, 2), counts(token, deck))

        val id = easy.path("id").asString()
        db.sql("update card set due=now()-interval '1 hour', last_review=now()-interval '9 days' where id='$id'").update()
        val due = cards(queue(token, deck)).first()
        val days = due.path("answers").get(2).path("days").asLong()
        val reviewed = answer(token, due, Fsrs.GOOD).body
        val expected = StudyDay.of("Europe/Berlin").start(days).toInstant()
        assertEquals(expected.toString(), reviewed.path("due").asString())
        assertEquals(9, db.sql("select elapsed_days from card_review where card_id='$id' order by reviewed_at desc limit 1").query(Int::class.javaObjectType).single())
        db.sql("update card set due=now()-interval '1 hour' where id='$id'").update()
        val lapsed = answer(token, cards(queue(token, deck)).single { it.path("id").asString() == id }, Fsrs.AGAIN).body
        assertEquals("relearning" to 1, lapsed.path("state").asString() to lapsed.path("lapses").asInt())
        assertEquals("invalid_zone", call("GET", "/api/decks/$deck/queue?zone=Nowhere", token).code)
    }

    @Test
    fun `daily limits count the cards of subdecks`() {
        val token = session()
        val top = deck(token)
        val verbs = deck(token, "Verben", top)
        add(token, verbs, "a", "b", "c")
        add(token, top, "d")
        assertEquals(200, call("PATCH", "/api/decks/$top", token, mapOf("new_per_day" to 2)).status)
        assertEquals(listOf(2, 0, 0, 4), counts(token, top))
        assertEquals(listOf(3, 0, 0, 3), counts(token, verbs))
        answer(token, cards(queue(token, top)).first(), Fsrs.EASY)
        assertEquals(listOf(1, 0, 0, 4), counts(token, top))
        assertEquals(1, cards(queue(token, top)).size)
        db.sql("update card set due=now()-interval '1 hour' where state='review' and deck_id='$verbs'").update()
        assertEquals(200, call("PATCH", "/api/decks/$top", token, mapOf("reviews_per_day" to 0)).status)
        assertEquals(listOf(1, 0, 0, 4), counts(token, top))
        assertEquals(listOf(2, 0, 1, 3), counts(token, verbs))
    }

    @Test
    fun `decks and cards can be arranged, searched and deleted`() {
        val token = session()
        val top = deck(token)
        val verbs = deck(token, "Verben", top)
        val other = deck(token, "Alltag")
        assertEquals("invalid_parent", call("PATCH", "/api/decks/$top", token, mapOf("parent" to verbs)).code)
        assertEquals("invalid_name", call("PATCH", "/api/decks/$top", token, mapOf("name" to " ")).code)
        assertEquals("invalid_limit", call("PATCH", "/api/decks/$top", token, mapOf("new_per_day" to -1)).code)
        assertTrue(call("PATCH", "/api/decks/$verbs", token, mapOf("top" to true)).body.path("parent").isNull)
        call("PATCH", "/api/decks/$verbs", token, mapOf("parent" to top))

        val notes = add(token, verbs, "warten", "100%").body.path("notes").values().toList()
        fun find(query: String) = cards(call("GET", "/api/decks/$top/cards?query=$query", token).body)
        assertEquals(listOf("warten"), find("BEISPIEL%20mit%20wart").map(::phrase))
        assertEquals(listOf("100%"), find("%25").map(::phrase))
        val note = notes.first().path("id").asString()
        assertEquals(listOf("verb"), call("PATCH", "/api/notes/$note", token, mapOf("tags" to listOf(" verb ", "verb", ""))).body.path("tags").values().map { it.asString() })
        assertEquals(listOf("warten"), find("verb").map(::phrase))
        assertEquals("invalid_card", call("PATCH", "/api/notes/$note", token, mapOf("content" to mapOf("phrase" to "warten"))).code)

        val card = find("warten").single().path("id").asString()
        val moved = call("PATCH", "/api/cards/$card", token, mapOf("deck" to other, "suspended" to true)).body
        assertEquals(other to true, moved.path("deck").asString() to moved.path("suspended").asBoolean())
        assertEquals(listOf(0, 0, 0, 1), counts(token, other))
        assertTrue(cards(queue(token, other)).isEmpty())

        // Somebody else sees and changes nothing.
        val stranger = session()
        for ((method, path) in listOf("GET" to "/api/decks/$top/cards", "GET" to "/api/decks/$top/queue", "PATCH" to "/api/decks/$top", "PATCH" to "/api/cards/$card", "PATCH" to "/api/notes/$note"))
            assertEquals(404, call(method, path, stranger, if (method == "PATCH") emptyMap<String, Any>() else null).status, "$method $path")
        assertEquals("not_found", call("PATCH", "/api/cards/$card", token, mapOf("deck" to deck(stranger))).code)
        for (path in listOf("/api/decks/$top", "/api/notes/$note")) assertEquals(204, call("DELETE", path, stranger).status)
        assertEquals(listOf(1, 0, 0, 1), counts(token, top))

        assertEquals(204, call("DELETE", "/api/decks/$top", token).status)
        assertEquals(0, count("note", "id='${notes.last().path("id").asString()}'"))
        assertEquals(1, count("note", "id='$note'"))
        assertEquals(204, call("DELETE", "/api/notes/$note", token).status)
        assertEquals(0, count("card", "id='$card'"))
    }

    @Test
    fun `a text is read aloud once and within the monthly limit`() {
        val token = session()
        val note = add(token, deck(token), "warten").body.path("notes").get(0)
        val audio = note.path("audio").values().associate { it.path("text").asString() to it.path("path").asString() }
        assertEquals(setOf("warten", "warten, ne?", "Beispiel mit warten.", "Noch einmal warten."), audio.keys)
        val path = audio.getValue("Beispiel mit warten.")
        repeat(2) {
            val (status, body) = download(path, token)
            assertEquals(200 to "mp3:Beispiel mit warten.", status to String(body))
            // A copy in the cache of the system would outlive the deleted history.
            assertEquals("no-store", cacheControl)
        }
        assertEquals(listOf("Beispiel mit warten."), Provider.speeches.toList())
        assertEquals(20, db.sql("select characters from speech_usage").query(Long::class.javaObjectType).single())
        assertEquals(404, download(path, session()).first)

        // An edited text needs a new recording, and the old one is gone.
        val content = Provider.phraseCard("warten") + ("examples" to listOf(mapOf("text" to "Ich warte.", "translation" to "I am waiting.")))
        assertEquals("invalid_card", call("PATCH", "/api/notes/${note.path("id").asString()}", token, mapOf("content" to content + ("gap" to mapOf("answer" to "warten")))).code)
        val edited = call("PATCH", "/api/notes/${note.path("id").asString()}", token, mapOf("content" to content + ("gap" to mapOf("answer" to "warte"))))
        assertEquals(200, edited.status, "$edited")
        assertEquals(404, download(path, token).first)
        assertEquals(0, count("note_audio", "note_id='${note.path("id").asString()}'"))

        Provider.speechStatus = 500
        assertEquals(502, download(audio.getValue("warten"), token).first)
        Provider.speechStatus = 200
        db.sql("update speech_usage set characters=195").update()
        repeat(2) { assertEquals("speech_monthly_limit", call("GET", audio.getValue("warten"), token).code) }
        assertEquals(1, count("admin_alert", "kind='speech_limit'"))
        assertTrue(Provider.tokens.size <= 1)

        // The owner sees the day, the month and what is left. 26 characters: the sentence and the word whose recording failed.
        // A timeout has no known cost and must not lower the average.
        db.sql("insert into ai_call(operation,day,op_key,status,model) values('phrase_cards',:day,'timeout','unknown','m')").param("day", today).update()
        // An answer without usage is charged with its reserve, which is no known cost either.
        db.sql("insert into ai_call(operation,day,op_key,status,model,cost_micros) values('phrase_cards',:day,'estimate','done','m',5000)").param("day", today).update()
        val usage = call("GET", "/internal/analytics/v1/usage", "owner").body
        assertEquals(30, usage.path("days").size())
        val last = usage.path("days").last()
        assertEquals(listOf(26, 1, 1, 2), listOf("speech_characters", "speech_recordings", "speech_failures", "speech_refusals").map { last.path(it).asInt() })
        assertEquals(195 to 200, usage.path("speech").path("month_characters").asInt() to usage.path("speech").path("monthly_limit").asInt())
        assertEquals(last.path("day").asString(), usage.path("speech").path("counted_since").asString())
        val operation = usage.path("ai").path("operations").single()
        assertEquals("phrase_cards", operation.path("operation").asString())
        assertEquals(listOf(3, 1, 1, 5000), listOf("calls", "unknown", "priced_calls", "estimated_micros").map { operation.path(it).asInt() })
        assertEquals(last.path("ai_spent_micros").asLong(), usage.path("ai").path("today").path("spent_micros").asLong())
        assertEquals("speech_limit", usage.path("alerts").path("recent").single().path("kind").asString())
        assertEquals(403, call("GET", "/internal/analytics/v1/usage", token).status)
        for (period in listOf("from=2026-02-30", "from=2026-02-02&to=2026-02-02", "from=2024-01-01&to=2026-01-01")) assertEquals(400, call("GET", "/internal/analytics/v1/usage?$period", "owner").status, period)
    }

    @Test
    fun `phrases follow the profile and are deleted with the history`() {
        val learner = session()
        val deck = deck(learner)
        add(learner, deck, "warten")
        val email = "phrases-${UUID.randomUUID()}@example.org"
        fun signIn(token: String): String {
            val code = call("POST", "/api/login/codes", body = mapOf("email" to email)).body.path("id").asString()
            val digits = Regex("\\b\\d{6}\\b").find(Provider.mails.last().path("text").asString())!!.value
            return call("POST", "/api/login", token, mapOf("id" to code, "code" to digits)).body.path("token").asString()
        }
        val profile = signIn(learner)
        assertEquals(listOf(1, 0, 0, 1), counts(profile, deck))
        // A guest on a second device brings another deck into the same profile.
        db.sql("delete from mail_delivery").update()
        codes.clock = { Instant.now().plusSeconds(61) }
        val tablet = session()
        val second = deck(tablet)
        val card = add(tablet, second, "freuen").body.path("notes").get(0).path("id").asString()
        val guests = listOf(deck, second).map { id -> db.sql("select learner from deck where id=cast(:id as uuid)").param("id", id).query(UUID::class.java).single() }
        val joined = signIn(tablet)
        assertEquals(listOf(1, 0, 0, 1), counts(joined, second))
        assertEquals(listOf(1, 0, 0, 1), counts(joined, deck))
        assertEquals(200, call("PATCH", "/api/notes/$card", joined, mapOf("tags" to listOf("x"))).status)
        assertEquals(204, call("DELETE", "/api/attempts", profile).status)
        assertEquals(0, call("GET", "/api/decks", profile).body.path("decks").size())
        assertEquals(0, count("deck", "id='$deck'") + count("card", "deck_id='$deck'") + count("phrase_request", "deck_id='$deck'"))
        // The next day no part of the call records leads to the learner, neither as a guest nor as a profile.
        db.sql("update ai_call set day=day-1").update()
        gateway.forgetDeletedLearners()
        assertEquals(2, count("ai_call"))
        for (id in guests) assertEquals(0, count("ai_call", "cast(ai_call as text) like '%$id%'"))
    }

    /** The model offers "unter", which is right as well, and "für", which is wrong. */
    private fun choices(request: JsonNode): Map<String, Any?> = if (request.path("text").path("format").path("name").asString() != "phrase_cards") Provider.good(request)
        else Provider.answer(mapOf("cards" to listOf(Provider.phraseCard("erkranken an") + mapOf("cases" to listOf(mapOf("word" to "an", "case" to "Dativ")),
            "question" to mapOf("text" to "Viele [erkranken] an Grippe.", "translation" to "Many fall ill with flu.", "wrong" to listOf("unter", "für"))))))
    private fun gap(reply: Reply) = reply.body.path("notes").get(0).path("content").path("gap").let { gap -> gap.path("answer").asString() to gap.path("options").values().map { it.asString() } }

    @Test
    fun `a second call removes the options that are right as well`() {
        val token = session()
        val deck = deck(token)
        Provider.reply = ::choices
        val id = UUID.randomUUID()
        val reply = add(token, deck, "erkranken an", id = id)
        assertEquals("an" to listOf("an", "für"), gap(reply), "$reply")
        assertEquals(listOf("phrase_cards", "phrase_check"), Provider.requests.map { it.path("text").path("format").path("name").asString() })
        assertTrue("Viele erkranken unter Grippe." in Provider.requests.last().path("input").asString())
        assertEquals(reply.body, add(token, deck, "erkranken an", id = id).body)
        assertEquals(2, Provider.requests.size)

        // The check is paid from the share for phrases, but it is not another request of the learner.
        db.sql("insert into ai_call(learner,operation,day,op_key,status,model,cost_micros) select learner,'phrase_cards',:day,'x'||n,'done','m',1 from deck, generate_series(1,28) n where id='$deck'")
            .param("day", today).update()
        assertEquals("an" to listOf("an", "für"), gap(add(token, deck, "erkranken an")))
        assertEquals("ai_learner_limit", add(token, deck, "erkranken an").code)
        assertEquals(200, review(token, id(letter(token))).status)
    }

    @Test
    fun `cards are kept without options if the check fails or takes too long`() {
        val token = session()
        val deck = deck(token)
        Provider.reply = { request -> if (request.path("text").path("format").path("name").asString() == "phrase_check") Provider.answer(mapOf("x" to 1)) else choices(request) }
        assertEquals("an" to emptyList(), gap(add(token, deck, "erkranken an")))
        // No money is left for the check, but the cards are paid and stay.
        Provider.reply = { request -> choices(request).also { db.sql("update ai_budget set paused=true").update() } }
        assertEquals("an" to emptyList(), gap(add(token, deck, "erkranken an")))
        db.sql("update ai_budget set paused=false").update()

        val gate = CountDownLatch(1)
        Provider.reply = { request -> if (request.path("text").path("format").path("name").asString() == "phrase_check") gate.await(3, TimeUnit.SECONDS); choices(request) }
        val id = UUID.randomUUID()
        assertEquals("an" to emptyList(), gap(add(token, deck, "erkranken an", id = id)))
        gate.countDown()
        // All tests share the limit of AI requests, so the wait looks into the database.
        val until = System.nanoTime() + 5_000_000_000
        while (count("note", "batch='$id' and content->'gap'->>'options' is not null") == 0L && System.nanoTime() < until) Thread.sleep(20)
        assertEquals("an" to listOf("an", "für"), gap(add(token, deck, "erkranken an", id = id)))
        assertEquals(0, count("ai_budget", "reserved_micros<>0"))
    }

    @Test
    fun `the check keeps only options that the model calls wrong`() {
        val json = tools.jackson.module.kotlin.jacksonObjectMapper()
        fun card(text: String, answer: String, vararg options: String) = PhraseContent("warten auf", meaning = "to wait", examples = listOf(PhraseExample(text, "x")), gap = Gap(answer, options.toList().ifEmpty { null }))
        fun checked(card: PhraseContent, role: String, vararg verdicts: Pair<String, Boolean>) = PhraseCheck.accept(json.valueToTree(mapOf("cards" to listOf(mapOf("id" to 4, "role" to role,
            "options" to verdicts.map { mapOf("sentence" to it.first, "correct" to it.second) })))), mapOf(4 to card)).getValue(4).gap
        val card = card("Auf wen wartest du, auf Anna?", "auf", "an", "auf", "für")
        assertEquals(listOf("an", "auf"), checked(card, "phrase", "Auf wen wartest du, an Anna?" to false, "Auf wen wartest du, für Anna?" to true)?.options)
        // An option without a verdict is not offered.
        assertEquals(Gap("auf"), checked(card, "phrase", "Auf wen wartest du, an Anna?" to true))
        // The server has moved this gap from the verb to the preposition of a place. It goes back, and nothing of that is in the JSON.
        val moved = PhraseCards.accept(json.valueToTree(mapOf("cards" to listOf(Provider.phraseCard("warten auf") + mapOf("cases" to listOf(mapOf("word" to "auf", "case" to "Akkusativ")),
            "question" to mapOf("text" to "Ich [warte] auf Station, bis der Arzt mich aufruft.", "translation" to "x", "wrong" to listOf("an", "für")))))), 1, json).single()!!
        assertEquals("auf", moved.gap?.answer)
        assertEquals(Gap("warte"), checked(moved, "place"))
        assertEquals(listOf("bevor", "weil"), checked(card("Ruf an, bevor du kommst.", "bevor", "bevor", "weil"), "time", "Ruf an, weil du kommst." to false)?.options)
        assertEquals(setOf("answer", "options"), json.valueToTree<JsonNode>(moved).path("gap").propertyNames().toSet())
        assertEquals(mapOf(1 to Gap("auf")), PhraseCheck.accept(json.valueToTree(mapOf("cards" to emptyList<Any>())), mapOf(1 to card)).mapValues { it.value.gap })
        assertEquals(listOf(true, true, false), listOf(card, moved, card("Ich warte auf dich.", "warte")).map(PhraseCheck::needed))
    }

    @Test
    fun `a request that finished during the token count is not paid again`() {
        val token = session()
        val deck = deck(token)
        for (phrases in listOf(arrayOf("warten auf", "xyzzy"), arrayOf("xyzzy"))) {
            Provider.reset()
            val before = count("ai_call")
            val id = UUID.randomUUID()
            val (fast, slow) = overtaken { add(token, deck, *phrases, id = id) }
            assertEquals(200, fast.status, "$fast")
            assertEquals(fast, slow)
            assertEquals(2, Provider.countRequests.size)
            assertEquals(1, Provider.requests.size)
            assertEquals(before + 1, count("ai_call"))
        }
        assertEquals(0, count("ai_budget", "reserved_micros<>0"))
        assertEquals(listOf(1, 0, 0, 1), counts(token, deck))
    }

    @Test
    fun `a deck deleted during the paid call leaves no cards behind`() {
        val token = session()
        val deck = deck(token)
        Provider.delayMs = 800
        val adding = CompletableFuture.supplyAsync { add(token, deck, "unterwegs") }
        while (Provider.requests.isEmpty()) Thread.sleep(10)
        assertEquals(204, call("DELETE", "/api/decks/$deck", token).status)
        assertEquals(404, adding.join().status)
        assertEquals(0, count("note", "content->>'phrase'='unterwegs'"))
        assertEquals("done", db.sql("select status from ai_call").query(String::class.java).single())
        assertEquals(0, count("ai_budget", "reserved_micros<>0"))
    }

    @Test
    fun `an unusable card does not spoil the others`() {
        val json = tools.jackson.module.kotlin.jacksonObjectMapper()
        fun card(change: Map<String, Any?>) = Provider.phraseCard("warten") + change
        val cards = PhraseCards.accept(json.valueToTree(mapOf("cards" to listOf(card(emptyMap()), card(mapOf("meaning" to " ")), card(mapOf("question" to null, "second_example" to mapOf("text" to "N/A", "translation" to "N/A"))),
            card(mapOf("colloquial" to mapOf("text" to "Warten", "note" to "x"), "cases" to emptyList<Any>()))))), 4, json)
        assertEquals(listOf(true, false, false, true), cards.map { it != null })
        assertNull(cards.last()!!.colloquial)
        assertNull(cards.last()!!.pattern)
        assertEquals(Gap("warten"), cards.first()!!.gap)
        assertEquals(listOf(2, 1), listOf(cards.first()!!, PhraseCards.accept(json.valueToTree(mapOf("cards" to listOf(card(mapOf("second_example" to mapOf("text" to "—", "translation" to "—")))))), 1, json).single()!!).map { it.examples.size })

        fun pattern(vararg cases: Pair<String, String>) = PhraseCards.accept(json.valueToTree(mapOf("cards" to listOf(card(mapOf(
            "cases" to cases.map { mapOf("word" to it.first, "case" to it.second) }))))), 1, json).single()!!.pattern
        assertEquals("jemandem + Dat., etwas + Akk.", pattern("jemandem" to "Dativ", "etwas" to "Akkusativ"))
        assertNull(pattern())

        // Without one clear gap the card asks by its meaning.
        fun gap(text: String, vararg wrong: String) = PhraseCards.accept(json.valueToTree(mapOf("cards" to listOf(card(mapOf(
            "question" to mapOf("text" to text, "translation" to "x", "wrong" to wrong.toList())))))), 1, json).single()!!.also { assertFalse("[" in it.examples.first().text) }.gap
        assertEquals(Gap("auf", listOf("an", "auf", "über")), gap("Ich warte [auf] dich.", "über", "an"))
        assertEquals(Gap("Trotzdem", listOf("Obwohl", "Trotzdem")), gap("[Trotzdem] gehe ich.", "obwohl", "Trotzdem"))
        assertEquals(Gap("über"), gap("Reden wir [über] uns."))
        for (bad in listOf(gap("Ich höre auf, [auf] dich zu warten."), gap("Er kommt dar[auf]."), gap("[Je] mehr, [desto] besser."), gap("Ich warte auf dich."))) assertNull(bad)

        // The gap of a phrase with a preposition is the preposition, whatever the model has marked.
        fun own(phrase: String, text: String, wrong: List<String>? = listOf("an", "für"), vararg words: String = arrayOf("auf")) = PhraseCards.accept(json.valueToTree(mapOf("cards" to listOf(card(mapOf(
            "phrase" to phrase, "cases" to words.map { mapOf("word" to it, "case" to "Akkusativ") }, "question" to mapOf("text" to text, "translation" to "x", "wrong" to wrong)))))), 1, json).single()!!.gap?.copy(marked = null)
        val auf = Gap("auf", listOf("an", "auf", "für"))
        for (phrase in listOf("sich vorbereiten auf", "sich auf etwas vorbereiten")) for (text in listOf("Ich [bereite] mich auf die Prüfung vor.", "Ich [bereite mich auf] die Prüfung vor.",
            "Ich [bereite] mich auf die Prüfung [vor].", "Ich bereite mich [auf] die Prüfung vor.")) assertEquals(auf, own(phrase, text))
        assertEquals(Gap("auf"), own("stolz auf etwas sein", "Wir sind [stolz] auf unser Team.", null))
        assertEquals(Gap("auf"), own("stolz auf etwas sein", "Wir sind [stolz] auf unser Team.", listOf("froh", "auf")))
        assertEquals(Gap("Auf", listOf("An", "Auf", "Für")), own("auf jemanden warten", "Auf wen [wartest] du?"))
        assertEquals(Gap("für", listOf("für", "um")), own("sich bei jemandem für etwas entschuldigen", "Ich entschuldige mich [für] den Lärm.", listOf("bei", "um"), "bei", "für"))
        // Without one clear preposition the marked word stays, but not with the options for a preposition.
        assertEquals(Gap("Pass"), own("auf etwas aufpassen", "[Pass] auf das Kind auf."))
        assertEquals(Gap("Ruhe"), own("in Ruhe lassen", "Lass mich in [Ruhe].", null, "in"))
        assertEquals(Gap("sag"), own("Bescheid sagen", "Dann [sag] mir Bescheid.", listOf("über", "auf"), "jemandem"))
        assertEquals(Gap("weil", listOf("deshalb", "wegen", "weil")), own("weil", "Ich bleibe hier, [weil] es regnet.", listOf("wegen", "deshalb"), words = emptyArray()))
        assertEquals(Gap("während", listOf("bevor", "wenn", "während")), own("während", "Ich lese, [während] er schläft.", listOf("bevor", "wenn"), words = emptyArray()))
        // The same preposition of another part of the sentence is not the one of the phrase.
        assertEquals(Gap("daran"), own("an etwas denken", "Ich habe an der Haltestelle [daran] gedacht.", listOf("auf", "über"), "an"))
        assertEquals(Gap("denkst"), own("an etwas denken", "Woran [denkst] du an diesem Morgen?", listOf("auf", "über"), "an"))
        assertEquals(Gap("verliebt"), own("sich in jemanden verlieben", "Sie haben sich in der Schule [verliebt].", listOf("an", "mit"), "in"))
        // An option that is correct as well would be marked as wrong.
        assertEquals(Gap("an", listOf("an", "auf")), own("an etwas leiden", "Sie leidet [an] chronischen Schmerzen.", listOf("unter", "auf"), "an"))
        assertEquals(Gap("um", listOf("an", "um")), own("sich bewerben um", "Er [bewirbt] sich um eine Stelle.", listOf("auf", "an"), "um"))
        assertEquals(Gap("Falls", listOf("Falls", "Ob")), own("falls", "[Falls] es regnet, bleiben wir hier.", listOf("wenn", "ob"), words = emptyArray()))
        // A whole example leaves nothing to answer from, and a pronoun says nothing about the phrase.
        assertNull(own("Von mir aus.", "[Von mir aus.]", null))
        assertEquals(Gap("Von mir aus"), own("Von mir aus.", "Gehen wir? – [Von mir aus].", null))
        assertEquals(Gap("Das kommt darauf an"), own("Das kommt darauf an.", "Kommst du? – [Das kommt darauf an]."))
        assertNull(own("Das ist mir egal.", "Das ist [mir] egal.", null))
        assertEquals(Gap("dich"), own("dich", "Ich sehe [dich].", null))

        val full = PhraseCards.accept(json.valueToTree(mapOf("cards" to listOf(card(mapOf("forms" to mapOf("present" to " ", "past" to "wartete", "perfect" to "hat gewartet"),
            "related" to List(4) { mapOf("phrase" to "p$it", "meaning" to "m", "example" to "Satz $it.", "translation" to "t") }))))), 1, json).single()!!
        assertEquals(VerbForms(null, "wartete", "hat gewartet"), full.forms)
        assertEquals(listOf("p0", "p1", "p2"), full.related.map { it.phrase })
        assertTrue("Satz 2." in full.spoken())
        assertFalse(runCatching { PhraseCards.accept(json.valueToTree(mapOf("cards" to emptyList<Any>())), 1, json) }.isSuccess)
    }
}
