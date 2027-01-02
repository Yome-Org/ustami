package org.ustami

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Path
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

class AttemptTests : ApiTest() {
    @Autowired lateinit var catalog: Catalog
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var transcripts: Transcripts
    @Autowired lateinit var gateway: AiGateway
    @Autowired lateinit var archive: AudioArchive
    @Autowired lateinit var sessions: Sessions
    @Autowired lateinit var limiter: Limiter
    @Autowired lateinit var limits: LimitSettings
    @Autowired lateinit var profiles: Profiles
    @Autowired lateinit var progress: Progress

    @BeforeEach fun clean() = Provider.reset()

    @Test
    fun `only issued sessions are accepted and rotation keeps the learner`() {
        assertEquals("session_expired", call("GET", "/api/attempts", UUID.randomUUID().toString()).code)
        assertEquals(401, call("GET", "/api/attempts").status)
        val token = session()
        val attempt = id(start(token, "lesen"))
        assertEquals(0, db.sql("select count(*) from learner_session where token_hash=:token").param("token", token).query(Long::class.javaObjectType).single())
        assertEquals(404, call("GET", "/api/attempts/$attempt", session()).status)
        val fresh = call("POST", "/api/sessions/rotate", token).body.path("token").asString()
        assertEquals(401, call("GET", "/api/attempts/$attempt", token).status)
        assertEquals(200, call("GET", "/api/attempts/$attempt", fresh).status)
        assertEquals(200, call("DELETE", "/api/sessions/current", fresh).status)
        assertEquals(401, call("GET", "/api/attempts/$attempt", fresh).status)
    }

    @Test
    fun `timed block stays closed until begin and repeated submit gives one result`() {
        val token = session()
        val mock = start(token, "mock")
        val path = "/api/attempts/${id(mock)}/blocks"
        assertFalse(mock.path("block").path("ready").asBoolean())
        assertEquals(0, mock.path("block").path("parts").size())
        assertEquals("block_not_started", call("PUT", "$path/0", token, emptyMap<String, Any>()).code)
        val opened = call("POST", "$path/0/begin", token).body
        assertTrue(opened.path("deadline").asString().endsWith("Z"))
        assertEquals(opened.path("deadline"), call("POST", "$path/0/begin", token).body.path("deadline"))
        // The start screen says how long the mock takes and where it stopped.
        val blocks = call("GET", "/api/catalog").body.path("exams").first().path("modes").first { it.path("id").asString() == "mock" }.path("blocks")
        assertTrue(blocks.all { it.path("minutes").asInt() > 0 })
        val listed = call("GET", "/api/attempts", token).body.path("attempts").single()
        assertEquals(blocks.first().path("label"), listed.path("block"))
        assertEquals(opened.path("deadline"), listed.path("deadline"))
        assertFalse("explanation" in opened.toString() || "\"answer\"" in opened.toString() || "{{" in opened.toString())
        assertTrue("[1] ____" in opened.toString())

        val task = tasks(id(mock)).getValue("lesen-1")
        val key = catalog.exam("telc-b1").tasks.getValue("lesen-1").first { it.id == task }.items[0].answer
        val hearing = call("PUT", "$path/0", token, mapOf("answers" to mapOf("lesen-1-1" to key))).body
        // The mock goes on, so the texts of its finished block stay closed.
        assertTrue(hearing.path("result").isNull)
        assertEquals(0, hearing.path("block").path("parts").size())
        assertEquals(3, hearing.path("block").path("audio").size())
        assertTrue(hearing.path("deadline").isNull)
        assertTrue(hearing.path("block").path("audio_once").asBoolean())
        call("POST", "$path/1/begin", token)
        call("PUT", "$path/1", token, emptyMap<String, Any>())
        call("POST", "$path/2/begin", token)
        // The pass mark and the names of the blocks come from the snapshot: a catalog that changes after the start does not move them.
        val saved = db.sql("select content_hash from attempt where id=:id").param("id", UUID.fromString(id(mock))).query(String::class.java).single()
        db.sql("insert into content_snapshot select 'edited-rules', jsonb_set(replace(body::text, '\"passPercent\": 60', '\"passPercent\": 50')::jsonb, '{2,label}', '\"Brief\"') from content_snapshot where hash=:hash")
            .param("hash", saved).update()
        db.sql("update attempt set content_hash='edited-rules' where id=:id").param("id", UUID.fromString(id(mock))).update()
        assertEquals("Brief", call("GET", "/api/attempts/${id(mock)}", token).body.path("block").path("label").asString())
        assertEquals("Brief", call("GET", "/api/attempts", token).body.path("attempts").single().path("block").asString())
        val results = List(4) { CompletableFuture.supplyAsync { call("PUT", "$path/2", token, mapOf("writing" to "Liebe Nora, danke.")) } }.map { it.join() }
        assertEquals(1, results.map { it.body.path("result") }.toSet().size)
        val result = results[0].body.path("result")
        assertEquals(1, result.path("sections").values().first().path("score").asInt())
        assertEquals(5.0, result.path("sections").values().first().path("points").asDouble())
        // The texts of Lesen and Sprachbausteine come with the result, and Hören gets its recordings with what was said in them.
        val sections = result.path("sections").values().toList()
        assertEquals(opened.path("block").path("parts").values().map { it.path("passage").asString() } + List(3) { null },
            sections.map { it.path("passage").asString(null) })
        assertEquals(List(5) { null } + hearing.path("block").path("audio").values().map { it.asString() }, sections.map { it.path("recording").asString(null) })
        assertFalse("transcript" in hearing.toString())
        assertTrue(sections.take(5).none { it.has("transcript") })
        val heard = sections.takeLast(3).map { it.path("transcript").values().toList() }
        // The narrator numbers separate texts. Ten statements about one conversation share its transcript.
        assertEquals(listOf((41..45).toList(), listOf(null), (56..60).toList()), heard.map { texts -> texts.map { it.path("number").takeIf { n -> n.isNumber }?.asInt() } })
        val spoken = heard.flatten().map { it.path("text").asString() }
        assertTrue(spoken.all { it.isNotBlank() } && spoken.none { "Sprecher:" in it })
        assertTrue(sections.takeLast(3).all { "CC BY" in it.path("credit").asString() })
        // One right answer of the 180 key-scored points leaves the pass mark of the snapshot, 50 % of 225, out of reach even with Schreiben.
        val written = result.path("written")
        assertEquals(listOf("Lesen", "Sprachbausteine", "Hören"), written.path("subtests").values().map { it.path("label").asString() })
        assertEquals(listOf(5.0, 180.0, 45.0, 112.5, 107.5),
            listOf("points", "max_points", "writing_max_points", "pass_points", "writing_needed").map { written.path(it).asDouble() })
        assertEquals("Liebe Nora, danke.", results[0].body.path("writing").path("letter").asString())

        // The mock has already opened its interview, so practice plays another one.
        val practice = start(token, "hoeren")
        val block = practice.path("block")
        assertEquals(3, block.path("audio").size())
        assertFalse(block.path("audio_once").asBoolean())
        val part = block.path("parts").get(1)
        assertEquals(10, part.path("items").size())
        assertFalse(part.path("audio") in hearing.path("block").path("audio").values())
        val credit = part.path("credit").asString()
        assertTrue("CC BY" in credit)
        // Clients released before the credit field show it from the instruction.
        assertTrue(part.path("instruction").asString().endsWith("\n\n$credit"))

    }

