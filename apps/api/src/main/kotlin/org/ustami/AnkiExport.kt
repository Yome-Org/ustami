package org.ustami

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.time.Duration
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.jsoup.Jsoup
import org.jsoup.nodes.Entities
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

/** Writes the older of the formats that every Anki since 2.1 opens, with decks, media, the schedule and all answers. */
@Component
class AnkiExport(private val db: JdbcClient, private val json: ObjectMapper, private val decks: Decks, private val pages: AnkiPages, private val speech: Speech) {
    private class NoteRow(val id: UUID, val kind: String, val content: String, val tags: List<String>, val type: UUID?, val import: UUID?, val guid: String?, val source: Long?, val created: OffsetDateTime)
    private class CardRow(val id: UUID, val note: UUID, val deck: UUID, val ordinal: Int, val state: String, val step: Int?, val stability: Double?, val difficulty: Double?,
                          val due: OffsetDateTime?, val last: OffsetDateTime?, val reps: Int, val lapses: Int, val suspended: Boolean, val factor: Int?, val position: Int)

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    fun write(learner: UUID, deck: UUID?, folder: Path, day: StudyDay): Path {
        val all = decks.all(learner)
        if (deck != null && all.none { it.id == deck }) missing()
        val chosen = if (deck == null) all.map { it.id } else decks.tree(all, deck)
        val file = folder.resolve("ustami.apkg")
        val database = folder.resolve("export.db")
        ZipOutputStream(Files.newOutputStream(file).buffered()).use { zip ->
            // Meta: version 2 of the package.
            zip.entry("meta") { write(byteArrayOf(8, 2)) }
            val media = Media(zip)
            DriverManager.getConnection("jdbc:sqlite:$database").use { target ->
                target.autoCommit = false
                target.createStatement().use { statement -> SCHEMA.split(";").filter { it.isNotBlank() }.forEach(statement::execute) }
                Writer(target, all, day, media).write(chosen)
                target.commit()
            }
            zip.entry("collection.anki21") { Files.copy(database, this) }
            zip.entry("media") { write(json.writeValueAsBytes(media.names)) }
        }
        return file
    }

    private fun ZipOutputStream.entry(name: String, body: ZipOutputStream.() -> Unit) { putNextEntry(ZipEntry(name)); body(); closeEntry() }

    /** Anki keeps the files of all decks in one folder, so two different files cannot have one name. Many disks do not tell capital letters apart. */
    private inner class Media(private val zip: ZipOutputStream) {
        val names = LinkedHashMap<String, String>()
        private val hashes = HashMap<String, String>()
        private val written = HashSet<String>()

        /** The name of the file in the package. */
        fun add(name: String, hash: String, body: () -> ByteArray): String {
            // Another file may already have the new name as well, so look until a name is free or belongs to the same content.
            val free = (sequenceOf(null, hash.take(8), hash) + generateSequence(2) { it + 1 }.map { "$hash-$it" })
                .map { mark -> if (mark == null) name else name.lastIndexOf('.').let { if (it < 0) "$name-$mark" else name.substring(0, it) + "-" + mark + name.substring(it) } }
                .first { free -> hashes.getOrPut(free.lowercase()) { hash } == hash }
            if (written.add(free)) {
                val number = names.size.toString()
                names[number] = free
                zip.entry(number) { write(body()) }
            }
            return free
        }
    }

