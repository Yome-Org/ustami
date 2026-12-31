package org.ustami

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.lang.management.ManagementFactory
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

/** The packages come from Anki itself, tools/anki-decks.py makes them and shows our export through Anki. */
class AnkiTests : ApiTest() {
    private fun packaged(name: String) = checkNotNull(javaClass.getResourceAsStream("/anki/$name.apkg")).readAllBytes()
    private fun import(token: String, file: ByteArray) = call("POST", "/api/imports?zone=Europe/Berlin", token, file, type = "application/octet-stream")
    private fun export(token: String, deck: String? = null): ByteArray =
        download("/api/export?zone=Europe/Berlin${deck?.let { "&deck=$it" }.orEmpty()}", token).also { assertEquals(200, it.first) }.second
    private fun decks(token: String) = call("GET", "/api/decks", token).body.path("decks").values().toList()
    private fun paths(token: String): Map<String, JsonNode> = decks(token).let { all ->
        fun path(deck: JsonNode): String = all.find { it.path("id") == deck.path("parent") }?.let { path(it) + "/" }.orEmpty() + deck.path("name").asString()
        all.associateBy(::path)
    }
    private fun cards(token: String): List<JsonNode> = decks(token).filter { it.path("parent").isNull }.flatMap { call("GET", "/api/decks/${it.path("id").asString()}/cards", token).body.path("cards").values() }
    private fun titled(token: String, title: String) = cards(token).filter { it.path("page").path("title").asString() == title }
    /** What has to survive the way through a file: the sides, the schedule and the history of every card. */
    private fun content(token: String): Set<List<Any?>> = db.sql("""select content::text, tags::text, guid, ordinal, state, step, round(stability::numeric,3), round(difficulty::numeric,3), due, last_review,
        reps, lapses, suspended, factor, deck.name, new_per_day, (select string_agg(concat_ws(' ', rating, answer.state, reviewed_at, duration_ms, factor), ',' order by reviewed_at) from card_review answer where card_id=card.id)
        from card join note on note.id=note_id join deck on deck.id=deck_id join learner_session on learner_session.learner=note.learner where token_hash=:token""").param("token", sha256(token))
        .query { rs, _ -> (1..17).map { rs.getObject(it)?.toString() } }.list().toSet()