    /** Hands in the only block with the given number of right answers in every part, or with none at all. */
    private fun handIn(token: String, attempt: JsonNode, right: Map<String, Int>, step: Int = 0) {
        val parts = json.readTree(db.sql("select body::text from content_snapshot join attempt on content_hash=hash where id=:id")
            .param("id", UUID.fromString(id(attempt))).query(String::class.java).single()).path(step).path("parts").values()
        val answers = parts.flatMap { part -> right[part.path("id").asString()]?.let { count ->
            part.path("items").values().mapIndexed { index, item -> item.path("answer").asInt().let { id(item) to if (index < count) it else (it + 1) % 2 } }
        }.orEmpty() }.toMap()
        call("PUT", "/api/attempts/${id(attempt)}/blocks/$step", token, mapOf("answers" to answers)).also { assertEquals(200, it.status, "$it") }
    }

    @Test
    fun `a single part is practised on its own and fills its bar`() {
        val exam = call("GET", "/api/catalog").body.path("exams").path(0)
        val offered = exam.path("modes").values().associate { mode -> id(mode) to mode.path("parts").values().map { id(it) } }
        assertEquals(listOf("hoeren-1", "hoeren-2", "hoeren-3"), offered["hoeren"])
        val token = session()
        // A part that is not in the exam stays out, although it has tasks.
        assertEquals("unknown_mode", call("POST", "/api/attempts?mode=hoeren-2-plus&id=${UUID.randomUUID()}", token).code)

        fun progress() = call("GET", "/api/attempts", token).body.path("progress").single()
        fun part(name: String) = progress().path("sections").values().flatMap { it.path("parts").values() }.single { id(it) == name }
        assertTrue(part("lesen-1").path("percent").isNull)
        val single = start(token, "lesen-1")
        assertEquals("Lesen 1" to 1, single.path("label").asString() to single.path("block").path("parts").size())
        handIn(token, single, mapOf("lesen-1" to 4))
        assertEquals(listOf("80", "true", "1"), listOf("percent", "estimate", "results").map { name -> part("lesen-1").path(name).let { if (it.isArray) "${it.size()}" else it.asString() } })

        // Two of the three parts are skipped in practice, which says nothing about them.
        handIn(token, start(token, "lesen"), mapOf("lesen-1" to 2))
        assertEquals(60, part("lesen-1").path("percent").asInt())
        assertTrue(part("lesen-2").path("percent").isNull && progress().path("sections").path(0).path("percent").isNull)

        // In a mock the same is a real zero. It finishes the measurement and counts twice: 4, 2 and twice 5 of 20.
        val mock = start(token, "mock")
        for ((step, right) in listOf(mapOf("lesen-1" to 5, "lesen-2" to 5), emptyMap()).withIndex()) {
            call("POST", "/api/attempts/${id(mock)}/blocks/$step/begin", token)
            handIn(token, mock, right, step)
        }
        call("POST", "/api/attempts/${id(mock)}/blocks/2/begin", token)
        assertTrue(progress().path("points").isNull)
        handIn(token, mock, emptyMap(), 2)
        assertEquals(listOf(80, 100, 0), progress().path("sections").path(0).path("parts").values().map { it.path("percent").asInt() })
        assertEquals(listOf(id(mock), "true"), part("lesen-1").path("results").path(0).let { listOf(it.path("attempt").asString(), it.path("mock").asString()) })
        val points = progress().path("points")
        assertEquals(listOf(45, 180, 135, 90), listOf("points", "max_points", "pass_points", "writing_needed").map { points.path(it).asInt() })

        // A familiar task says more about memory, and a deleted attempt leaves no trace.
        db.sql("update attempt_task set repeated=true where attempt_id=:id").param("id", UUID.fromString(id(mock))).update()
        assertEquals(60, part("lesen-1").path("percent").asInt())
        call("DELETE", "/api/attempts/${id(single)}", token)
        assertEquals(40, part("lesen-1").path("percent").asInt())
    }

