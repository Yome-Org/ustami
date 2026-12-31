package org.ustami

import com.github.luben.zstd.ZstdInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.SQLException
import java.text.Normalizer
import java.time.DateTimeException
import java.time.Instant
import java.util.zip.ZipFile
import org.sqlite.Collation
import org.sqlite.SQLiteConfig
import org.sqlite.SQLiteConnection
import org.sqlite.SQLiteLimits
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ObjectNode

/** The file is not a package we can read. [code] goes to the app. */
class PackageError(val code: String, cause: Throwable? = null) : RuntimeException(code, cause, false, false)

data class AnkiDeck(val path: List<String>, val newPerDay: Int?, val reviewsPerDay: Int?)
data class AnkiNote(val id: Long, val guid: String, val type: Long, val tags: List<String>, val fields: List<String>)
/** [type] is 0 for new, 1 learning, 2 review and 3 relearning, [queue] is negative for paused cards. [due] depends on both. */
data class AnkiCard(val id: Long, val note: Long, val deck: Long, val ordinal: Int, val type: Int, val queue: Int, val due: Long, val days: Long,
                    val factor: Int, val reps: Int, val lapses: Int, val left: Int, val stability: Double?, val difficulty: Double?, val lastReview: Instant?)
/** [ease] is 0 for a change by hand. A positive [interval] is in days, a negative one in seconds. */
data class AnkiReview(val at: Instant, val ease: Int, val interval: Long, val factor: Int, val millis: Int, val type: Int)

/**
 * Reads .apkg and .colpkg files of every version. The file comes from anybody, so its size is limited while it is unpacked,
 * its database is opened for reading only and nothing in it is executed.
 */