    @Test
    fun `both formats of Anki come with decks, media and progress in any language`() {
        for (name in listOf("latest", "legacy")) {
            val token = session()
            val report = import(token, packaged(name))
            assertEquals(200, report.status, "$name $report")
            assertEquals(mapOf("notes" to 6, "cards" to 8, "existing" to 0, "skipped" to 0, "media" to 2, "missing_media" to 0), report.body.properties().associate { it.key to it.value.asInt() }, name)
            assertEquals(setOf("Japonština", "Japonština/Slovesa", "العربية"), paths(token).keys)

            val cat = titled(token, "猫").single()
            assertEquals("kočka", cat.path("page").path("subtitle").asString())
            assertEquals("猫 ", cat.path("page").path("question").asString())
            assertEquals(listOf("猫.wav"), cat.path("page").path("question_sounds").values().map { it.asString() })
            assertEquals(0, cat.path("page").path("answer_sounds").size())
            assertTrue("<img src=\"ustami-media://note/ko%C4%8Dka%201.png\">" in cat.path("page").path("answer").asString(), "$cat")
            assertEquals(listOf("n5", "zvířata"), cat.path("note").path("tags").values().map { it.asString() }.sorted())
            assertEquals(0, cat.path("note").path("audio").size(), "Only the sound of the deck")
            // The day stays the one that Anki promised, and the memory comes from the answers.
            assertEquals(Instant.parse("2026-12-17T03:00:00Z"), Instant.parse(cat.path("due").asString()))
            assertEquals(listOf("review", 6, 1), listOf(cat.path("state").asString(), cat.path("reps").asInt(), cat.path("lapses").asInt()))
            val history = db.sql("select state, stability, elapsed_days from card_review where card_id=:id order by reviewed_at").param("id", UUID.fromString(cat.path("id").asString()))
                .query { rs, _ -> Triple(rs.getString(1), rs.getDouble(2), rs.getObject(3) as Int?) }.list()
            assertEquals(listOf("new", "learning", "review", "review", "relearning", "review"), history.map { it.first })
            assertEquals(listOf(null, 0, 1, 3, 0, 1), history.map { it.third })
            assertEquals(2.3065, history.first().second, 0.0001)
            assertTrue(history[3].second < history[2].second)

            val read = titled(token, "読む").single()
            val memory = db.sql("select stability, difficulty from card where id=:id").param("id", UUID.fromString(read.path("id").asString())).query { rs, _ -> rs.getDouble(1) to rs.getDouble(2) }.single()
            assertEquals(61.5 to 3.25, memory, "The state that Anki has calculated")
            val front = read.path("page").path("question").asString()
            assertEquals("<ruby>日本語<rt>にほんご</rt></ruby>を<ruby>読<rt>よ</rt></ruby>むbez nápovědy", front)
            val everything = read.path("page").toString()
            for (unsafe in listOf("script", "onerror", "example.org", "href")) assertFalse(unsafe in everything, "$unsafe in $everything")

            val gaps = titled(token, "私は水を飲む。").sortedBy { it.path("page").path("question").asString().indexOf("cloze\"") }
            assertEquals(listOf("""私は<span class="cloze">[...]</span>を<span class="cloze-inactive">飲む</span>。""", """私は<span class="cloze-inactive">水</span>を<span class="cloze">[sloveso]</span>。"""),
                gaps.map { it.path("page").path("question").asString() })
            assertEquals("learning", gaps[0].path("state").asString())
            assertEquals(Instant.parse("2026-12-02T09:00:00Z"), Instant.parse(gaps[0].path("due").asString()))

            // Without a history the interval and the ease of Anki have to do.
            val book = titled(token, "كتاب").single()
            assertEquals("review", book.path("state").asString())
            assertEquals(100.0, db.sql("select stability from card where id=:id").param("id", UUID.fromString(book.path("id").asString())).query(Double::class.javaObjectType).single(), 0.001)
            assertTrue("kniha" in book.path("page").path("answer").asString())
            assertEquals(1, titled(token, "食べる").count { it.path("suspended").asBoolean() })

            val media = "/api/notes/${cat.path("note").path("id").asString()}/media?name="
            val (status, picture) = download(media + URLEncoder.encode("kočka 1.png", Charsets.UTF_8), token)
            assertEquals(200, status)
            assertEquals("no-store", cacheControl)
            assertEquals("PNG", String(picture, 1, 3, Charsets.ISO_8859_1))
            assertEquals(404, download(media + "other.png", token).first)
            assertEquals(404, download(media + URLEncoder.encode("kočka 1.png", Charsets.UTF_8), session()).first)
        }
    }

    @Test
    fun `an imported card is studied, moved and found like any other`() {
        val token = session()
        import(token, packaged("latest"))
        val deck = paths(token).getValue("Japonština/Slovesa").path("id").asString()
        val queue = call("GET", "/api/decks/$deck/queue?zone=Europe/Berlin", token).body.path("cards").values().toList()
        val card = queue.first { it.path("state").asString() == "new" }
        assertTrue(card.path("page").path("question").asString().isNotEmpty())
        val answered = call("POST", "/api/cards/${card.path("id").asString()}/reviews", token, mapOf("id" to UUID.randomUUID(), "rating" to 3, "reps" to 0))
        assertEquals(200, answered.status, "$answered")
        assertEquals("learning", answered.body.path("state").asString())
        assertEquals(card.path("page"), answered.body.path("page"))
        assertEquals(1, call("GET", "/api/decks/$deck/cards?query=" + URLEncoder.encode("odkaz", Charsets.UTF_8), token).body.path("cards").size())
        val note = card.path("note").path("id").asString()
        assertEquals("invalid_card", call("PATCH", "/api/notes/$note", token, mapOf("content" to mapOf("phrase" to "warten"))).code)
        assertEquals(200, call("PATCH", "/api/notes/$note", token, mapOf("tags" to listOf("mine"))).status)
    }