    @Test
    fun `graded letters fill the bar of Schreiben and the readiness`() {
        val token = session()
        fun progress() = call("GET", "/api/attempts", token, language = "de").body.path("progress").single()
        assertEquals(listOf("0", "9", "155"), listOf("measured", "parts", "full_points").map { progress().path("readiness").path(it).asString() })
        val first = letter(token)
        assertTrue(progress().path("writing").path("percent").isNull)
        // The fake model quotes no task point, so they stay unconfirmed, and the letter has no closing, so an A for style becomes B: D, B and B make 18 of 45.
        val score = review(token, id(first)).body.path("score")
        assertEquals(listOf("18", "45"), listOf("points", "max_points").map { score.path(it).asString() })
        val bar = progress().path("writing")
        assertEquals(listOf("schreiben", "40", "true"), listOf("id", "percent", "estimate").map { bar.path(it).asString() })
        assertEquals(listOf("Inhaltspunkte" to 0, "Stil und Zusammenhang" to 60, "Grammatik und Rechtschreibung" to 60), bar.path("parts").values().map { it.path("label").asString() to it.path("percent").asInt() })
        assertEquals(1, progress().path("readiness").path("measured").asInt())
        // A second letter on the same task has seen the feedback, and feedback from before the grades has no points.
        db.sql("update attempt_task set repeated=true where attempt_id=:id").param("id", UUID.fromString(id(first))).update()
        assertTrue(progress().path("writing").path("percent").isNull)

        // A whole mock with everything right, its letter included, is ready only after the feedback.
        val mock = start(token, "mock")
        for (step in 0..1) {
            call("POST", "/api/attempts/${id(mock)}/blocks/$step/begin", token)
            val blocks = db.sql("select body::text from content_snapshot join attempt on hash=content_hash where id=:id").param("id", UUID.fromString(id(mock))).query(String::class.java).single()
            val answers = json.readTree(blocks).path(step).path("parts").values().flatMap { it.path("items").values() }.associate { it.path("id").asString() to it.path("answer").asInt() }
            assertEquals(200, call("PUT", "/api/attempts/${id(mock)}/blocks/$step", token, mapOf("answers" to answers)).status)
        }
        call("POST", "/api/attempts/${id(mock)}/blocks/2/begin", token)
        assertEquals(200, call("PUT", "/api/attempts/${id(mock)}/blocks/2", token, mapOf("writing" to "Hallo, ich komme später, weil ich muss arbeiten.")).status)
        assertEquals(8, progress().path("readiness").path("measured").asInt())
        fun ready() = progress().path("readiness").let { ready -> listOf("percent", "points", "key_points", "writing_points", "missing").map { ready.path(it).asString("") } }
        // With Schreiben measured by another letter, all 180 points of the key do not replace the feedback on the letter of the mock.
        review(token, id(letter(token)))
        assertEquals(listOf("95", "198", "180", "18", "feedback"), ready())
        review(token, id(mock))
        assertEquals(listOf("100", "198", "180", "18", ""), ready())
        db.sql("update attempt_task set opened_at=now()-interval '7 weeks' where attempt_id=:id and block=0").param("id", UUID.fromString(id(mock))).update()
        assertEquals(listOf("95", "old"), ready().let { listOf(it.first(), it.last()) })
    }

    @Test
    fun `attempt keeps the task it was started with`() {
        val token = session()
        val attempt = start(token, "lesen")
        val saved = db.sql("select content_hash from attempt where id=:id").param("id", UUID.fromString(id(attempt))).query(String::class.java).single()
        db.sql("insert into content_snapshot select 'edited', replace(body::text, 'Überschrift', 'Titelzeile')::jsonb from content_snapshot where hash=:hash").param("hash", saved).update()
        db.sql("update attempt set content_hash='edited' where id=:id").param("id", UUID.fromString(id(attempt))).update()
        assertTrue("Titelzeile" in call("GET", "/api/attempts/${id(attempt)}", token).body.toString())
        assertFalse("Titelzeile" in start(token, "lesen").toString())
    }