class AnkiPackage private constructor(private val zip: ZipFile, private val version: Int, private val db: Connection, private val json: ObjectMapper,
                                      private val fileBytes: Long) : AutoCloseable {
    private val tables = rows("select name, sql from sqlite_master where type='table'") { it.getString(1) to it.getString(2).orEmpty() }.toMap()
    private val modern: Boolean
    /** The beginning of the day from which the due days of reviews are counted. */
    val created: Instant
    /** Note types in the JSON of the older format, whatever the version. */
    val types: Map<Long, ObjectNode>
    val decks: Map<Long, AnkiDeck>
    private val media: Map<String, String>
    val mediaNames: Set<String> get() = media.keys

    init {
        for (name in listOf("col", "notes", "cards", "revlog")) table(name)
        modern = "notetypes" in tables
        if (modern) for ((name, column) in listOf("notetypes" to "config", "fields" to "config", "templates" to "config", "decks" to "kind", "deck_config" to "config")) {
            table(name)
            // Unlike notes they are kept in memory.
            val (rows, bytes) = rows("select count(*), coalesce(sum(length($column)),0) from $name") { it.getLong(1) to it.getLong(2) }.single()
            if (rows > MAX_ROWS || bytes > VALUE_BYTES) throw PackageError("package_too_large")
        }
        created = rows("select crt from col") { Instant.ofEpochSecond(it.getLong(1)) }.firstOrNull() ?: broken()
        types = if (modern) modernTypes() else legacy("models").mapValues { (_, type) -> type as? ObjectNode ?: broken() }
        decks = if (modern) modernDecks() else legacyDecks()
        media = names()
    }

    private fun table(name: String) { if (tables[name]?.startsWith("CREATE TABLE", ignoreCase = true) != true) broken() }

    private fun <T> rows(sql: String, map: (ResultSet) -> T): List<T> = db.createStatement().use { it.executeQuery(sql).use { rs -> buildList { while (rs.next()) add(map(rs)) } } }
    private fun each(sql: String, action: (ResultSet) -> Unit) = db.createStatement().use { it.executeQuery(sql).use { rs -> while (rs.next()) action(rs) } }

    fun notes(action: (AnkiNote) -> Unit) = each("select id, guid, mid, tags, flds from notes order by id") { rs ->
        action(AnkiNote(rs.getLong(1), clean(rs.getString(2)), rs.getLong(3), clean(rs.getString(4)).split(' ', '\u3000').filter { it.isNotEmpty() },
            clean(rs.getString(5)).split('\u001f')))
    }

    fun cards(): List<AnkiCard> = rows("select id, nid, did, ord, type, queue, due, ivl, factor, reps, lapses, left, odue, odid, data from cards order by id") { rs ->
        // A card in a filtered deck remembers its own deck and date.
        val home = rs.getLong(14)
        val data = rs.getString(15).orEmpty().let { text -> if (text.startsWith("{")) runCatching { json.readTree(text) }.getOrNull() else null }
        fun number(name: String) = data?.path(name)?.takeIf { it.isNumber }?.asDouble()?.takeIf { it.isFinite() && it > 0 }
        AnkiCard(rs.getLong(1), rs.getLong(2), if (home != 0L) home else rs.getLong(3), rs.getInt(4), rs.getInt(5), rs.getInt(6),
            if (home != 0L && rs.getLong(13) != 0L) rs.getLong(13) else rs.getLong(7), rs.getLong(8), rs.getInt(9), rs.getInt(10), rs.getInt(11), rs.getInt(12),
            number("s"), number("d"), number("lrt")?.let { Instant.ofEpochSecond(it.toLong()) })
    }

    fun count(table: String): Long = rows("select count(*) from $table") { it.getLong(1) }.single()

    /** The answers of one card after another, in the order of the card ids. */
    fun reviews(action: (Long, List<AnkiReview>) -> Unit) {
        var card = 0L
        var list = mutableListOf<AnkiReview>()
        each("select cid, id, ease, ivl, factor, time, type from revlog order by cid, id") { rs ->
            if (rs.getLong(1) != card && list.isNotEmpty()) { action(card, list); list = mutableListOf() }
            card = rs.getLong(1)
            list += AnkiReview(Instant.ofEpochMilli(rs.getLong(2)), rs.getInt(3), rs.getLong(4), rs.getInt(5), rs.getInt(6), rs.getInt(7))
        }
        if (list.isNotEmpty()) action(card, list)
    }

    /** Null if the package names the file but does not hold it, or if it is too large. */
    fun media(name: String): ByteArray? {
        val entry = zip.getEntry(media[name] ?: return null) ?: return null
        val out = ByteArrayOutputStream()
        return try {
            zip.getInputStream(entry).use { raw -> copy(if (version >= 3) ZstdInputStream(raw) else raw, out, fileBytes, "media_too_large") }
            out.toByteArray()
        } catch (_: PackageError) { null } catch (_: IOException) { null }
    }

    private fun names(): Map<String, String> {
        val entry = zip.getEntry("media") ?: return emptyMap()
        val out = ByteArrayOutputStream()
        zip.getInputStream(entry).use { raw -> copy(if (version >= 3) ZstdInputStream(raw) else raw, out, NAMES_BYTES, "package_too_large") }
        val body = out.toByteArray()
        return if (version >= 3) Proto(body).messages(1, MAX_ROWS).withIndex().associate { (index, file) ->
            normal(file.text(1)) to (file.number(255)?.toString() ?: index.toString())
        } else if (body.isEmpty()) emptyMap() else json.readTree(body).properties().associate { (key, name) -> normal(name.asString("")) to key }
    }

    private fun legacy(column: String): Map<Long, JsonNode> = json.readTree(rows("select $column from col") { it.getString(1) }.first().also { if ("\\u0000" in it) broken() }).properties()
        .mapNotNull { (key, node) -> key.toLongOrNull()?.let { it to node } }.toMap()

    private fun legacyDecks(): Map<Long, AnkiDeck> {
        val options = legacy("dconf")
        return legacy("decks").mapValues { (_, deck) ->
            val chosen = options[deck.path("conf").asLong(0)]
            fun limit(kind: String) = chosen?.path(kind)?.path("perDay")?.takeIf { it.isNumber }?.asInt()
            AnkiDeck(path(deck.path("name").asString(""), "::"), limit("new"), limit("rev"))
        }
    }

    private fun modernDecks(): Map<Long, AnkiDeck> {
        // A number that is zero is left out of the message.
        val options = rows("select id, config from deck_config") { it.getLong(1) to Proto(it.getBytes(2) ?: ByteArray(0)) }.toMap()
        return rows("select id, name, kind from decks") { rs ->
            val normal = Proto(rs.getBytes(3) ?: ByteArray(0)).messages(1).firstOrNull()
            val chosen = normal?.number(1)?.let(options::get)
            rs.getLong(1) to AnkiDeck(path(rs.getString(2), "\u001f"), chosen?.let { (it.number(9) ?: 0).toInt() }, chosen?.let { (it.number(10) ?: 0).toInt() })
        }.toMap()
    }

    private fun path(name: String?, separator: String) = clean(name).split(separator).map { it.trim() }.filter { it.isNotEmpty() }

    /** Translates the messages of the newer format into the JSON of the older one, which an export needs anyway. */
    private fun modernTypes(): Map<Long, ObjectNode> {
        fun parts(table: String) = rows("select ntid, ord, name, config from $table") { Part(it.getLong(1), it.getInt(2), clean(it.getString(3)), Proto(it.getBytes(4) ?: ByteArray(0))) }
            .groupBy { it.type }.mapValues { (_, list) -> list.sortedBy { it.ordinal } }
        val fields = parts("fields")
        val templates = parts("templates")
        return rows("select id, name, mtime_secs, config from notetypes") { rs ->
            val id = rs.getLong(1)
            val config = Proto(rs.getBytes(4) ?: ByteArray(0))
            id to json.valueToTree<ObjectNode>(mapOf("id" to id, "name" to clean(rs.getString(2)), "type" to (config.number(1) ?: 0).toInt(), "mod" to rs.getLong(3), "usn" to -1,
                "sortf" to (config.number(2) ?: 0), "did" to null, "css" to config.text(3), "latexPre" to config.text(5), "latexPost" to config.text(6),
                "latexsvg" to (config.number(7) == 1L), "originalStockKind" to (config.number(9) ?: 0), "tags" to emptyList<String>(), "vers" to emptyList<String>(), "req" to emptyList<Any>(),
                "flds" to fields[id].orEmpty().map { (_, ordinal, name, field) -> mapOf("name" to name, "ord" to ordinal, "sticky" to (field.number(1) == 1L), "rtl" to (field.number(2) == 1L),
                    "font" to field.text(3).ifEmpty { "Arial" }, "size" to (field.number(4) ?: 20), "description" to field.text(5), "plainText" to (field.number(6) == 1L), "id" to field.number(9),
                    "collapsed" to (field.number(7) == 1L), "excludeFromSearch" to (field.number(8) == 1L), "tag" to field.number(10), "preventDeletion" to (field.number(11) == 1L), "media" to emptyList<String>()) },
                "tmpls" to templates[id].orEmpty().map { (_, ordinal, name, card) -> mapOf("name" to name, "ord" to ordinal, "qfmt" to card.text(1), "afmt" to card.text(2),
                    "bqfmt" to card.text(3), "bafmt" to card.text(4), "did" to null, "bfont" to card.text(6), "bsize" to (card.number(7) ?: 0), "id" to card.number(8)) }))
        }.toMap()
    }
    private data class Part(val type: Long, val ordinal: Int, val name: String, val config: Proto)

    override fun close() { db.use { zip.close() } }

    companion object {
        private const val NAMES_BYTES = 16L * 1024 * 1024
        /** One text or message in the database. */
        private const val VALUE_BYTES = 16 * 1024 * 1024
        private const val MAX_ROWS = 100_000

        /** [folder] takes the unpacked database and is deleted by the caller. */
        fun open(file: Path, folder: Path, json: ObjectMapper, databaseBytes: Long, fileBytes: Long): AnkiPackage {
            val zip = try { ZipFile(file.toFile()) } catch (_: IOException) { broken() }
            var db: Connection? = null
            try {
                val meta = zip.getEntry("meta")?.let { entry -> zip.getInputStream(entry).use { it.readNBytes(1024) } }
                val version = meta?.let { Proto(it).number(1)?.toInt() } ?: if (zip.getEntry("collection.anki21") != null) 2 else 1
                if (version !in 1..3) throw PackageError("unsupported_package")
                val entry = zip.getEntry(listOf("collection.anki2", "collection.anki21", "collection.anki21b")[version - 1]) ?: broken()
                val copy = folder.resolve("collection.db")
                Files.newOutputStream(copy).use { out -> zip.getInputStream(entry).use { raw -> copy(if (version == 3) ZstdInputStream(raw) else raw, out, databaseBytes, "package_too_large") } }
                val config = SQLiteConfig().apply { setReadOnly(true); enableLoadExtension(false) }
                db = DriverManager.getConnection("jdbc:sqlite:file:$copy?immutable=1", config.toProperties())
                (db as SQLiteConnection).setLimit(SQLiteLimits.SQLITE_LIMIT_LENGTH, VALUE_BYTES)
                // The newer format names this order of texts in its tables, and Anki brings it along.
                Collation.create(db, "unicase", object : Collation() { override fun xCompare(a: String, b: String) = a.compareTo(b, ignoreCase = true) })
                db.createStatement().use { it.execute("pragma trusted_schema=off"); it.execute("pragma cell_size_check=on") }
                return AnkiPackage(zip, version, db, json, fileBytes)
            } catch (error: Exception) {
                db?.close(); zip.close()
                when (error) { is SQLException, is IOException, is JacksonException, is IllegalArgumentException, is DateTimeException -> throw PackageError("invalid_package", error); else -> throw error }
            }
        }

        fun broken(): Nothing = throw PackageError("invalid_package")
        /** Names differ between systems in how they write accents. */
        fun normal(name: String): String = Normalizer.normalize(clean(name), Normalizer.Form.NFC)
        /** PostgreSQL stores no zero characters, and halves of a character cannot be written as UTF-8. */
        fun clean(text: String?): String = String(text.orEmpty().replace("\u0000", "").toByteArray(), Charsets.UTF_8)

        fun copy(from: InputStream, to: OutputStream, limit: Long, code: String): Long {
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val count = from.read(buffer)
                if (count < 0) return total
                total += count
                if (total > limit) throw PackageError(code)
                to.write(buffer, 0, count)
            }
        }
    }
}

