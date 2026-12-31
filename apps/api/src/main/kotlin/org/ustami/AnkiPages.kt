package org.ustami

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Entities
import org.jsoup.parser.Parser
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

/** Both sides of an imported card as safe HTML. [title] and [subtitle] are plain text for lists, sounds are names of media. */
data class AnkiPage(val title: String, val subtitle: String, val question: String, val answer: String, val css: String,
                    val question_sounds: List<String>, val answer_sounds: List<String>)

@Component
class AnkiPages(private val db: JdbcClient, private val json: ObjectMapper) {
    fun types(ids: Collection<UUID>): Map<UUID, JsonNode> = if (ids.isEmpty()) emptyMap() else
        db.sql("select id, source from note_type where id in (:ids)").param("ids", ids.distinct())
            .query { rs, _ -> rs.getObject(1, UUID::class.java) to json.readTree(rs.getString(2)) }.list().toMap()

    fun of(cards: List<Card>): Map<UUID, AnkiPage> {
        val types = types(cards.mapNotNull { it.note.type })
        return cards.mapNotNull { card -> types[card.note.type]?.let { card.id to AnkiTemplate.page(it, card.note.fields, card.ordinal, card.note.tags) } }.toMap()
    }
}

/**
 * Shows a card by its Anki template: fields, conditions, clozes and the usual filters. What needs JavaScript is left out,
 * and a side that is empty without it shows the fields instead. The HTML comes from strangers, so only harmless elements
 * stay, images lead to the media of the note and nothing else can be loaded.
 */
object AnkiTemplate {
    const val MEDIA = "ustami-media://note/"

    private sealed interface Part
    private data class Plain(val text: String) : Part
    private data class Field(val name: String, val filters: List<String>) : Part
    private data class Section(val name: String, val inverted: Boolean, val parts: List<Part>) : Part

    fun page(type: JsonNode, fields: List<String>, ordinal: Int, tags: List<String>): AnkiPage {
        val names = type.path("flds").values().map { it.path("name").asString("") }
        val cloze = type.path("type").asInt(0) == 1
        val template = type.path("tmpls").values().toList().let { list -> if (cloze) list.firstOrNull() else list.find { it.path("ord").asInt(0) == ordinal } }
        val values = names.mapIndexed { index, name -> name to fields.getOrElse(index) { "" } }.toMap() +
            mapOf("Tags" to Entities.escape(tags.joinToString(" ")), "Type" to Entities.escape(type.path("name").asString("")), "Card" to Entities.escape(template?.path("name")?.asString("").orEmpty()))
        val side = Side(values, ordinal + 1)

        val question = clean(side.render(template?.path("qfmt")?.asString("").orEmpty(), null))
        val answer = clean(side.render(template?.path("afmt")?.asString("").orEmpty(), withoutSounds(question.source)))
        val everything = lazy { clean(fields.filter(::filled).joinToString("<hr>") { side.cloze(it, answer = true, only = false, required = false) }) }
        val front = question.takeIf { it.visible } ?: clean(side.cloze(fields.firstOrNull(::filled).orEmpty(), answer = false, only = false, required = false))
        val back = answer.takeIf { it.visible } ?: everything.value

        // The field Anki sorts by describes the card in a list, the next filled one explains it.
        val sort = type.path("sortf").asInt(0)
        val plain = fields.map { text(side.cloze(it, answer = true, only = false, required = false)) }
        val title = plain.getOrNull(sort)?.ifEmpty { null } ?: plain.firstOrNull { it.isNotEmpty() } ?: "…"
        val css = (listOf(type.path("css").asString("")) + question.css + answer.css).distinct().joinToString("\n")
        return AnkiPage(title.take(200), plain.firstOrNull { it.isNotEmpty() && it != title }.orEmpty().take(300), front.html, back.html, styles(css), front.sounds, back.sounds)
    }

    /** Names of files that a text of a note, a template or a style mentions. */
    fun references(text: String): Set<String> = files(text).values.flatten().toSet()