    @Test
    fun `history names the section that its deadline belongs to while a block is submitted`() {
        val token = session()
        val mock = start(token, "mock")
        call("POST", "/api/attempts/${id(mock)}/blocks/0/begin", token)
        val labels = json.readTree(db.sql("select body::text from content_snapshot join attempt on content_hash=hash where id=:id")
            .param("id", UUID.fromString(id(mock))).query(String::class.java).single()).values().map { it.path("label").asString() }
        // The lock holds the history where it reads the snapshots, and the attempt moves on meanwhile.
        val listed = postgres.createConnection("").use { holder ->
            holder.autoCommit = false
            holder.createStatement().use { it.execute("lock table content_snapshot in access exclusive mode") }
            val history = CompletableFuture.supplyAsync { call("GET", "/api/attempts", token).body }
            val waiting = (1..500).any {
                (db.sql("select count(*) from pg_locks where relation='content_snapshot'::regclass and not granted").query(Long::class.javaObjectType).single() > 0)
                    .also { if (!it) Thread.sleep(10) }
            }
            assertTrue(waiting, "The history did not read the snapshots")
            db.sql("update attempt set step=1, deadline=null where id=:id").param("id", UUID.fromString(id(mock))).update()
            holder.commit()
            history.join().path("attempts").single()
        }
        val section = labels.indexOf(listed.path("block").asString())
        assertTrue(section in 0..1)
        assertEquals(section == 1, listed.path("deadline").isNull, "$listed")
    }

    @Test
    fun `result returns the reading texts of its own snapshot`() {
        val token = session()
        val attempt = start(token, "lesen")
        val path = "/api/attempts/${id(attempt)}"
        assertTrue(attempt.path("result").isNull)
        call("PUT", "$path/blocks/0", token, emptyMap<String, Any>())
        fun sections() = call("GET", path, token).body.path("result").path("sections").values().toList()
        fun attach(hash: String?) = db.sql("update attempt set content_hash=:hash where id=:id").param("hash", hash).param("id", UUID.fromString(id(attempt))).update()
        assertEquals(attempt.path("block").path("parts").values().map { it.path("passage").asString() }, sections().map { it.path("passage").asString() })

        // The text and its source follow the snapshot, not the catalog, and the saved result does not hold them.
        db.sql("""insert into content_snapshot select 'edited-text', jsonb_set(jsonb_set(body, '{0,parts,0,passage}', '"Eigener {{1}} Text"'),
            '{0,parts,0,credit}', '"Example archive, CC BY 4.0"') from content_snapshot where hash=(select content_hash from attempt where id=:id)""")
            .param("id", UUID.fromString(id(attempt))).update()
        attach("edited-text")
        assertEquals("Eigener [1] ____ Text", sections()[0].path("passage").asString())
        assertEquals("Example archive, CC BY 4.0", sections()[0].path("credit").asString())
        assertFalse(sections()[1].has("credit"))

        // Attempts from before the snapshots keep their result without texts.
        attach(null)
        assertEquals(3, sections().size)
        assertTrue(sections().none { it.has("passage") || it.has("credit") || it.has("recording") })
    }

    private fun tasks(attempt: String) = db.sql("select type, task from attempt_task where attempt_id=:id").param("id", UUID.fromString(attempt))
        .query { row, _ -> row.getString("type") to row.getString("task") }.list().toMap()

    @Test
    fun `practice and mocks share seen tasks and an unopened block spends nothing`() {
        val token = session()
        val types = listOf("lesen-1", "lesen-2", "lesen-3")
        val practice = tasks(id(start(token, "lesen")))
        // A mock that was never opened uses up no tasks, but the next one gets different tasks.
        val abandoned = tasks(id(start(token, "mock")))
        val mock = start(token, "mock")
        val opened = call("POST", "/api/attempts/${id(mock)}/blocks/0/begin", token).body
        assertEquals(0, opened.path("block").path("repeated").size())
        for (type in types) assertEquals(3, setOf(practice[type], abandoned[type], tasks(id(mock))[type]).size)

        // The pool grows with the catalog. Practice shows new tasks until it reaches the reserve for the mock.
        val pool = catalog.exam("telc-b1").tasks
        val later = List(types.maxOf { pool.getValue(it).size } - 1) { start(token, "lesen") }
        for (type in types) {
            val fresh = pool.getValue(type).size.let { it - minOf(3, it / 10) }
            val order = listOf(practice[type], tasks(id(mock))[type]) + later.map { tasks(id(it))[type] }
            assertEquals(fresh, order.take(fresh).toSet().size)
            assertTrue(order[fresh] in order.take(fresh))
        }
        assertEquals(listOf("Lesen 1", "Lesen 2", "Lesen 3"), later.last().path("block").path("repeated").values().map { it.asString() })

        // The learner has opened every interview in the pool, so the next mock honestly warns about a repeat.
        // Attempts are copied in the database: one learner may not send that many requests per hour.
        val heard = UUID.fromString(id(later.last()))
        for (task in pool.getValue("hoeren-2")) {
            val copy = db.sql("""insert into attempt select (jsonb_populate_record(a, jsonb_build_object('id', gen_random_uuid()))).*
                from attempt a where id=:id returning id""").param("id", heard).query(UUID::class.java).single()
            db.sql("insert into attempt_task(attempt_id, block, type, task, opened_at) values (:id, 0, 'hoeren-2', :task, now())")
                .param("id", copy).param("task", task.id).update()
        }
        call("PUT", "/api/attempts/${id(mock)}/blocks/0", token, emptyMap<String, Any>())
        val mockPath = "/api/attempts/${id(mock)}"
        assertEquals("Hören 2", call("GET", mockPath, token).body.path("block").path("repeated").values().single().asString())
        assertEquals("Hören 2", call("POST", "$mockPath/blocks/1/begin", token).body.path("block").path("repeated").values().single().asString())
        assertEquals(listOf("Hören 2"), start(token, "mock").let { next ->
            call("POST", "/api/attempts/${id(next)}/blocks/0/begin", token)
            call("PUT", "/api/attempts/${id(next)}/blocks/0", token, emptyMap<String, Any>()).body.path("block").path("repeated").values().map { it.asString() }
        })
    }

