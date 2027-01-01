package org.ustami

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.nio.file.Files
import java.nio.file.Path
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.bind.annotation.*
import org.sqlite.SQLiteException
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

@ConfigurationProperties("ustami.anki")
data class AnkiSettings(
    val packageBytes: Long = 200L * 1024 * 1024,
    /** The unpacked database of a package. */
    val databaseBytes: Long = 300L * 1024 * 1024,
    /** One file of the media. Larger ones are left out and counted. */
    val fileBytes: Long = 10L * 1024 * 1024,
    /** All imported media of one learner. */
    val mediaBytes: Long = 200L * 1024 * 1024,
    val maxCards: Long = 150_000,
    val maxReviews: Long = 1_000_000,
    /** Packages on the disk at the same time. Only one of them is worked on. */
    val parallel: Int = 4,
)

/** Packages are large, so they wait on the disk, and one at a time takes memory. */
@Component
@EnableConfigurationProperties(AnkiSettings::class)
class AnkiWork(private val settings: AnkiSettings) {
    private val places = Semaphore(settings.parallel)
    private val turn = Semaphore(1, true)

    /** Gives [action] a folder that is deleted afterwards. */
    fun <T> folder(action: (Path) -> T): T {
        if (!places.tryAcquire()) busy()
        try {
            val folder = Files.createTempDirectory("ustami-anki")
            try { return action(folder) } finally { folder.toFile().deleteRecursively() }
        } finally { places.release() }
    }
    fun <T> alone(action: () -> T): T {
        if (!turn.tryAcquire(1, TimeUnit.MINUTES)) busy()
        try { return action() } finally { turn.release() }
    }
    private fun busy(): Nothing = throw ApiError(HttpStatus.SERVICE_UNAVAILABLE, "import_busy", OffsetDateTime.now(ZoneOffset.UTC).withNano(0).plusSeconds(30))
}

/** What came out of an import. [existing] notes were here before and stay as they are, only their missing cards come back. [missing_media] was not in the file or is too large. */
data class ImportReport(val notes: Int, val cards: Int, val existing: Int, val skipped: Int, val media: Int, val missing_media: Int)