    /** The mentioned files, each with the ways its name may be written. A name that a template fills from a field is none. */
    fun files(text: String): Map<String, Set<String>> = mentions(text).groupingBy { it.names.last() }.fold(emptySet()) { names, mention -> names + mention.names }

    /** Mentions files by other names. [other] gets the names that a mention may mean and returns the new one. */
    fun rename(text: String, other: (List<String>) -> String?): String {
        val out = StringBuilder()
        var at = 0
        for (mention in mentions(text).sortedBy { it.place.first }) {
            val name = other(mention.names) ?: continue
            if (mention.place.first < at) continue
            out.append(text, at, mention.place.first).append(written(name, text.substring(mention.place)))
            at = mention.place.last + 1
        }
        return out.append(text, at, text.length).toString()
    }
    /** The [name] as a text may contain it in place of [old]. Special characters stay plain only where the old text had them plain too. */
    private fun written(name: String, old: String) =
        if (file(name) == name && name.all { it.isLetterOrDigit() || it in "._-" || it in old }) name else encoded(name)

    /** Whether a note has this card: a template with the number, or a gap with it in the text. */
    fun has(type: JsonNode, fields: List<String>, ordinal: Int): Boolean =
        if (type.path("type").asInt(0) != 1) type.path("tmpls").values().any { it.path("ord").asInt(0) == ordinal }
        else fields.any { field -> gap.findAll(field).any { "${ordinal + 1}" in it.groupValues[1].split(',') } }
    private val gap = Regex("\\{\\{c([\\d,]{1,50})::")

    private class Mention(val place: IntRange, val names: List<String>)
    private fun mentions(text: String): List<Mention> {
        fun mention(place: IntRange) = text.substring(place).let { raw -> Mention(place, listOf(AnkiPackage.normal(raw), file(raw)).distinct()).takeIf { !remote(raw) && ":" !in raw && "{{" !in raw } }
        return (between(text, "[sound:", "]").map { it.first.first + "[sound:".length until it.first.last }.filter { !it.isEmpty() } +
            source.findAll(text).map { found -> found.groups.drop(1).firstNotNullOf { it }.range } + link.findAll(text).map { it.groups[1]!!.range }).mapNotNull(::mention).toList()
    }

    /** Everything between [open] and the next [close]. A regular expression would look for the end again at every beginning. */
    private fun between(text: String, open: String, close: String): Sequence<Pair<IntRange, String>> = generateSequence(0 to (null as Pair<IntRange, String>?)) { (at, _) ->
        val start = text.indexOf(open, at)
        val end = if (start < 0) -1 else text.indexOf(close, start + open.length)
        if (end < 0) null else end + close.length to (start until end + close.length to text.substring(start + open.length, end))
    }.mapNotNull { it.second }
    private fun without(text: String, open: String, close: String): String {
        val out = StringBuilder()
        var at = 0
        for ((range, _) in between(text, open, close)) { out.append(text, at, range.first); at = range.last + 1 }
        return out.append(text, at, text.length).toString()
    }
    private fun sounds(text: String) = between(text, "[sound:", "]").map { it.second }.filter { it.isNotEmpty() }

    // Every length has a bound, because a text can repeat a beginning that never ends.
    private val source = Regex("""(?i)<(?:img|audio|source|object)\b[^<>]*?\s(?:src|data)\s*=\s*(?:"([^"]{1,500})"|'([^']{1,500})'|([^\s>"']{1,500}))""")
    private val link = Regex("""(?i)url\(\s*['"]?([^'")]{1,300})['"]?\s*\)""")
    private val reading = Regex(" ?([^ >\\[\\]]{1,100})\\[([^\\]]{1,100})]")