    @Test
    fun `a second import adds only what is new and keeps the progress`() {
        val token = session()
        import(token, packaged("legacy"))
        val before = content(token)
        val again = import(token, packaged("latest")).body
        assertEquals(listOf(0, 6), listOf(again.path("notes").asInt(), again.path("existing").asInt()))
        assertEquals(before, content(token))
        assertEquals(3, decks(token).size)

        val deck = paths(token).getValue("العربية").path("id").asString()
        assertEquals(204, call("DELETE", "/api/decks/$deck", token).status)
        val back = import(token, packaged("latest")).body
        assertEquals(listOf(2, 4), listOf(back.path("notes").asInt(), back.path("existing").asInt()))
        assertEquals(before, content(token))
    }

    @Test
    fun `a repeated import brings back single cards and keeps the others`() {
        val token = session()
        // The second gap is a later addition: the note here does not have it.
        import(token, altered(packaged("legacy"), "update notes set flds=replace(flds,'{{c2::飲む::sloveso}}','飲む')", "delete from cards where ord=1 and nid in (select id from notes where flds like '%飲む%')"))
        val before = content(token)
        val (gone, kept) = titled(token, "食べる").map { it.path("id").asString() }
        val deck = UUID.randomUUID().toString()
        call("POST", "/api/decks", token, mapOf("id" to deck, "name" to "Za chvíli pryč"))
        assertEquals(200, call("PATCH", "/api/cards/$gone", token, mapOf("deck" to deck)).status)
        val reps = cards(token).single { it.path("id").asString() == kept }.path("reps").asInt()
        assertEquals(200, call("POST", "/api/cards/$kept/reviews", token, mapOf("id" to UUID.randomUUID(), "rating" to 3, "reps" to reps)).status)
        val studied = cards(token).single { it.path("id").asString() == kept }
        assertEquals(204, call("DELETE", "/api/decks/$deck", token).status)
        assertEquals(6, cards(token).size)

        val report = import(token, packaged("legacy")).body
        assertEquals(listOf(0, 1, 6), listOf("notes", "cards", "existing").map { report.path(it).asInt() }, "$report")
        assertEquals(studied, cards(token).single { it.path("id").asString() == kept })
        assertEquals(1, (before - content(token)).size, "Only the answered card differs, the other one is back with its schedule and answers")
        assertEquals(0, import(token, packaged("legacy")).body.path("cards").asInt())
    }

    @Test
    fun `an export brings back every field, file, date and answer`() {
        Provider.reset()
        val token = session()
        import(token, packaged("latest"))
        val top = paths(token).getValue("Japonština").path("id").asString()
        call("PATCH", "/api/decks/$top", token, mapOf("new_per_day" to 7))
        assertEquals(200, call("POST", "/api/phrases", token, mapOf("id" to UUID.randomUUID(), "deck" to top, "phrases" to listOf("warten auf"))).status)
        val phrase = cards(token).single { it.path("page").isNull }
        phrase.path("note").path("audio").values().forEach { assertEquals(200, download(it.path("path").asString(), token).first) }

        val file = export(token)
        // For a look at it in Anki: python tools/anki-decks.py check apps/api/build/anki-export.apkg
        Files.write(Path.of("build/anki-export.apkg"), file)
        val other = session()
        val report = import(other, file).body
        assertEquals(listOf(7, 9, 0), listOf("notes", "cards", "skipped").map { report.path(it).asInt() }, "$report")
        // A generated card arrives as an ordinary one.
        val generated = phrase.path("note").path("id").asString()
        fun imported(token: String) = content(token).filter { row -> row[2] != null && row[2] != generated }.toSet()
        assertEquals(8, imported(token).size)
        assertEquals("", (imported(token) - imported(other)).joinToString("\n") + (imported(other) - imported(token)).joinToString("\n"))
        assertEquals(cards(token).filter { !it.path("page").isNull }.map { it.path("page") }.toSet(), cards(other).filter { it.path("note").path("tags").size() > 0 || it.path("page").path("title").asString() != "warten auf" }.map { it.path("page") }.toSet())
        val copy = titled(other, "warten auf").single().path("page")
        assertTrue("[…]" in copy.path("question").asString() && "warten auf" in copy.path("answer").asString(), "$copy")
        assertEquals(1, copy.path("answer_sounds").size(), "The sentence is read aloud after the answer")
        assertEquals(7, paths(other).getValue("Japonština").path("new_per_day").asInt())
        // It is still the same note, so the file does not double it here.
        assertEquals(7, import(token, file).body.path("existing").asInt())

        val part = session()
        assertEquals(2, import(part, export(token, paths(token).getValue("العربية").path("id").asString())).body.path("notes").asInt())
        assertEquals(setOf("العربية"), paths(part).keys)
        assertEquals(404, download("/api/export?deck=$top", other).first)
        assertEquals(200, download("/api/export", session()).first)
    }