@Component
class AnkiImport(private val db: JdbcClient, private val json: ObjectMapper, private val decks: Decks, private val sessions: Sessions,
                 private val settings: AnkiSettings, private val tx: TransactionTemplate) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Everything or nothing. A note that is already here is recognised by its identity in Anki. */
    fun read(file: Path, folder: Path, authorization: String?, day: StudyDay): ImportReport = try {
        AnkiPackage.open(file, folder, json, settings.databaseBytes, settings.fileBytes).use { source ->
            if (source.count("notes") > Decks.MAX_NOTES || source.count("cards") > settings.maxCards) invalid("too_many_cards")
            if (source.count("revlog") > settings.maxReviews) throw PackageError("package_too_large")
            tx.execute { save(source, authorization, day) }
        }
    } catch (error: PackageError) { refuse(error.code, error.cause ?: error) }
    // The reader goes through the file while the cards are saved, so a damaged file may show only then.
    catch (error: Exception) {
        val reason = generateSequence(error as Throwable) { it.cause }.find { it is SQLiteException || it is JacksonException || it is DateTimeException } ?: throw error
        refuse("invalid_package", reason)
    }

    /** The log says what kind of damage it was, never what the file contains. */
    private fun refuse(code: String, reason: Throwable): Nothing {
        log.info("Package refused: {}, {} {}", code, reason.javaClass.simpleName, (reason as? SQLiteException)?.resultCode)
        throw ApiError(if (code == "package_too_large") HttpStatus.CONTENT_TOO_LARGE else HttpStatus.UNPROCESSABLE_CONTENT, code)
    }

    private fun save(source: AnkiPackage, authorization: String?, day: StudyDay): ImportReport {
        // The guest may have signed in while the file was on its way, and the session may end before the history is free.
        val learner = sessions.writer(authorization).also(db::lockPaidCalls)
        if (sessions.find(authorization) != learner) throw ApiError(HttpStatus.CONFLICT, "session_changed")
        decks.lock(learner)
        val here = db.sql("""select coalesce(guid, note.id::text), (array_agg(note.id order by created_at, note.id))[1], array_agg(ordinal) from note join card on note_id=note.id
            where learner=:learner group by 1""").param("learner", learner).query { rs, _ -> rs.getString(1) to Here(rs.getObject(2, UUID::class.java), (rs.getArray(3).array as Array<*>).mapTo(HashSet()) { it as Int }) }.list().toMap()
        val known = here.keys.toHashSet()
        val before = known.size
        val batch = UUID.randomUUID()
        db.sql("insert into deck_import(id,learner) values(:id,:learner)").param("id", batch).param("learner", learner).update()

        val cards = source.cards().groupBy { it.note }
        // New cards have a place in the queue instead of a date.
        val places = cards.mapValues { (_, list) -> list.filter { it.type == NEW }.minOfOrNull { it.due } ?: Long.MAX_VALUE }
            .entries.sortedWith(compareBy({ it.value }, { it.key })).withIndex().associate { (index, entry) -> entry.key to index }

        val types = HashMap<Long, UUID>()
        val notes = HashMap<Long, UUID>()
        // Notes that are here without some of their cards.
        val partial = HashMap<Long, Here>()
        val files = HashMap<String, Set<String>>()
        fun mentioned(text: String) = AnkiTemplate.files(text).forEach { (file, names) -> files.merge(file, names, Set<String>::plus) }
        var existing = 0
        var skipped = 0
        val rows = Rows("""insert into note(id,learner,kind,content,tags,type_id,import_id,guid,source_id,position)
            select id,:learner,'anki',content,tags,type_id,:batch,guid,source_id,position from jsonb_to_recordset(cast(:rows as jsonb))
            as row(id uuid, content jsonb, tags text[], type_id uuid, guid text, source_id bigint, position integer)""", 500) { it.param("learner", learner).param("batch", batch) }
        source.notes { note ->
            val type = source.types[note.type]?.takeIf(::readable)
            val length = note.guid.length + note.fields.sumOf { it.length } + note.tags.sumOf { it.length }
            val guid = note.guid.ifEmpty { "anki-${note.id}" }
            when {
                type == null || note.id !in cards || length > MAX_TEXT -> skipped++
                !known.add(guid) -> {
                    existing++
                    here[guid]?.let { found -> if (cards.getValue(note.id).any { it.ordinal !in found.ordinals }) partial[note.id] = found }
                }
                else -> {
                    if (notes.size + before >= Decks.MAX_NOTES) invalid("too_many_cards")
                    val id = UUID.randomUUID()
                    notes[note.id] = id
                    note.fields.forEach(::mentioned)
                    rows.add(length, mapOf("id" to id, "content" to mapOf("fields" to note.fields), "tags" to note.tags, "guid" to guid, "source_id" to note.id, "position" to places[note.id],
                        "type_id" to types.getOrPut(note.type) {
                            mentioned(type.path("css").asString("") + type.path("tmpls").values().joinToString("\n") { it.path("qfmt").asString("") + it.path("afmt").asString("") })
                            type(learner, json.writeValueAsString(type))
                        }))
                }
            }
        }
        rows.flush()

        val added = notes.size
        val new = cards.filterKeys { it in notes }.values.flatten().distinctBy { it.note to it.ordinal } + missing(partial, cards)
        partial.forEach { (number, note) -> notes[number] = note.id }
        val paths = new.map { it.deck }.distinct().associateWith { source.decks[it]?.path?.ifEmpty { null } ?: listOf("Anki") }
        val limits = source.decks.values.associateBy { deck -> deck.path.map { it.lowercase() } }
        val targets = decks.open(learner, paths.values.toSet()) { path -> limits[path.map { it.lowercase() }].let { it?.newPerDay to it?.reviewsPerDay } }
        saveCards(source, new, notes, day) { targets.getValue(paths.getValue(it.deck)) }

        val saved = HashSet<String>()
        var free = settings.mediaBytes - db.sql("select coalesce(sum(octet_length(body)),0) from note_media join deck_import on deck_import.id=import_id where learner=:learner")
            .param("learner", learner).query(Long::class.javaObjectType).single()
        for (name in files.values.flatten().toSet()) {
            if (name !in source.mediaNames) continue
            val body = source.media(name) ?: continue
            free -= body.size
            if (free < 0) throw ApiError(HttpStatus.CONTENT_TOO_LARGE, "media_full")
            db.sql("insert into note_media(import_id,name,body) values(:batch,:name,:body)").param("batch", batch).param("name", name).param("body", body).update()
            saved += name
        }
        db.dropUnusedImports(learner)
        return ImportReport(added, new.size, existing, skipped, saved.size, files.values.count { names -> names.none { it in saved } })
    }

    private class Here(val id: UUID, val ordinals: Set<Int>)

    /** Cards that were deleted here come back. A card that only a later change in Anki made does not fit the note as it is here. */
    private fun missing(partial: Map<Long, Here>, cards: Map<Long, List<AnkiCard>>): List<AnkiCard> {
        val types = HashMap<UUID, JsonNode>()
        return partial.entries.chunked(500).flatMap { part ->
            val rows = db.sql("select id, type_id, content from note where kind='anki' and id in (:ids)").param("ids", part.map { it.value.id }.distinct())
                .query { rs, _ -> rs.getObject(1, UUID::class.java) to (rs.getObject(2, UUID::class.java) to json.readTree(rs.getString(3)).path("fields").values().map { it.asString("") }) }.list().toMap()
            part.flatMap { (number, note) ->
                val (type, fields) = rows[note.id] ?: return@flatMap emptyList()
                val source = types.getOrPut(type) { db.sql("select source from note_type where id=:id").param("id", type).query { rs, _ -> json.readTree(rs.getString(1)) }.single() }
                cards.getValue(number).filter { it.ordinal !in note.ordinals && AnkiTemplate.has(source, fields, it.ordinal) }.map { (note.id to it.ordinal) to it }
            }
        }.distinctBy { it.first }.map { it.second }
    }

    /** Templates are filled for every card that is shown. */
    private fun readable(type: JsonNode) = type.path("flds").size() <= 1_000 && type.path("tmpls").size() <= 1_000 &&
        type.path("css").asString("").length + type.path("tmpls").values().sumOf { it.path("qfmt").asString("").length + it.path("afmt").asString("").length } <= MAX_TEXT

    private fun type(learner: UUID, source: String): UUID {
        val hash = sha256(source)
        return db.sql("select id from note_type where learner=:learner and hash=:hash").param("learner", learner).param("hash", hash).query(UUID::class.java).optional().orElseGet {
            UUID.randomUUID().also { id -> db.sql("insert into note_type(id,learner,hash,source) values(:id,:learner,:hash,cast(:source as jsonb))")
                .param("id", id).param("learner", learner).param("hash", hash).param("source", source).update() }
        }
    }

    private fun saveCards(source: AnkiPackage, new: List<AnkiCard>, notes: Map<Long, UUID>, day: StudyDay, deck: (AnkiCard) -> UUID) {
        val cards = Rows("""insert into card(id,note_id,deck_id,ordinal,state,step,stability,difficulty,due,last_review,reps,lapses,suspended,factor)
            select * from jsonb_to_recordset(cast(:rows as jsonb)) as row(id uuid, note_id uuid, deck_id uuid, ordinal integer, state text, step integer, stability double precision,
            difficulty double precision, due timestamptz, last_review timestamptz, reps integer, lapses integer, suspended boolean, factor integer)""", 1000)
        val answers = Rows("""insert into card_review(id,card_id,rating,state,elapsed_days,stability,difficulty,due,duration_ms,reviewed_at,factor)
            select * from jsonb_to_recordset(cast(:rows as jsonb)) as row(id uuid, card_id uuid, rating smallint, state text, elapsed_days integer, stability double precision,
            difficulty double precision, due timestamptz, duration_ms integer, reviewed_at timestamptz, factor integer)""", 2000, first = cards)
        fun add(card: AnkiCard, reviews: List<AnkiReview>) {
            val id = UUID.randomUUID()
            val history = AnkiSchedule.history(reviews, day)
            val now = AnkiSchedule.card(card, history, source.created, day)
            cards += mapOf("id" to id, "note_id" to notes.getValue(card.note), "deck_id" to deck(card), "ordinal" to card.ordinal, "state" to now.memory.state, "step" to now.memory.step,
                "stability" to now.memory.stability, "difficulty" to now.memory.difficulty, "due" to now.due?.toString(), "last_review" to now.lastReview?.toString(),
                "reps" to maxOf(0, card.reps), "lapses" to maxOf(0, card.lapses), "suspended" to (card.queue == -1), "factor" to card.factor.takeIf { it > 0 })
            for (answer in history.answers) answers += mapOf("id" to UUID.randomUUID(), "card_id" to id, "rating" to answer.rating, "state" to answer.state, "elapsed_days" to answer.elapsed,
                "stability" to answer.memory.stability, "difficulty" to answer.memory.difficulty, "due" to answer.due.toString(), "duration_ms" to answer.millis, "reviewed_at" to answer.at.toString(), "factor" to answer.factor)
        }
        val waiting = new.associateByTo(LinkedHashMap()) { it.id }
        source.reviews { id, reviews -> waiting.remove(id)?.let { add(it, reviews) } }
        waiting.values.forEach { add(it, emptyList()) }
        cards.flush()
        answers.flush()
    }

    /** Rows travel to the database in batches as one JSON parameter. Those in [first] have to arrive before these. */
    private inner class Rows(private val sql: String, private val size: Int, private val first: Rows? = null,
                             private val more: (JdbcClient.StatementSpec) -> JdbcClient.StatementSpec = { it }) {
        private val waiting = ArrayList<Map<String, Any?>>()
        private var length = 0
        operator fun plusAssign(row: Map<String, Any?>) = add(0, row)
        /** Long texts travel in smaller batches. */
        fun add(text: Int, row: Map<String, Any?>) {
            waiting += row
            length += text
            if (waiting.size >= size || length > 10 * MAX_TEXT) flush()
        }
        fun flush() {
            first?.flush()
            if (waiting.isNotEmpty()) more(db.sql(sql)).param("rows", json.writeValueAsString(waiting)).update()
            waiting.clear()
            length = 0
        }
    }

    companion object {
        const val NEW = 0
        private const val MAX_TEXT = 300_000
    }
}