    /** HTML writes special characters of a name in two ways. */
    private fun file(raw: String): String {
        val name = Parser.unescapeEntities(raw, true)
        return AnkiPackage.normal(runCatching { URLDecoder.decode(name.replace("+", "%2B"), Charsets.UTF_8) }.getOrDefault(name))
    }
    private fun encoded(name: String) = URLEncoder.encode(name, Charsets.UTF_8).replace("+", "%20")
    private fun address(name: String) = MEDIA + encoded(name)
    private fun remote(address: String) = Regex("(?i)^\\s*(?:[a-z][a-z0-9+.-]*:|//).*").matches(address)
    private fun styles(css: String) = link.replace(css) { found -> if (remote(found.groupValues[1])) "none" else "url(\"${address(file(found.groupValues[1]))}\")" }
        // The app writes the style between tags.
        .replace("<", "")

    private fun withoutSounds(text: String) = without(text, "[sound:", "]")
    private fun text(html: String): String = Jsoup.parseBodyFragment(withoutSounds(html)).text().trim()
    /** As in Anki, a field with nothing but line breaks is empty. */
    private fun filled(value: String) = value.replace(Regex("(?i)</?(?:br|div)\\s*/?>|&nbsp;"), "").isNotBlank()

    private class Clean(val source: String, val html: String, val css: List<String>, val sounds: List<String>, val visible: Boolean)

    private val safelist = Safelist.relaxed()
        .addTags("ruby", "rb", "rt", "rp", "rtc", "details", "summary", "hr", "font", "center", "s", "del", "ins", "mark", "kbd", "big", "tt", "bdi", "bdo",
            "section", "article", "header", "footer", "main", "aside", "figure", "figcaption", "wbr")
        .addAttributes(":all", "style", "class", "id", "dir", "lang", "align").addAttributes("font", "color", "size", "face").addAttributes("table", "border", "cellpadding", "cellspacing")
        .removeAttributes("a", "href").removeProtocols("img", "src", "http", "https").addProtocols("img", "src", MEDIA.substringBefore(':'))

    private fun clean(html: String): Clean {
        val sounds = sounds(html).map(::file).toList()
        val page = Jsoup.parseBodyFragment(withoutSounds(html))
        val css = page.select("style").map { it.data() }
        page.select("img").forEach { image -> image.attr("src").let { if (it.isEmpty() || remote(it)) image.removeAttr("src") else image.attr("src", address(file(it))) } }
        page.select("[style]").forEach { it.attr("style", styles(it.attr("style"))) }
        val safe = Cleaner(safelist).clean(page).outputSettings(Document.OutputSettings().prettyPrint(false))
        return Clean(html, safe.body().html(), css, sounds, sounds.isNotEmpty() || safe.body().hasText() || safe.select("img[src]").isNotEmpty())
    }

    private class Side(private val values: Map<String, String>, private val number: Int) {
        /** [front] is the rendered question while the answer is written. */
        fun render(template: String, front: String?): String {
            val parts = runCatching { parse(without(template, "<!--", "-->")) }.getOrNull() ?: return ""
            return StringBuilder().also { write(parts, front, it) }.toString()
        }

        private fun write(parts: List<Part>, front: String?, out: StringBuilder) {
            // A template can repeat a long field any number of times.
            for (part in parts) if (out.length < MAX_SIDE) when (part) {
                is Plain -> out.append(part.text)
                is Field -> out.append(value(part, front))
                is Section -> {
                    val shown = Regex("c(\\d+)").matchEntire(part.name)?.takeIf { part.name !in values }?.let { it.groupValues[1].toIntOrNull() == number } ?: filled(values[part.name].orEmpty())
                    if (shown != part.inverted) write(part.parts, front, out)
                }
            }
        }