    @Test
    fun `files with one name and different content both survive an export`() {
        val token = session()
        import(token, packaged("latest"))
        val changed = repack(packaged("legacy")) { name, body -> if (body.size > 4 && String(body, 0, 4, Charsets.ISO_8859_1) == "RIFF") body + 1 else body }
        // The second collection has a note of its own with a sound of the same name.
        db.sql("update note set guid='another' where content::text like '%猫.wav%'").update()
        assertEquals(1, import(token, changed).body.path("notes").asInt())
        val other = session()
        assertEquals(3, import(other, export(token)).body.path("media").asInt())
        assertEquals(2, titled(other, "猫").flatMap { it.path("page").path("question_sounds").values() }.toSet().size)
    }

    @Test
    fun `files of templates and styles keep to their own cards in an export`() {
        fun variant(file: ByteArray, vararg more: String) = altered(file, "update col set models=replace(replace(models,'{{Front}}','{{Front}}<img src=''kočka 1.png''>'),'.card {','.card { background: url(ko%C4%8Dka%201.png);')", *more)
        val token = session()
        import(token, variant(packaged("legacy")))
        val changed = repack(packaged("legacy")) { name, body -> if (body.size > 4 && String(body, 1, 3, Charsets.ISO_8859_1) == "PNG") body + 1 else body }
        assertEquals(6, import(token, variant(changed, "update notes set guid=guid||'x', flds=replace(flds,'kočka 1.png','ko%C4%8Dka%201%2Epng')")).body.path("notes").asInt())
        fun pictures(token: String) = titled(token, "猫").map { card ->
            val page = card.path("page")
            val names = Regex("ustami-media://note/([^\")]+)").findAll(listOf("question", "answer", "css").joinToString { page.path(it).asString() }).map { it.groupValues[1] }.toList()
            assertEquals(4, names.size, "The template on both sides, the field and the style: $page")
            names.map { name -> download("/api/notes/${card.path("note").path("id").asString()}/media?name=$name", token).also { assertEquals(200, it.first, name) }.second.size }.toSet().single()
        }.toSet()
        assertEquals(2, pictures(token).size)
        val other = session()
        val file = export(token)
        Files.write(Path.of("build/anki-export-names.apkg"), file)
        assertEquals(listOf(12, 3, 0), import(other, file).body.let { report -> listOf("notes", "media", "missing_media").map { report.path(it).asInt() } })
        assertEquals(pictures(token), pictures(other))
    }

    @Test
    fun `an export finds a free name when the new one is taken too`() {
        val picture = ZipInputStream(ByteArrayInputStream(packaged("legacy"))).use { zip -> generateSequence { zip.nextEntry }.map { zip.readAllBytes() }.first { it.size > 4 && String(it, 1, 3, Charsets.ISO_8859_1) == "PNG" } }
        /** A deck of its own whose picture has this name and content. */
        fun deck(id: Int, name: String, body: ByteArray) = repack(altered(packaged("legacy"), "update notes set guid=guid||'$id', flds=replace(flds,'kočka 1.png','$name')")) { entry, old ->
            when { old.contentEquals(picture) -> body; entry == "media" -> ObjectMapper().readTree(old).properties().associate { it.key to it.value.asString().replace("kočka 1.png", name) }.let(ObjectMapper()::writeValueAsBytes); else -> old }
        }
        val last = picture + 9
        val hash = java.security.MessageDigest.getInstance("MD5").digest(last).joinToString("") { "%02x".format(it) }
        val token = session()
        // The names that the last picture would get are taken, and one differs only in a capital letter.
        val names = listOf("kočka 1.png", "kočka 1-${hash.take(8)}.png", "Kočka 1-$hash.png", "KOČKA 1.png", "kočka 1.png")
        names.forEachIndexed { index, name -> assertEquals(6, import(token, deck(index, name, if (index == 4) last else picture + ByteArray(index) { 1 })).body.path("notes").asInt()) }
        fun pictures(token: String) = titled(token, "猫").map { card ->
            val name = Regex("ustami-media://note/([^\"]+)").find(card.path("page").path("answer").asString())!!.groupValues[1]
            download("/api/notes/${card.path("note").path("id").asString()}/media?name=$name", token).also { assertEquals(200, it.first, name) }.second.toList()
        }.toSet()
        assertEquals(5, pictures(token).size)
        val file = export(token)
        Files.write(Path.of("build/anki-export-taken.apkg"), file)
        val media = ZipInputStream(ByteArrayInputStream(file)).use { zip -> generateSequence { zip.nextEntry }.first { it.name == "media" }; ObjectMapper().readTree(zip.readAllBytes()) }.values().map { it.asString().lowercase() }
        assertEquals(6, media.toSet().size)
        assertEquals(6, media.size)
        val other = session()
        import(other, file)
        assertEquals(pictures(token), pictures(other))
    }