    @Test
    fun `a large pool avoids shared topics and keeps new tasks for the mock`() {
        val item = Item(prompt = "?", options = listOf("a", "b"), answer = 0, explanation = "a")
        fun type(id: String, topics: (Int) -> List<String>) = id to List(20) { Task("$id-$it", 1, "draft", topics(it), items = listOf(item)) }
        val types = listOf(PartType("x", "X"), PartType("y", "Y"))
        val info = ExamInfo("pool-test", "Pool", "B1", "de", "en", null, types, listOf(MockBlock("XY", 10, listOf("x", "y"))),
            listOf(Section("x", "X", listOf("x"))), emptyList())
        val exam = Exam(info, mapOf(type("x") { listOf("work") }, type("y") { if (it == 7) listOf("home") else listOf("work") }), emptyList(), emptyList(), java.io.File("."))
        val pool = Pool(db)
        val store = Attempts(db, json, AudioArchive(db, catalog, tx), SkillLevels(db))
        val learner = UUID.randomUUID()
        val seen = List(25) {
            val material = pool.section(exam, learner, info.sections[0])
            store.create(UUID.randomUUID(), learner, "pool-test", "x", material, null, null, null)
            material.picks.single()
        }
        assertEquals(18, seen.map { it.task }.toSet().size)
        assertEquals(18, seen.indexOfFirst { it.repeated })
        val mock = pool.mock(exam, learner)
        assertTrue(mock.picks.none { it.repeated } && mock.picks[0].task !in seen.map { it.task })
        assertEquals("y-7", mock.picks[1].task)

        // The topic of the previous letter is left out, but the reserve is still a tenth of the whole pool.
        val writing = Exam(info, emptyMap(), List(20) { WritingTask("w-$it", 1, "Schreib.", listOf("Danke"), "informal") }, emptyList(), java.io.File("."))
        var previous: UUID? = null
        val topics = List(25) {
            val material = pool.letter(writing, learner, previous)
            previous = UUID.randomUUID().also { id -> store.create(id, learner, "pool-test", "schreiben", material, null, null, null); store.opened(id, 0) }
            material.picks.single().task
        }
        assertEquals(18, topics.toSet().size)
        topics.zipWithNext { a, b -> assertNotEquals(a, b) }
    }