/** Turns the schedule of Anki into ours. */
object AnkiSchedule {
    data class Answered(val at: Instant, val rating: Int, val state: String, val elapsed: Int?, val memory: Memory, val due: Instant, val millis: Int, val factor: Int?)
    data class History(val answers: List<Answered>, val memory: Memory?)
    data class Now(val memory: Memory, val due: OffsetDateTime?, val lastReview: Instant?)
    private const val MAX_DAYS = 36_500L
    private val earliest = Instant.parse("2000-01-01T00:00:00Z")

    /** Repeats the answers with FSRS. A history that does not begin with learning starts from the interval that Anki had reached. */
    fun history(reviews: List<AnkiReview>, day: StudyDay): History {
        val answers = mutableListOf<Answered>()
        var memory: Memory? = null
        var last: Instant? = null
        for (review in reviews) {
            // The learner has reset the card and begins anew.
            if (review.ease == 0 && review.interval == 0L && review.factor == 0) { memory = null; last = null }
            // Changes by hand and answers in a deck that did not count.
            if (review.ease !in Fsrs.AGAIN..Fsrs.EASY || review.type == 3 && review.factor == 0) continue
            if (review.at < earliest || review.at > day.now.toInstant().plus(1, ChronoUnit.DAYS)) continue
            val elapsed = last?.let { maxOf(0, ChronoUnit.DAYS.between(day.day(it.atOffset(ZoneOffset.UTC)), day.day(review.at.atOffset(ZoneOffset.UTC)))) }
            val known = memory
            val next = if (known == null && review.type != 0) Fsrs.estimate(maxOf(0, review.interval), review.factor)
                else Fsrs.next(Memory("review", null, known?.stability, known?.difficulty), review.ease, elapsed).memory
            val wait = if (review.interval >= 0) Duration.ofDays(minOf(review.interval, MAX_DAYS)) else Duration.ofSeconds(-maxOf(review.interval, -MAX_DAYS * 86_400))
            answers += Answered(review.at, review.ease, if (known == null && review.type == 0) "new" else when (review.type) { 0 -> "learning"; 2 -> "relearning"; else -> "review" },
                elapsed?.toInt(), next, review.at.plus(wait), review.millis.coerceIn(0, 600_000), review.factor.takeIf { it > 0 })
            memory = next
            last = review.at
        }
        return History(answers, memory)
    }