    @Test
    fun `a damaged or unfit file changes nothing`() {
        val token = session()
        val good = packaged("legacy")
        fun refused(status: Int, code: String, file: ByteArray) = import(token, file).let { assertEquals(status to code, it.status to it.code) }
        refused(422, "invalid_package", "no package".toByteArray())
        refused(422, "invalid_package", good.copyOf(good.size / 2))
        refused(422, "invalid_package", repack(good) { name, body -> body.takeIf { name != "collection.anki21" } })
        refused(422, "invalid_package", repack(good) { name, body -> if (name == "collection.anki21") "SQLite format 3\u0000".toByteArray() + ByteArray(5000) else body })
        // Impossible dates and a text that no real deck has.
        refused(422, "invalid_package", altered(good, "update col set crt=9e18"))
        refused(422, "invalid_package", altered(good, "update cards set type=2, queue=2, data='{\"s\":1,\"d\":5,\"lrt\":1e300}'"))
        refused(422, "invalid_package", altered(good, "update notes set flds=hex(zeroblob(9000000))"))
        // The first pages are fine, the notes are not.
        refused(422, "invalid_package", repack(good) { name, body -> if (name == "collection.anki21") body.copyOf().also { it.fill(-1, 8 * 4096, body.size) } else body })
        refused(422, "unsupported_package", repack(good) { name, body -> if (name == "meta") byteArrayOf(8, 9) else body })
        refused(413, "package_too_large", ByteArray(1_000_001))
        // Clients know the limit before they send a file.
        assertEquals(1_000_000, call("GET", "/api/decks", token).body.path("package_bytes").asInt())
        // Two copies of the media do not fit into the space of one learner.
        assertEquals("media_full", import(token, repack(good) { _, body -> if (body.size > 4 && String(body, 0, 4, Charsets.ISO_8859_1) == "RIFF") body + ByteArray(6000) else body }).code)
        assertEquals(0, decks(token).size)
        assertEquals(401, call("POST", "/api/imports", null, good, type = "application/octet-stream").status)
        assertEquals("invalid_zone", call("POST", "/api/imports?zone=Moon", token, good, type = "application/octet-stream").code)
        // A missing picture is reported and does not stop the cards.
        val report = import(token, repack(good) { name, body -> body.takeIf { !(name == "0" || name == "1") } }).body
        assertEquals(listOf(6, 0, 2), listOf("notes", "media", "missing_media").map { report.path(it).asInt() })
        // Nor does the package have to name it. A file counts once, however its name is written, and an address is none.
        val lost = "<img src=\"a%20b.png\"><img src=\"a b.png\"><img src=\"//example.org/c.png\">[sound:lost.mp3]"
        val unnamed = import(session(), altered(good, "update notes set flds=flds||'$lost' where id=(select min(id) from notes)")).body
        assertEquals(listOf(6, 2, 2), listOf("notes", "media", "missing_media").map { unnamed.path(it).asInt() })
    }