    @Test
    fun `listening keeps its recording across a deployment including legacy attempts`(@TempDir folder: Path) {
        val token = session()
        val original = start(token, "hoeren")
        val legacy = start(token, "hoeren")
        val exam = catalog.exam("telc-b1")
        val originalUrl = original.path("block").path("audio").get(0).asString()
        val originalFile = exam.tasks.getValue("hoeren-1").map { exam.audio.resolve(it.audio!!) }.single { sha256(it.readBytes()) in originalUrl }
        val trackName = originalFile.name
        val originalBytes = originalFile.readBytes()
        assertEquals("/api/audio/${sha256(originalBytes)}.m4a", originalUrl)

        val legacyId = UUID.fromString(id(legacy))
        val snapshot = db.sql("select content_hash from attempt where id=:id").param("id", legacyId).query(String::class.java).single()
        db.sql("""insert into content_snapshot select 'legacy-audio-test', replace(body::text, '"audioHash"', '"unusedHash"')::jsonb
            from content_snapshot where hash=:hash""").param("hash", snapshot).update()
        db.sql("update attempt set content_hash='legacy-audio-test' where id=:id").param("id", legacyId).update()

        val examCopy = folder.resolve("telc-b1").toFile()
        exam.audio.parentFile.copyRecursively(examCopy)
        val replacement = exam.audio.resolve("check.m4a").readBytes()
        exam.tasks.getValue("hoeren-1").forEach { examCopy.resolve("audio/${it.audio}").writeBytes(replacement) }
        // The new edition of the first recording says the same, the second one was replaced by other words. The texts are fixed, so real recipes may change.
        val conversationHash = original.path("block").path("audio").get(1).asString().substringAfterLast('/').removeSuffix(".m4a")
        val conversation = archive.name("telc-b1", conversationHash)!!
        examCopy.resolve("audio/$conversation").writeBytes(replacement)
        fun recipe(track: String, texts: List<String>, earlier: List<String>) = examCopy.resolve("audio/${track.replace(".m4a", ".cut.json")}")
            .writeText(json.writeValueAsString(mapOf("texts" to texts.map { mapOf("transcript" to it) }, "earlier_recordings" to earlier)))
        recipe(trackName, List(5) { "Text $it." }, listOf(sha256(originalBytes)))
        recipe(conversation, listOf("Andere Worte."), emptyList())
        val nextCatalog = Catalog(json, folder.toString(), false)
        val nextExam = nextCatalog.exam("telc-b1")
        val nextArchive = AudioArchive(db, nextCatalog, tx)
        val copy = nextArchive.file(sha256(originalBytes))
        assertEquals(copy, nextArchive.file(sha256(originalBytes)))
        copy.parent.toFile().deleteRecursively()
        assertContentEquals(originalBytes, nextArchive.file(sha256(originalBytes)).toFile().readBytes())
        nextArchive.destroy()
        assertFalse(copy.parent.toFile().exists())
        val learner = db.sql("select learner from attempt where id=:id").param("id", legacyId).query(UUID::class.java).single()
        val nextId = UUID.randomUUID()
        Attempts(db, json, nextArchive, SkillLevels(db)).create(nextId, learner, "telc-b1", "hoeren",
            Pool(db).section(nextExam, learner, nextExam.info.sections.first { it.id == "hoeren" }), null, null, null)
        val newUrl = call("GET", "/api/attempts/$nextId", token).body.path("block").path("audio").get(0).asString()
        assertNotEquals(originalUrl, newUrl)

        val http = HttpClient.newHttpClient()
        fun bytes(url: String): ByteArray {
            val response = http.send(HttpRequest.newBuilder(URI("http://127.0.0.1:$port$url")).build(), HttpResponse.BodyHandlers.ofByteArray())
            assertEquals(200, response.statusCode())
            return response.body()
        }
        for (attempt in listOf(original, legacy)) {
            val url = attempt.path("block").path("audio").get(0).asString()
            val resumed = call("GET", "/api/attempts/${id(attempt)}", token).body.path("block")
            assertEquals(url, resumed.path("audio").get(0).asString())
            assertEquals(url, resumed.path("parts").get(0).path("audio").asString())
        }
        assertContentEquals(originalBytes, bytes(originalUrl))
        assertContentEquals(originalBytes, bytes("/api/audio/telc-b1/$trackName"))
        assertContentEquals(replacement, bytes(newUrl))
        val range = HttpRequest.newBuilder(URI("http://127.0.0.1:$port$originalUrl")).header("Range", "bytes=0-31").build()
        val partial = http.send(range, HttpResponse.BodyHandlers.ofByteArray())
        assertEquals(206, partial.statusCode())
        assertContentEquals(originalBytes.copyOf(32), partial.body())

        // The result keeps the recordings the learner heard. A transcript stays only with the same words.
        assertEquals(200, call("PUT", "/api/attempts/${id(original)}/blocks/0", token, emptyMap<String, Any>()).status)
        val levels = SkillLevels(db)
        val updated = AttemptController(db, json, nextCatalog, sessions, Attempts(db, json, nextArchive, levels), Pool(db), Training(db, json, levels), levels, progress, limiter, limits, nextArchive, transcripts, profiles)
        val sections = json.valueToTree<JsonNode>(updated.get(UUID.fromString(id(original)), "Bearer $token", Locale.ENGLISH)).path("result").path("sections").values().toList()
        assertEquals(original.path("block").path("audio").values().map { it.asString() }, sections.map { it.path("recording").asString() })
        assertEquals(List(5) { 41 + it to "Text $it." }, sections[0].path("transcript").values().map { it.path("number").asInt() to it.path("text").asString() })
        assertFalse(sections[1].has("transcript"))
    }

    @Test
    fun `letters continue without a limit and never repeat the previous topic`() {
        val token = session()
        var parent: String? = null
        val topics = mutableListOf<String>()
        repeat(13) {
            val letter = letter(token, parent)
            parent = id(letter)
            topics += db.sql("select task from attempt_task where attempt_id=:id").param("id", UUID.fromString(parent)).query(String::class.java).single()
        }
        assertEquals(10, topics.take(10).toSet().size)
        topics.zipWithNext { a, b -> assertNotEquals(a, b) }
        assertEquals(13, call("GET", "/api/attempts", token).body.path("attempts").size())
    }

    @Test
    fun `review selects a drill and the next letter checks the same skill`() {
        val token = session()
        val first = id(letter(token))
        val review = review(token, first).body
        assertEquals("verb_order", review.path("errors").values().first().path("skill").asString())
        assertTrue(review.path("focus").isNull)
        val drill = start(token, "drill", "&parent=$first")
        assertEquals("Word order", drill.path("label").asString())
        call("PUT", "/api/attempts/${id(drill)}/blocks/0", token, emptyMap<String, Any>())

        val second = id(letter(token, first))
        assertEquals("repeated", review(token, second).body.path("focus").path("status").asString())
        val third = id(letter(token, second, "Hallo, ich komme, weil ich Zeit habe."))
        Provider.reply = { Provider.answer(mapOf("summary" to "Good.", "points" to List(4) { mapOf("covered" to true, "quote" to null) }, "errors" to emptyList<Any>(),
            "focus" to mapOf("status" to "correct", "quote" to "weil ich Zeit habe", "comment" to "Correct."))) }
        assertEquals("correct", review(token, third).body.path("focus").path("status").asString())
        val skill = call("GET", "/api/attempts", token).body.path("skills").values().first()
        assertEquals("correct", skill.path("last_check").asString())
        assertEquals(2, skill.path("letters").asInt())
        // The same skill in letters for another exam says nothing about this one.
        val learner = db.sql("select learner from attempt where id=:id").param("id", UUID.fromString(first)).query(UUID::class.java).single()
        val attempts = Attempts(db, json, archive, SkillLevels(db))
        db.sql("update attempt set exam='telc-b2' where id=:id").param("id", UUID.fromString(first)).update()
        assertEquals(mapOf("verb_order" to 1), attempts.recentErrors(learner, "telc-b1", UUID.fromString(third)))
        assertEquals(mapOf("verb_order" to 1), attempts.recentErrors(learner, "telc-b2", UUID.fromString(third)))
        val row = db.sql("select practiced_at is not null and retested_at is not null from attempt where id=:id").param("id", UUID.fromString(first)).query(Boolean::class.javaObjectType).single()
        assertTrue(row)
    }