/** The few parts of the protobuf encoding that the packages use: numbers, texts and nested messages. */
internal class Proto(private val bytes: ByteArray) {
    private val values = HashMap<Int, MutableList<Any>>()

    init {
        val input = ByteArrayInputStream(bytes)
        while (input.available() > 0) {
            val key = varint(input)
            val value: Any = when ((key and 7).toInt()) {
                0 -> varint(input)
                1 -> { take(input, 8); 0L }
                2 -> take(input, varint(input))
                5 -> { take(input, 4); 0L }
                else -> AnkiPackage.broken()
            }
            values.getOrPut((key ushr 3).toInt()) { mutableListOf() } += value
        }
    }

    fun number(field: Int): Long? = values[field]?.last() as? Long
    fun text(field: Int): String = (values[field]?.last() as? ByteArray)?.let { AnkiPackage.clean(String(it, Charsets.UTF_8)) }.orEmpty()
    fun messages(field: Int, limit: Int = 1_000): List<Proto> {
        val found = values[field].orEmpty()
        if (found.size > limit) throw PackageError("package_too_large")
        return found.filterIsInstance<ByteArray>().map(::Proto)
    }

    private fun take(input: InputStream, size: Long): ByteArray {
        if (size < 0 || size > input.available()) AnkiPackage.broken()
        return input.readNBytes(size.toInt())
    }
    private fun varint(input: InputStream): Long {
        var result = 0L
        for (shift in 0..63 step 7) {
            val byte = input.read()
            if (byte < 0) AnkiPackage.broken()
            result = result or ((byte and 0x7f).toLong() shl shift)
            if (byte and 0x80 == 0) return result
        }
        AnkiPackage.broken()
    }
}