    @Test
    fun `deleting a card leaves the other cards of its note`() {
        val token = session()
        import(token, packaged("latest"))
        val (one, two) = titled(token, "食べる").map { it.path("id").asString() }
        assertEquals(200, call("POST", "/api/cards/$two/reviews", token, mapOf("id" to UUID.randomUUID(), "rating" to 3, "reps" to cards(token).single { it.path("id").asString() == two }.path("reps").asInt())).status)
        fun answers() = db.sql("select count(*) from card_review where card_id=:id").param("id", UUID.fromString(two)).query(Long::class.javaObjectType).single()
        val before = answers()
        assertEquals(204, call("DELETE", "/api/cards/$one", session()).status)
        assertEquals(8, cards(token).size, "Not a card of this learner")
        repeat(2) { assertEquals(204, call("DELETE", "/api/cards/$one", token).status) }
        assertEquals(listOf(two), titled(token, "食べる").map { it.path("id").asString() })
        assertEquals(before, answers())
        assertEquals(204, call("DELETE", "/api/cards/$two", token).status)
        assertEquals(0, db.sql("select count(*) from note join learner_session s on s.learner=note.learner where token_hash=:token and content::text like '%食べる%'").param("token", sha256(token)).query(Long::class.javaObjectType).single())
    }

    @Test
    fun `deleting takes the media and the types along`() {
        fun left(token: String) = db.sql("""select (select count(*) from note_media join deck_import on id=import_id where learner=s.learner) + (select count(*) from note_type where learner=s.learner)
            from learner_session s where token_hash=:token""").param("token", sha256(token)).query(Long::class.javaObjectType).single()
        val token = session()
        import(token, packaged("latest"))
        assertEquals(7, left(token))
        decks(token).filter { it.path("parent").isNull }.forEach { call("DELETE", "/api/decks/${it.path("id").asString()}", token) }
        assertEquals(0, left(token))
        import(token, packaged("latest"))
        assertEquals(204, call("DELETE", "/api/attempts", token).status)
        assertEquals(0, left(token))
        assertEquals(0, decks(token).size)
    }

    @Test
    fun `extreme numbers and long texts do not stop an import`() {
        val token = session()
        assertEquals(200, import(token, altered(packaged("legacy"), "update cards set due=9e18, ivl=9e18, factor=-5, reps=-3", "update revlog set ivl=-9223372036854775808")).status)
        assertEquals(8, cards(token).size)
        val long = import(session(), altered(packaged("legacy"), "update notes set flds=hex(zeroblob(200000)) where id=(select min(id) from notes)")).body
        assertEquals(listOf(5, 1), listOf(long.path("notes").asInt(), long.path("skipped").asInt()))
    }

    /** The same package after a change of its database. */
    private fun altered(file: ByteArray, vararg changes: String): ByteArray = repack(file) { name, body ->
        if (name != "collection.anki21") body else Files.createTempFile("ustami", ".db").let { path ->
            try {
                Files.write(path, body)
                DriverManager.getConnection("jdbc:sqlite:$path").use { db -> db.createStatement().use { statement -> changes.forEach(statement::execute) } }
                Files.readAllBytes(path)
            } finally { Files.delete(path) }
        }
    }
    private fun repack(file: ByteArray, change: (String, ByteArray) -> ByteArray?): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { target ->
            ZipInputStream(ByteArrayInputStream(file)).use { source ->
                generateSequence { source.nextEntry }.forEach { entry -> change(entry.name, source.readAllBytes())?.let { target.putNextEntry(ZipEntry(entry.name)); target.write(it); target.closeEntry() } }
            }
        }
    }.toByteArray()
}

class AnkiTemplateTests {
    private val json = ObjectMapper()
    private fun page(front: String, back: String = "{{FrontSide}}<hr>{{Back}}", vararg fields: String, cloze: Boolean = false, ordinal: Int = 0, css: String = "") =
        AnkiTemplate.page(json.valueToTree(mapOf("name" to "T", "type" to if (cloze) 1 else 0, "css" to css, "flds" to listOf("Front", "Back", "Extra: more").map { mapOf("name" to it) },
            "tmpls" to listOf(mapOf("name" to "Card 1", "ord" to 0, "qfmt" to front, "afmt" to back)))), fields.toList(), ordinal, listOf("a", "b"))