    /** The day of the next review stays the one Anki promised. */
    fun card(card: AnkiCard, history: History, created: Instant, day: StudyDay): Now {
        if (card.type !in 1..3) return Now(Memory(), null, null)
        val known = if (card.stability != null && card.difficulty != null) Memory("review", null, card.stability.coerceIn(0.001, MAX_DAYS.toDouble()), card.difficulty.coerceIn(1.0, 10.0)) else history.memory
        // Anki rounds the moment on the card to a second.
        val last = history.answers.lastOrNull()?.at
        val answered = (card.lastReview?.takeIf { last == null || Duration.between(it, last).abs() > Duration.ofSeconds(1) } ?: last)?.takeIf { it >= earliest && it <= day.now.toInstant() }
        // Days are counted from the day the collection was created, by the clock on the wall.
        fun date(number: Long): OffsetDateTime {
            val first: LocalDate = created.atZone(day.zone).toLocalDate()
            return day.start(ChronoUnit.DAYS.between(day.day(day.now), first.plusDays(number.coerceIn(-MAX_DAYS, 2 * MAX_DAYS))).coerceIn(-MAX_DAYS, MAX_DAYS))
        }
        if (card.type == 2) {
            val memory = known ?: Fsrs.estimate(maxOf(1, card.days), card.factor)
            val due = date(card.due)
            return Now(memory.copy(state = "review", step = null), due, answered ?: due.minusDays(card.days.coerceIn(1, MAX_DAYS)).toInstant().coerceAtMost(day.now.toInstant()))
        }
        // Short steps have a time, those longer than a day a date.
        val due = if (card.due > 1_000_000_000) Instant.ofEpochSecond(card.due.coerceAtMost(day.now.toEpochSecond() + MAX_DAYS * 86_400)).atOffset(ZoneOffset.UTC) else date(card.due)
        val state = if (card.type == 1) "learning" else "relearning"
        return Now(Memory(state, if (state == "learning" && card.left % 1000 < 2) 1 else 0, known?.stability, known?.difficulty), due, answered)
    }
}