        private fun value(field: Field, front: String?): String {
            if (field.name == "FrontSide") return front.orEmpty()
            val answer = front != null
            var value = values[field.name].orEmpty()
            // The answer that Anki lets you type is only shown.
            if ("type" in field.filters) return if (answer) (if ("cloze" in field.filters) cloze(value, answer = true, only = true) else value) else ""
            for (filter in field.filters.asReversed()) value = when {
                filter == "cloze" -> cloze(value, answer, only = false)
                filter == "cloze-only" -> cloze(value, answer, only = true)
                filter == "text" -> Entities.escape(AnkiTemplate.text(value))
                filter == "hint" -> if (filled(value)) "<details class=\"hint\"><summary>${Entities.escape(field.name)}</summary>$value</details>" else ""
                filter == "furigana" -> readings(value) { word, sound -> "<ruby>$word<rt>$sound</rt></ruby>" }
                filter == "kanji" -> readings(value) { word, _ -> word }
                filter == "kana" -> readings(value) { _, sound -> sound }
                filter.startsWith("tts") -> ""
                else -> value
            }
            return value
        }

        private fun readings(text: String, show: (String, String) -> String) = reading.replace(text) { found ->
            if (found.groupValues[2].startsWith("sound:")) found.value else show(found.groupValues[1], found.groupValues[2])
        }

        /** With [required] a text without this gap gives nothing, so that a card of a removed gap stays empty. */
        fun cloze(text: String, answer: Boolean, only: Boolean, required: Boolean = true): String {
            var found = false
            val answers = mutableListOf<String>()
            val out = StringBuilder()
            // One entry for every open gap: its numbers and the text inside it.
            val open = ArrayDeque<Pair<List<Int>, StringBuilder>>()
            var at = 0
            while (at < text.length) {
                val start = gap.matchAt(text, at)
                if (start != null && open.size < MAX_NESTED) {
                    open.addLast(start.groupValues[1].split(',').mapNotNull { it.toIntOrNull() } to StringBuilder())
                    at = start.range.last + 1
                } else if (open.isNotEmpty() && text.startsWith("}}", at)) {
                    val (numbers, inside) = open.removeLast()
                    val content = inside.toString().substringBefore("::")
                    val hint = inside.toString().substringAfter("::", "...")
                    val shown = if (number in numbers) {
                        found = true
                        answers += content
                        "<span class=\"cloze\">${if (answer) content else "[$hint]"}</span>"
                    } else "<span class=\"cloze-inactive\">$content</span>"
                    (open.lastOrNull()?.second ?: out).append(shown)
                    at += 2
                } else {
                    (open.lastOrNull()?.second ?: out).append(text[at])
                    at++
                }
            }
            // A gap that never closes is ordinary text.
            for ((numbers, inside) in open) out.append("{{c${numbers.joinToString(",")}::").append(inside)
            return when { required && !found -> ""; only -> if (answer) answers.joinToString(", ") else ""; else -> out.toString() }
        }

        private fun parse(template: String): List<Part> {
            val open = ArrayDeque<Pair<Section?, MutableList<Part>>>().apply { addLast(null to mutableListOf()) }
            var at = 0
            for ((range, text) in between(template, "{{", "}}")) {
                if (range.first > at) open.last().second += Plain(template.substring(at, range.first))
                at = range.last + 1
                val name = text.trim()
                when (name.firstOrNull()) {
                    null, '!' -> {}
                    '#', '^' -> open.also { require(it.size < MAX_SECTIONS) }.addLast(Section(name.drop(1).trim(), name[0] == '^', emptyList()) to mutableListOf())
                    '/' -> {
                        val (section, parts) = open.removeLast()
                        require(section != null && section.name == name.drop(1).trim())
                        open.last().second += section.copy(parts = parts)
                    }
                    else -> {
                        // A name can contain a colon itself.
                        val whole = name in values || name == "FrontSide"
                        val words = name.split(':')
                        open.last().second += if (whole) Field(name, emptyList()) else Field(words.last().trim(), words.dropLast(1).map { it.trim() })
                    }
                }
            }
            open.last().second += Plain(template.substring(at))
            return open.single().second
        }

        private companion object {
            const val MAX_NESTED = 8
            const val MAX_SECTIONS = 100
            const val MAX_SIDE = 500_000
            val gap = Regex("\\{\\{c([\\d,]{1,20})::")
        }
    }
}