    @Test
    fun `conditions, filters and odd templates`() {
        assertEquals("<b>x</b>", page("{{#Front}}<b>{{ Front }}</b>{{/Front}}{{^Front}}none{{/Front}}", fields = arrayOf("x", "y")).question)
        assertEquals("none", page("{{#Front}}{{Front}}{{/Front}}{{^Front}}none{{/Front}}", fields = arrayOf("<br>", "y")).question)
        assertEquals("a &lt; b", page("{{text:Front}}", fields = arrayOf("<i>a &lt; b</i>", "y")).question)
        assertEquals("special", page("{{Extra: more}}", fields = arrayOf("x", "y", "special")).question)
        assertEquals("""<details class="hint"><summary>Back</summary>y</details>""", page("{{hint:Back}}", fields = arrayOf("x", "y")).question)
        assertEquals("かん", page("{{kana:Front}}", fields = arrayOf("漢[かん]", "y")).question)
        // A broken template and one that only a script fills still show the content.
        for (front in listOf("{{#Front}}{{Front}}", "<div id=\"x\"></div><script>fill()</script>", "{{Unknown}}")) assertEquals("x", page(front, fields = arrayOf("x", "y")).question, front)
        assertEquals("x<hr>y", page("{{Front}}", "<script>1</script>", "x", "y").answer)
        assertEquals("y", page("{{type:Back}}{{Front}}", "{{type:Back}}", "x", "y").answer)
    }

    @Test
    fun `clozes can be nested, shared and unfinished`() {
        fun question(text: String, ordinal: Int = 0) = page("{{cloze:Front}}", "{{cloze:Front}}", text, cloze = true, ordinal = ordinal).question.replace(Regex("</?span[^>]*>"), "|")
        assertEquals("|[...]|", question("{{c1::a {{c2::b}}}}"))
        assertEquals("|a |[...]||", question("{{c1::a {{c2::b}}}}", 1))
        assertEquals("|[...]| |[hint]|", question("{{c1::a}} {{c1,2::b::hint}}"))
        assertEquals("|[...]| {{c2::b", question("{{c1::a}} {{c2::b"))
        // The gap of this card was removed: the text is better than nothing.
        assertEquals("|a|", question("{{c1::a}}", 4))
        assertEquals("a, c", page("{{cloze:Front}}", "{{type:cloze:Front}}", "{{c1::a}} b {{c1::c}}", cloze = true).answer)
    }

    @Test
    fun `nothing is loaded from outside and nothing runs`() {
        val evil = """<img src=x onerror=alert(1)><img src="//evil.org/a.png"><img src="HTTPS://evil.org/a.png"><iframe src="https://evil.org"></iframe><a href="javascript:alert(1)">l</a>
            <svg onload=alert(1)><use href="https://evil.org"/></svg><p style="background:url(https://evil.org/x)">t</p><style>@import "https://evil.org/y"; p{color:red}</style>
            <meta http-equiv="refresh" content="0;url=https://evil.org"><form action="https://evil.org"><input></form><base href="https://evil.org">"""
        val page = page("{{Front}}", fields = arrayOf(evil, "y"), css = "@font-face{src:url('_font.ttf')} .card{background:url( \"https://evil.org/z\" )}</style><script>alert(1)</script>")
        for (unsafe in listOf("onerror", "onload", "iframe", "javascript", "<svg", "<meta", "<form", "<input", "<base", "evil.org")) assertFalse(unsafe in page.question, "$unsafe in ${page.question}")
        assertTrue("<img src=\"ustami-media://note/x\">" in page.question)
        assertFalse("evil.org/z" in page.css || "<" in page.css, page.css)
        assertTrue("url(\"ustami-media://note/_font.ttf\")" in page.css && "p{color:red}" in page.css)
        assertEquals(setOf("a b.png", "c.mp3", "_f.ttf", "d&e.png", "d&amp;e.png", "a%20b.png"),
            AnkiTemplate.references("""<img class=x src="a%20b.png">[sound:c.mp3] url('_f.ttf') <img src='d&amp;e.png'><img src="https://x.org/y.png">"""))
    }