    @Test
    fun `released apps get the history of one exam and no exam pushes out another`(@TempDir folder: Path) {
        val token = session()
        val first = id(letter(token))
        review(token, first)
        db.sql("""insert into attempt(id,learner,exam,mode,content_hash,answers,result,review,started_at,submitted_at)
            select gen_random_uuid(),learner,'telc-b2',mode,content_hash,answers,result,review,started_at + n * interval '1 second',submitted_at + n * interval '1 second'
            from attempt, generate_series(1,201) n where id=:id""").param("id", UUID.fromString(first)).update()
        for (exam in listOf("telc-b1", "telc-b2")) folder.resolve(exam).toFile().apply { mkdir() }.resolve("exam.json").writeText(
            """{"id":"$exam","title":"$exam","level":"B1","language":"de","explanation_language":"en","parts":[],"mock":[],"sections":[],
                "skills":[{"id":"verb_order","label":"Word order","hint":""}]}""")
        val levels = SkillLevels(db)
        val twoExams = AttemptController(db, json, Catalog(json, folder.toString(), false), sessions, Attempts(db, json, archive, levels), Pool(db), Training(db, json, levels), levels, progress, limiter, limits, archive, transcripts, profiles)
        fun history(all: Boolean) = json.valueToTree<JsonNode>(twoExams.history("Bearer $token", all, Locale.ENGLISH))
        fun JsonNode.exams(list: String) = path(list).values().map { it.path("exam").asString() }

        assertEquals(listOf("telc-b1"), history(false).exams("attempts"))
        assertEquals(listOf("telc-b1"), history(false).exams("skills"))
        assertEquals(List(200) { "telc-b2" } + "telc-b1", history(true).exams("attempts"))
        assertEquals(listOf("telc-b1", "telc-b2"), history(true).exams("skills"))
        assertEquals(listOf("telc-b1"), history(false).exams("mistakes"))
        assertEquals(listOf("telc-b1", "telc-b2"), history(true).exams("mistakes"))
        assertEquals(1, call("GET", "/api/attempts", token).body.path("attempts").size())
        assertEquals(201, call("GET", "/api/attempts?all_exams=true", token).body.path("attempts").size())
    }

    @Test
    fun `only an opted-in attempt from the current visit can be discarded`() {
        val token = session()
        val otherDevice = sessions.issue(sessions.learner("Bearer $token"))
        val fresh = id(start(token, "lesen", "&discardable=true"))
        val legacy = id(start(token, "lesen"))
        val reopened = id(start(token, "lesen", "&discardable=true"))
        val resumed = id(start(token, "lesen", "&discardable=true"))

        assertEquals(204, call("DELETE", "/api/attempts/$fresh/untouched", session()).status)
        assertTrue(tasks(fresh).isNotEmpty())
        assertEquals(204, call("DELETE", "/api/attempts/$fresh/untouched", token).status)
        assertEquals(204, call("DELETE", "/api/attempts/$fresh/untouched", token).status)
        assertTrue(tasks(fresh).isEmpty())
        assertEquals(404, call("GET", "/api/attempts/$fresh", token).status)

        assertEquals(200, call("GET", "/api/attempts/$reopened", otherDevice).status)
        assertEquals(200, call("POST", "/api/attempts?mode=lesen&id=$resumed&discardable=true", otherDevice).status)
        for (id in listOf(legacy, reopened, resumed)) {
            assertEquals("attempt_not_untouched", call("DELETE", "/api/attempts/$id/untouched", token).code)
            assertEquals(200, call("GET", "/api/attempts/$id", otherDevice).status)
        }
        assertEquals(204, call("DELETE", "/api/attempts/$reopened", token).status)
    }

    @Test
    fun `automatic discard preserves a running timer and an accepted block`() {
        val token = session()
        val otherDevice = sessions.issue(sessions.learner("Bearer $token"))
        val mock = id(start(token, "mock", "&discardable=true"))
        val path = "/api/attempts/$mock"
        // Go straight to the block endpoints to verify the server's progress check independently of reopening.
        assertEquals(200, call("POST", "$path/blocks/0/begin", otherDevice).status)
        assertEquals(409, call("DELETE", "$path/untouched", token).status)
        assertEquals(200, call("PUT", "$path/blocks/0", otherDevice, mapOf("answers" to mapOf("lesen-1-1" to 0))).status)
        assertEquals(409, call("DELETE", "$path/untouched", token).status)
        val retained = call("GET", path, otherDevice)
        assertEquals(200, retained.status)
        assertEquals(1, retained.body.path("step").asInt())
        assertEquals(0, db.sql("select answers#>>'{0,answers,lesen-1-1}' from attempt where id=:id")
            .param("id", UUID.fromString(mock)).query(Int::class.javaObjectType).single())

        val section = id(start(token, "lesen", "&discardable=true"))
        val finished = call("PUT", "/api/attempts/$section/blocks/0", otherDevice, emptyMap<String, Any>())
        assertEquals(200, finished.status)
        assertEquals(409, call("DELETE", "/api/attempts/$section/untouched", token).status)
        assertEquals(finished.body.path("result"), call("GET", "/api/attempts/$section", token).body.path("result"))
    }