    private inner class Writer(private val target: Connection, private val all: List<Deck>, private val day: StudyDay, private val media: Media) {
        /** Due days are counted from here. It is far enough back for every card that waits. */
        private val first = day.start(-FIRST_DAY)
        private val now = day.now.toEpochSecond()
        private val taken = HashSet<Long>()
        private val cardNumbers = HashSet<Long>()
        private val numbers = HashMap<UUID, Long>()
        private val models = LinkedHashMap<String, Any>()
        /** A type whose own files got other names is another type in the file. */
        private val typeNumbers = HashMap<Pair<UUID, Map<String, String>>, Long>()
        private val typeFiles = HashMap<UUID, Set<String>>()
        /** The names of the media of an import with their hashes. */
        private val files = HashMap<UUID, Map<String, String>>()

        fun write(chosen: List<UUID>) {
            val notes = target.prepareStatement("insert into notes values(?,?,?,?,-1,?,?,?,?,0,'')")
            val cards = target.prepareStatement("insert into cards values(?,?,?,?,?,-1,?,?,?,?,?,?,?,?,0,0,0,?)")
            val answers = target.prepareStatement("insert into revlog values(?,?,-1,?,?,?,?,?,?)")
            val moments = HashSet<Long>()
            val ids = if (chosen.isEmpty()) emptyList() else
                db.sql("select distinct note.created_at, note.position, note.id from note join card on card.note_id=note.id where card.deck_id in (:decks) order by 1, 2, 3")
                    .param("decks", chosen).query { rs, _ -> rs.getObject(3, UUID::class.java) }.list()
            val places = ids.withIndex().associate { (index, id) -> id to index + 1 }
            for (part in ids.chunked(500)) {
                val rows = notes(part)
                val types = pages.types(rows.mapNotNull { it.type })
                for (row in rows) {
                    val source = row.type?.let(types::getValue)
                    val raw = if (source == null) phrase(row) else json.readTree(row.content).path("fields").values().map { it.asString("") }
                    val renames = if (source == null) emptyMap() else newNames(row, source, raw)
                    val type = if (source == null) phraseType() else type(row.type, source, renames)
                    val fields = if (renames.values.all { it == null }) raw else raw.map { renamed(it, renames) }
                    val id = unique(row.source ?: row.created.toInstant().toEpochMilli(), taken)
                    numbers[row.id] = id
                    val sort = plain(fields.getOrElse(source?.path("sortf")?.asInt(0) ?: 0) { "" })
                    val sum = MessageDigest.getInstance("SHA-1").digest(plain(fields.first()).toByteArray()).take(4).fold(0L) { value, byte -> value shl 8 or (byte.toLong() and 0xff) }
                    notes.add(id, row.guid ?: row.id.toString(), type, now, row.tags.joinToString("") { " " + it.replace(Regex("\\s"), "_") }.let { if (it.isEmpty()) "" else "$it " },
                        fields.joinToString("\u001f"), sort, sum)
                }
                notes.executeBatch()
                val numbered = HashMap<UUID, Long>()
                for (card in cards(part, chosen, places)) {
                    val id = unique(numbers.getValue(card.note) + card.ordinal, cardNumbers)
                    numbered[card.id] = id
                    card(cards, id, card)
                }
                cards.executeBatch()
                answers(part, chosen) { card, at, rating, state, due, millis, factor ->
                    val interval = Duration.between(at, due).seconds.let { if (it >= 86_400 / 2) maxOf(1, Math.round(it / 86_400.0)) else -maxOf(1, it) }
                    val type = when (state) { "new", "learning" -> 0; "relearning" -> 2; else -> 1 }
                    answers.add(unique(at.toInstant().toEpochMilli(), moments), numbered.getValue(card), rating, interval, 0, factor ?: if (type == 0) 0 else 2_500, millis ?: 0, type)
                }
                answers.executeBatch()
            }
            collection(chosen)
        }

        private fun unique(wanted: Long, used: MutableSet<Long>): Long {
            var id = wanted
            while (!used.add(id)) id++
            return id
        }

        private fun card(statement: PreparedStatement, id: Long, card: CardRow) {
            val type = when (card.state) { "new" -> 0; "learning" -> 1; "review" -> 2; else -> 3 }
            fun days(from: OffsetDateTime, to: OffsetDateTime) = ChronoUnit.DAYS.between(day.day(from), day.day(to))
            val due = when (type) { 0 -> card.position.toLong(); 2 -> days(first, card.due!!); else -> card.due!!.toEpochSecond() }
            val interval = when (type) { 0, 1 -> 0L; 2 -> maxOf(1, days(card.last ?: day.now, card.due!!)); else -> maxOf(1, Math.round(card.stability ?: 1.0)) }
            val left = when (type) { 1 -> if ((card.step ?: 0) == 0) 2 else 1; 3 -> 1; else -> 0 }
            val data = buildMap<String, Any> {
                if (type != 0 && card.stability != null && card.difficulty != null) { put("s", card.stability); put("d", card.difficulty); put("dr", 0.9); put("decay", 0.1542) }
                card.last?.let { put("lrt", it.toEpochSecond()) }
            }
            statement.add(id, numbers.getValue(card.note), deckNumber(card.deck), card.ordinal, now, type, if (card.suspended) -1 else if (type == 3) 1 else type, due, interval,
                if (type < 2) card.factor ?: 0 else card.factor ?: 2_500, card.reps, card.lapses, left, if (data.isEmpty()) "{}" else json.writeValueAsString(data))
        }

        private val deckNumbers = all.withIndex().associate { (index, deck) -> deck.id to DECKS + index }
        private fun deckNumber(id: UUID) = deckNumbers.getValue(id)

        /** Adds the files of an imported note. Everything goes back as it came, only a name that is taken by another file changes. The result has the new names. */
        private fun newNames(row: NoteRow, source: JsonNode, fields: List<String>): Map<String, String?> {
            val import = row.import ?: return emptyMap()
            val known = files.getOrPut(import) {
                db.sql("select name, md5(body) from note_media where import_id=:id").param("id", import).query { rs, _ -> rs.getString(1) to rs.getString(2) }.list().toMap()
            }
            fun body(name: String) = db.sql("select body from note_media where import_id=:id and name=:name").param("id", import).param("name", name).query { rs, _ -> rs.getBytes(1) }.single()
            return (typeFiles(row.type!!, source) + fields.flatMap(AnkiTemplate::references)).filter { it in known }.associateWith { name -> media.add(name, known.getValue(name)) { body(name) }.takeIf { it != name } }
        }
        private fun typeFiles(id: UUID, source: JsonNode) = typeFiles.getOrPut(id) {
            AnkiTemplate.references(source.path("css").asString("") + source.path("tmpls").values().joinToString("\n") { it.path("qfmt").asString("") + it.path("afmt").asString("") })
        }
        private fun renamed(text: String, renames: Map<String, String?>) = AnkiTemplate.rename(text) { names -> names.findLast { it in renames }?.let(renames::get) }

        private fun type(id: UUID, source: JsonNode, renames: Map<String, String?>): Long {
            val own = typeFiles(id, source).mapNotNull { name -> renames[name]?.let { name to it } }.toMap()
            return typeNumbers.getOrPut(id to own) {
                // The number tells Anki that this is the type it already has. Another type with this number gets the next one.
                var number = source.path("id").asLong(TYPE) + if (own.isEmpty()) 0 else 1
                while (number.toString() in models) number++
                fun written(node: JsonNode, texts: Set<String>): Map<String, Any> = node.properties().associate { (key, value) -> key to if (key in texts && own.isNotEmpty()) renamed(value.asString(""), own) else value }
                models[number.toString()] = written(source, setOf("css")) + mapOf("id" to number, "tmpls" to source.path("tmpls").values().map { written(it, setOf("qfmt", "afmt")) })
                number
            }
        }

        private fun phraseType(): Long {
            models.getOrPut(TYPE.toString()) {
                mapOf("id" to TYPE, "name" to "Ustami", "type" to 0, "mod" to 0, "usn" to 0, "sortf" to 1, "did" to null, "css" to CSS, "latexPre" to "", "latexPost" to "", "latexsvg" to false,
                    "req" to listOf(listOf(0, "any", listOf(0))), "tags" to emptyList<String>(), "vers" to emptyList<String>(),
                    "flds" to listOf("Question", "Phrase", "Answer", "Meaning", "Details", "Sound").mapIndexed { index, name ->
                        mapOf("name" to name, "ord" to index, "sticky" to false, "rtl" to false, "font" to "Arial", "size" to 20, "media" to emptyList<String>()) },
                    "tmpls" to listOf(mapOf("name" to "Card 1", "ord" to 0, "qfmt" to "{{Question}}", "did" to null, "bqfmt" to "", "bafmt" to "",
                        "afmt" to "{{Answer}}\n<hr id=answer>\n<div class=\"phrase\">{{Phrase}}</div>\n<div>{{Meaning}}</div>\n{{Details}}\n{{Sound}}")))
            }
            return TYPE
        }

        private fun phrase(row: NoteRow): List<String> {
            val card = json.readValue(row.content, PhraseContent::class.java)
            fun html(text: String) = Entities.escape(text)
            fun line(vararg parts: String?) = parts.filterNotNull().filter { it.isNotBlank() }.joinToString(" · ", transform = ::html).let { if (it.isEmpty()) "" else "<div>$it</div>" }
            val example = card.examples.firstOrNull()
            val gap = card.gap?.takeIf(card::fits)
            val place = gap?.let { Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(it.answer) + "(?![\\p{L}\\p{N}])").find(example!!.text)!!.range }
            val around = place?.let { html(example!!.text.substring(0, it.first)) to html(example.text.substring(it.last + 1)) }
            val question = if (around == null) html(card.meaning) else around.first + "<b>[…]</b>" + around.second + gap.options?.let { options -> "<div class=\"note\">${options.joinToString(" / ", transform = ::html)}</div>" }.orEmpty()
            val answer = if (around == null) html(card.phrase) else around.first + "<b>${html(gap.answer)}</b>" + around.second + "<div class=\"note\">${html(example!!.translation)}</div>"
            val details = line(card.pattern) + line(card.forms?.present, card.forms?.past, card.forms?.perfect) + line(card.usage) +
                (if (around == null) card.examples else card.examples.drop(1)).joinToString("") { line(it.text, it.translation) } +
                card.colloquial?.let { line("💬 " + it.text, it.note) }.orEmpty() + card.mistake?.let { line("✗ " + it.wrong, "✓ " + it.right, it.why) }.orEmpty() +
                card.related.joinToString("") { line(it.phrase, it.meaning) + line(it.example, it.translation) }
            // Only recordings that exist. An export asks nobody to speak.
            val spoken = if (around == null) card.phrase else example!!.text
            val recording = db.sql("select hash, md5(body) from note_audio where note_id=:id").param("id", row.id).query { rs, _ -> rs.getString(1) to rs.getString(2) }.list()
                .find { (hash, _) -> hash == speech.hash(spoken) }
            val sound = recording?.let { (hash, sum) -> "[sound:" + media.add("ustami-${hash.take(24)}.mp3", sum) {
                db.sql("select body from note_audio where note_id=:id and hash=:hash").param("id", row.id).param("hash", hash).query { rs, _ -> rs.getBytes(1) }.single()
            } + "]" }.orEmpty()
            return listOf(question, html(card.phrase), answer, html(card.meaning), details, sound)
        }