    @Test
    fun `only the mentioned file gets another name`() {
        val text = "a.png <img src=\"a.png\"><img src='ba.png'><img src=\"%61.png\">[sound:a.png] url(a.png) <img src=\"https://x.org/a.png\"> a.png"
        assertEquals("a.png <img src=\"a-1f.png\"><img src='ba.png'><img src=\"a-1f.png\">[sound:a-1f.png] url(a-1f.png) <img src=\"https://x.org/a.png\"> a.png",
            AnkiTemplate.rename(text) { names -> "a-1f.png".takeIf { "a.png" in names } })
        // However the old name was written, the text then means exactly the new one and nothing breaks out of its place.
        for (new in listOf("a-1f.png", "a b-1f.png", "100%25-1f.png", "it's \"x\"(1)-1f.png", "d&amp;e+#?-1f.png", "a:b]-1f.png", "猫-1f.png", "none-1f")) {
            for (old in listOf("a%2Epng", "a&#46;png", "a.png", "a%20b.png", "100%.png", "d&amp;e.png", "a")) {
                for ((before, after) in listOf("<img src=\"" to "\">", "<img src='" to "'>", "<img src=" to ">", "url(" to ")", "[sound:" to "]")) {
                    val renamed = AnkiTemplate.rename(before + old + after) { new }
                    assertTrue(renamed.startsWith(before) && renamed.endsWith(after), renamed)
                    assertEquals(setOf(new), AnkiTemplate.files(renamed).keys, renamed)
                }
            }
        }
    }

    @Test
    fun `texts made to be slow are shown at once`() {
        val size = 300_000
        fun many(part: String) = part.repeat(size / part.length)
        val clock = ManagementFactory.getThreadMXBean()
        // The work itself is measured, because the computer may be busy with something else. The outer limit only ends an endless run.
        val spent = assertTimeoutPreemptively(Duration.ofMinutes(3), ThrowingSupplier {
            val start = clock.currentThreadCpuTime
            for (part in listOf("<img ", "[sound:", "url(", "a", "{{c1::", "<!--", "{{", "a[", "<div>")) {
                val text = many(part)
                AnkiTemplate.rename(text) { "x" }
                page("{{furigana:Front}}{{cloze:Front}}", fields = arrayOf(text, "y"))
                page(text, fields = arrayOf("x", "y"), css = text)
            }
            // Thousands of copies of a long field, and conditions inside each other.
            assertTrue(page(many("{{Front}}"), fields = arrayOf("x".repeat(100_000), "y")).question.length < 1_000_000)
            assertEquals("x", page(many("{{#Front}}"), fields = arrayOf("x", "y")).question)
            Duration.ofNanos(clock.currentThreadCpuTime - start)
        })
        assertTrue(spent < Duration.ofSeconds(20), "$spent")
    }

    @Test
    fun `a reset card begins anew and a lost beginning is estimated`() {
        val day = StudyDay.of("UTC", OffsetDateTime.parse("2026-12-20T12:00:00Z"))
        fun review(at: String, ease: Int, interval: Long, factor: Int, type: Int) = AnkiReview(Instant.parse(at), ease, interval, factor, 1000, type)
        val learnt = listOf(review("2026-12-01T10:00:00Z", 3, 5, 2500, 0), review("2026-12-06T10:00:00Z", 3, 20, 2500, 1))
        val reset = learnt + review("2026-12-07T10:00:00Z", 0, 0, 0, 4) + review("2026-12-08T10:00:00Z", 1, -60, 0, 0)
        assertEquals(listOf("new", "review", "new"), AnkiSchedule.history(reset, day).answers.map { it.state })
        assertEquals(0.212, AnkiSchedule.history(reset, day).memory!!.stability!!, 0.001)
        // Cramming does not count.
        assertEquals(2, AnkiSchedule.history(learnt + review("2026-12-08T10:00:00Z", 3, 20, 0, 3), day).answers.size)
        val late = AnkiSchedule.history(listOf(review("2026-12-06T10:00:00Z", 3, 20, 2500, 1)), day).memory!!
        assertEquals(20.0, late.stability!!, 0.001)
        // The same numbers as the conversion of Anki: a normal ease is of middle difficulty, a low one is hard.
        val difficulty = checkNotNull(late.difficulty)
        assertTrue(difficulty in 3.0..8.0 && Fsrs.estimate(20, 1300).difficulty!! > difficulty)
        assertTrue(abs(Fsrs.estimate(20, 600).difficulty!! - 5.5) < 0.001)
    }
}