    @Test
    fun `learner deletes an attempt or the whole history while paid records stay`() {
        val token = session()
        val first = id(letter(token))
        review(token, first)
        val drill = id(start(token, "drill", "&parent=$first"))
        val second = id(letter(token))
        transcripts.keep("ocr:$first:photo", "Liebe Nora") { true }
        val learner = db.sql("select learner from attempt where id='$first'").query(UUID::class.java).single()
        fun count(sql: String) = db.sql(sql.replace(":learner", "'$learner'")).query(Long::class.javaObjectType).single()
        val spent = count("select sum(spent_micros) from ai_budget")

        assertEquals(401, call("DELETE", "/api/attempts/$first").status)
        assertEquals(204, call("DELETE", "/api/attempts/$first", session()).status)
        assertEquals(200, call("GET", "/api/attempts/$first", token).status)
        assertEquals(204, call("DELETE", "/api/attempts/$first", token).status)
        assertEquals(204, call("DELETE", "/api/attempts/$first", token).status)
        assertEquals(404, call("GET", "/api/attempts/$first", token).status)
        assertEquals(null, transcripts.find("ocr:$first:photo"))
        assertTrue(call("GET", "/api/attempts/$drill", token).body.path("parent").isNull)
        val history = call("GET", "/api/attempts", token).body
        assertEquals(setOf(drill, second), history.path("attempts").values().map { it.path("id").asString() }.toSet())
        assertEquals(0, history.path("skills").size())
        assertEquals(1, count("select count(*) from ai_call where attempt_id is null and learner=:learner"))
        assertEquals(spent, count("select sum(spent_micros) from ai_budget"))

        assertEquals(204, call("DELETE", "/api/attempts", token).status)
        assertEquals(0, call("GET", "/api/attempts", token).body.path("attempts").size())
        assertEquals(0, count("select count(*) from attempt_task where attempt_id in ('$drill','$second')"))
        assertEquals(spent, count("select sum(spent_micros) from ai_budget"))
        // Today's call still counts towards the daily limit, the next day it no longer names the learner.
        assertEquals(1, count("select count(*) from ai_call where learner=:learner"))
        gateway.forgetDeletedLearners()
        assertEquals(1, count("select count(*) from ai_call where learner=:learner"))
        db.sql("update ai_call set day=day-1 where learner='$learner'").update()
        gateway.forgetDeletedLearners()
        assertEquals(0, count("select count(*) from ai_call where learner=:learner"))
        assertEquals("lesen", start(token, "lesen").path("mode").asString())
    }

    @Test
    fun `labels, explanations and reviews follow the language of the app`() {
        val token = session()
        val russian = catalog.exam("telc-b1", Locale.of("ru"))
        val english = catalog.exam("telc-b1")
        val label = russian.skill("cases")!!.label
        assertNotEquals(english.skill("cases")!!.label, label)
        fun explanations(language: String): List<String> {
            val drill = call("POST", "/api/attempts?mode=drill&skill=cases&id=${UUID.randomUUID()}", token, language = language).body
            val result = call("PUT", "/api/attempts/${id(drill)}/blocks/0", token, emptyMap<String, Any>(), language).body
            assertEquals(if (language.startsWith("ru")) label else "Cases and endings", result.path("label").asString())
            return result.path("result").path("sections").get(0).path("answers").values().map { it.path("explanation").asString() }
        }
        fun expected(exam: Exam) = exam.drills.single { it.skill == "cases" }.parts.flatMap { it.items }.map { it.explanation }
        assertEquals(expected(russian), explanations("ru-RU,ru;q=0.9,en;q=0.8"))
        assertEquals(expected(english), explanations("fr-FR"))
        assertNotEquals(expected(russian), expected(english))
        assertEquals(english.tasks.values.sumOf { it.size }, english.tasks.values.flatten().zip(russian.tasks.values.flatten())
            .count { (a, b) -> a.items.map { it.explanation } != b.items.map { it.explanation } })

        val review = call("POST", "/api/attempts/${id(letter(token))}/feedback", token, language = "ru").body
        assertEquals("ru", review.path("language").asString())
        assertTrue("in Russian" in Provider.requests.single().path("instructions").asString())
    }

    @Test
    fun `any skill can be practised directly and foreign parents are rejected`() {
        val token = session()
        assertEquals("Prepositions", start(token, "drill", "&skill=prepositions").path("label").asString())
        val foreign = id(letter(session()))
        assertEquals(404, call("POST", "/api/attempts?mode=schreiben&id=${UUID.randomUUID()}&parent=$foreign", token).status)
        assertEquals("unknown_mode", call("POST", "/api/attempts?mode=nope&id=${UUID.randomUUID()}", token).code)
        assertEquals("unknown_skill", call("POST", "/api/attempts?mode=drill&skill=nope&id=${UUID.randomUUID()}", token).code)
        assertEquals("body_too_large", call("PUT", "/api/attempts/$foreign/blocks/0", token, mapOf("writing" to "a".repeat(70_000))).code)
    }
}