        private fun collection(chosen: List<UUID>) {
            val byId = all.associateBy { it.id }
            fun path(deck: Deck): List<Deck> = generateSequence(deck) { it.parent?.let(byId::get) }.toList().asReversed()
            val shown = chosen.flatMap { path(byId.getValue(it)) }.distinct()
            val limits = shown.map { it.newPerDay to it.reviewsPerDay }.distinct().filter { it != 20 to 200 }.withIndex().associate { (index, limit) -> limit to OPTIONS + index }
            fun deck(id: Long, name: String, options: Long) = mapOf("id" to id, "mod" to now, "name" to name, "usn" to -1, "lrnToday" to listOf(0, 0), "revToday" to listOf(0, 0), "newToday" to listOf(0, 0),
                "timeToday" to listOf(0, 0), "collapsed" to false, "browserCollapsed" to false, "desc" to "", "dyn" to 0, "conf" to options, "extendNew" to 0, "extendRev" to 0)
            // Two colons separate the levels in a name.
            val decks = shown.associate { deck -> deckNumber(deck.id).toString() to deck(deckNumber(deck.id), path(deck).joinToString("::") { it.name.replace("::", ":") }, limits[deck.newPerDay to deck.reviewsPerDay] ?: 1) }
            fun options(id: Long, name: String, new: Int, reviews: Int) = mapOf("id" to id, "mod" to now, "name" to name, "usn" to -1, "maxTaken" to 60, "autoplay" to true, "timer" to 0, "replayq" to true, "dyn" to false,
                "new" to mapOf("bury" to false, "delays" to listOf(1.0, 10.0), "initialFactor" to 2500, "ints" to listOf(1, 4, 0), "order" to 1, "perDay" to new),
                "rev" to mapOf("bury" to false, "ease4" to 1.3, "ivlFct" to 1.0, "maxIvl" to 36500, "perDay" to reviews, "hardFactor" to 1.2),
                "lapse" to mapOf("delays" to listOf(10.0), "leechAction" to 1, "leechFails" to 8, "minInt" to 1, "mult" to 0.0))
            val configuration = mapOf("creationOffset" to -first.offset.totalSeconds / 60, "localOffset" to -day.now.atZoneSameInstant(day.zone).offset.totalSeconds / 60, "rollover" to 4, "schedVer" to 2, "sched2021" to true,
                "fsrs" to true, "nextPos" to numbers.size + 1, "curDeck" to 1, "activeDecks" to listOf(1), "collapseTime" to 1200, "sortType" to "noteFld", "sortBackwards" to false,
                "newSpread" to 0, "dueCounts" to true, "estTimes" to true, "addToCur" to true, "timeLim" to 0, "dayLearnFirst" to false)
            target.prepareStatement("insert into col values(1,?,?,?,11,0,0,0,?,?,?,?,'{}')").use { statement ->
                statement.add(first.toEpochSecond(), now * 1000, now * 1000, json.writeValueAsString(configuration), json.writeValueAsString(models),
                    json.writeValueAsString(mapOf("1" to deck(1, "Default", 1)) + decks),
                    json.writeValueAsString(mapOf("1" to options(1, "Default", 20, 200)) + limits.entries.associate { (limit, id) -> id.toString() to options(id, "Ustami ${limit.first}/${limit.second}", limit.first, limit.second) }))
                statement.executeBatch()
            }
        }
    }

    private fun PreparedStatement.add(vararg values: Any?) { values.forEachIndexed { index, value -> setObject(index + 1, value) }; addBatch() }
    private fun plain(html: String) = Jsoup.parseBodyFragment(html).text()

    private fun notes(ids: List<UUID>): List<NoteRow> = db.sql("select * from note where id in (:ids) order by created_at, position, id").param("ids", ids).query { rs, _ ->
        NoteRow(rs.getObject("id", UUID::class.java), rs.getString("kind"), rs.getString("content"), (rs.getArray("tags").array as Array<*>).map { it.toString() }, rs.getObject("type_id", UUID::class.java),
            rs.getObject("import_id", UUID::class.java), rs.getString("guid"), rs.getObject("source_id") as Long?, rs.getObject("created_at", OffsetDateTime::class.java))
    }.list()

    private fun cards(notes: List<UUID>, decks: List<UUID>, places: Map<UUID, Int>): List<CardRow> =
        db.sql("select * from card where note_id in (:notes) and deck_id in (:decks) order by note_id, ordinal").param("notes", notes).param("decks", decks).query { rs, _ ->
            val note = rs.getObject("note_id", UUID::class.java)
            CardRow(rs.getObject("id", UUID::class.java), note, rs.getObject("deck_id", UUID::class.java), rs.getInt("ordinal"), rs.getString("state"), rs.getObject("step") as Int?,
                rs.getObject("stability") as Double?, rs.getObject("difficulty") as Double?, rs.getObject("due", OffsetDateTime::class.java), rs.getObject("last_review", OffsetDateTime::class.java),
                rs.getInt("reps"), rs.getInt("lapses"), rs.getBoolean("suspended"), rs.getObject("factor") as Int?, places.getValue(note))
        }.list()

    private fun answers(notes: List<UUID>, decks: List<UUID>, action: (UUID, OffsetDateTime, Int, String, OffsetDateTime, Int?, Int?) -> Unit) =
        db.sql("select card_review.* from card_review join card on card.id=card_id where note_id in (:notes) and deck_id in (:decks) order by reviewed_at").param("notes", notes).param("decks", decks).query { rs ->
            action(rs.getObject("card_id", UUID::class.java), rs.getObject("reviewed_at", OffsetDateTime::class.java), rs.getInt("rating"), rs.getString("state"), rs.getObject("due", OffsetDateTime::class.java),
                rs.getObject("duration_ms") as Int?, rs.getObject("factor") as Int?)
        }

    companion object {
        private const val FIRST_DAY = 4_000L
        /** Fixed numbers, so that a second export finds the same type and decks in Anki. */
        private const val TYPE = 1_790_000_000_000L
        private const val OPTIONS = 1_790_000_100_000L
        private const val DECKS = 1_790_000_200_000L
        private const val CSS = ".card { font-family: -apple-system, sans-serif; font-size: 20px; line-height: 1.5; text-align: center; color: black; background-color: white; }\n.phrase { font-weight: bold; }\n.note { font-size: 16px; opacity: 0.7; }\n"
        private const val SCHEMA = """
            create table col (id integer primary key, crt integer not null, mod integer not null, scm integer not null, ver integer not null, dty integer not null, usn integer not null, ls integer not null,
                conf text not null, models text not null, decks text not null, dconf text not null, tags text not null);
            create table notes (id integer primary key, guid text not null, mid integer not null, mod integer not null, usn integer not null, tags text not null, flds text not null, sfld integer not null,
                csum integer not null, flags integer not null, data text not null);
            create table cards (id integer primary key, nid integer not null, did integer not null, ord integer not null, mod integer not null, usn integer not null, type integer not null, queue integer not null,
                due integer not null, ivl integer not null, factor integer not null, reps integer not null, lapses integer not null, left integer not null, odue integer not null, odid integer not null,
                flags integer not null, data text not null);
            create table revlog (id integer primary key, cid integer not null, usn integer not null, ease integer not null, ivl integer not null, lastIvl integer not null, factor integer not null,
                time integer not null, type integer not null);
            create table graves (usn integer not null, oid integer not null, type integer not null);
            create index ix_notes_usn on notes (usn);
            create index ix_cards_usn on cards (usn);
            create index ix_revlog_usn on revlog (usn);
            create index ix_cards_nid on cards (nid);
            create index ix_cards_sched on cards (did, queue, due);
            create index ix_revlog_cid on revlog (cid);
            create index ix_notes_csum on notes (csum)"""
    }
}