@RestController
class AnkiController(private val sessions: Sessions, private val work: AnkiWork, private val imports: AnkiImport, private val exports: AnkiExport, private val db: JdbcClient,
                     private val settings: AnkiSettings) {
    /** The body is an .apkg or .colpkg file. */
    @PostMapping("/api/imports", consumes = [MediaType.APPLICATION_OCTET_STREAM_VALUE])
    fun read(@RequestHeader("Authorization", required = false) auth: String?, @RequestParam(defaultValue = "UTC") zone: String, request: HttpServletRequest): ImportReport {
        sessions.learner(auth)
        StudyDay.of(zone)
        if (request.contentLengthLong > settings.packageBytes) throw ApiError(HttpStatus.CONTENT_TOO_LARGE, "package_too_large")
        return work.folder { folder ->
            val file = folder.resolve("package")
            try { Files.newOutputStream(file).use { AnkiPackage.copy(request.inputStream, it, settings.packageBytes, "package_too_large") } }
            catch (error: PackageError) { throw ApiError(HttpStatus.CONTENT_TOO_LARGE, error.code) }
            work.alone { imports.read(file, folder, auth, StudyDay.of(zone)) }
        }
    }

    /** One deck with its subdecks, or everything. */
    @GetMapping("/api/export")
    fun write(@RequestHeader("Authorization", required = false) auth: String?, @RequestParam(required = false) deck: UUID?, @RequestParam(defaultValue = "UTC") zone: String,
              response: HttpServletResponse) {
        val learner = sessions.learner(auth)
        work.folder { folder ->
            val file = work.alone { exports.write(learner, deck, folder, StudyDay.of(zone)) }
            response.contentType = MediaType.APPLICATION_OCTET_STREAM_VALUE
            response.setHeader("Cache-Control", "no-store")
            response.setHeader("Content-Disposition", "attachment; filename=\"ustami.apkg\"")
            response.setContentLengthLong(Files.size(file))
            Files.copy(file, response.outputStream)
        }
    }

    /** A picture, a sound or a font that came with an imported note. */
    @GetMapping("/api/notes/{id}/media")
    fun media(@PathVariable id: UUID, @RequestParam name: String, @RequestHeader("Authorization", required = false) auth: String?): ResponseEntity<ByteArray> {
        val body = db.sql("select body from note_media join note on note.import_id=note_media.import_id where note.id=:id and note.learner=:learner and name=:name")
            .param("id", id).param("learner", sessions.learner(auth)).param("name", AnkiPackage.normal(name)).query { rs, _ -> rs.getBytes(1) }.optional().orElse(null) ?: missing()
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM).header("X-Content-Type-Options", "nosniff").cacheControl(CacheControl.noStore()).body(body)
    }
}
