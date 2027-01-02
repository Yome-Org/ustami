package org.ustami.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.json.JSONObject

/** How a text looks on the exam paper: newspaper headlines, an article, classified ads or a letter. */
enum class ReadingPrint { HEADLINES, ARTICLE, CLASSIFIEDS, PLAIN }

/** Exam items carry the part type. The original snapshots and the results only have the German part label. */
val JSONObject.readingPrint: ReadingPrint get() {
    val item = objects(optJSONArray("items")).firstOrNull()?.getString("id").orEmpty()
    val label = optString("label")
    return when {
        item.startsWith("lesen-1-") || label == "Lesen 1" -> ReadingPrint.HEADLINES
        item.startsWith("lesen-2-") || label == "Lesen 2" -> ReadingPrint.ARTICLE
        item.startsWith("lesen-3-") || label == "Lesen 3" -> ReadingPrint.CLASSIFIEDS
        else -> ReadingPrint.PLAIN
    }
}

const val NO_AD = "Keine Anzeige"

data class Clipping(val letter: String, val text: String) {
    companion object {
        private val start = Regex("""([A-Z])\. (.+)""", RegexOption.DOT_MATCHES_ALL)

        /** The short texts of Lesen 1. Another format stays readable as a whole. */
        fun parse(passage: String): List<Clipping>? {
            val texts = passage.trim().split(Regex("""\n\s*\n""")).map { start.matchEntire(it.trim()) ?: return null }
                .map { Clipping(it.groupValues[1], it.groupValues[2]) }
            return texts.takeIf { it.map(Clipping::letter) == letters(it.size) }
        }
    }
}

data class ClassifiedAd(val id: String, val headline: String, val details: String) {
    companion object {
        /** A result has the text without the questions, so there the ads only have to be lettered in order. */
        fun parse(passage: String, options: List<String>?): List<ClassifiedAd>? {
            val lines = passage.lines().filter { it.isNotBlank() }
            val ads = lines.map { line ->
                val id = line.substringBefore(" · ", "")
                val text = line.substringAfter(" · ").trim()
                if (id.isEmpty() || text.isEmpty()) return null
                val end = headlineEnd(text)
                ClassifiedAd(id, text.take(end).trim(), text.drop(end).trim())
            }
            val expected = options?.filter { it != NO_AD } ?: letters(ads.size)
            return ads.takeIf { it.isNotEmpty() && it.map(ClassifiedAd::id) == expected }
        }

        private val sentenceEnd = Regex("""[.!?](?=\s)""")
        private val abbreviation = Regex("""(^|\s)(Dr|Prof|Nr|Tel|Str|St|ca|bzw|inkl|max|min)\.$""")
        /** "ab 1. Juni" and "bis zur 10. Klasse" go on, while "Kinder von 4 bis 10. Spiele" is a new sentence. */
        private val ordinal = Regex("""\d\.$""")
        private val afterOrdinal = Regex("""\s+(Januar|Februar|März|April|Mai|Juni|Juli|August|September|Oktober|November|Dezember|Klasse|Stock|Etage|Geburtstag)\b.*""")

        /** The first sentence is the headline. When it is the whole ad, the words before a colon are. */
        private fun headlineEnd(text: String): Int {
            val end = sentenceEnd.findAll(text).map { it.range.last + 1 }.firstOrNull { end ->
                val head = text.take(end)
                !abbreviation.containsMatchIn(head) && !(ordinal.containsMatchIn(head) && afterOrdinal.matches(text.drop(end).substringBefore('\n')))
            } ?: text.length
            val colon = text.indexOf(": ").takeIf { it in 1 until end } ?: return end
            return if (text.drop(end).isBlank()) colon + 1 else end
        }
    }
}

private fun letters(count: Int) = ('A'..'Z').take(count).map(Char::toString)

private val ColorScheme.isDark get() = background.luminance() < 0.5f
val ColorScheme.printPaper get() = if (isDark) Color(0xFF292926) else Color(0xFFF7F4EA)
val ColorScheme.printInk get() = if (isDark) Color(0xFFEBE8DE) else Color(0xFF292924)

private val condensed = FontFamily(
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Medium), Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Bold))
/** The texts are German whatever the language of the app is, and narrow columns need its hyphenation. */
private val german = LocaleList("de")
internal fun TextStyle.print() = copy(localeList = german, hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph)
/** A headline keeps its words whole. In a narrow card only the ones that cannot fit a line are divided. */
@Composable
private fun TextStyle.printTitle(narrow: String? = null): TextStyle {
    val divides = narrow != null && narrow.split(' ').any { it.length * LocalDensity.current.fontScale > 15 }
    return copy(localeList = german, hyphens = if (divides) Hyphens.Auto else Hyphens.None, lineBreak = LineBreak.Heading)
}

/** The text of a part in the print it has in the exam. */
@Composable
fun ReadingMaterial(part: JSONObject, modifier: Modifier = Modifier) {
    val passage = part.text("passage") ?: return
    SelectionContainer(modifier) {
        when (part.readingPrint) {
            ReadingPrint.HEADLINES -> Clipping.parse(passage)?.let { Clippings(it) } ?: Letter(passage)
            ReadingPrint.CLASSIFIEDS -> ClassifiedAd.parse(passage, objects(part.optJSONArray("items")).firstOrNull()?.let { strings(it.getJSONArray("options")) })
                ?.let { Classifieds(it) } ?: Letter(passage)
            ReadingPrint.ARTICLE -> Article(passage)
            ReadingPrint.PLAIN -> Letter(passage)
        }
    }
}

@Composable
internal fun Sheet(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Surface(modifier.fillMaxWidth(),
    color = MaterialTheme.colorScheme.printPaper, contentColor = MaterialTheme.colorScheme.printInk,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.printInk.copy(alpha = 0.18f)), shadowElevation = 1.dp) { Column(Modifier.padding(16.dp), content = content) }

/** The short newspaper texts of Lesen 1, each cut out on its own. */
@Composable
private fun Clippings(texts: List<Clipping>) = Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    for (text in texts) Sheet {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Letter(text.letter, filled = true)
            Text(text.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge.print().copy(fontFamily = FontFamily.Serif))
        }
    }
}

/** The letter of a text or an ad, as the questions name it. */
@Composable
private fun Letter(letter: String, filled: Boolean) {
    val ink = MaterialTheme.colorScheme.printInk
    Box(Modifier.background(if (filled) ink else Color.Transparent).padding(horizontal = if (filled) 7.dp else 0.dp, vertical = 1.dp), Alignment.Center) {
        Text(letter, color = if (filled) MaterialTheme.colorScheme.printPaper else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold))
    }
}

/** The magazine article of Lesen 2. Its first paragraph is the headline. */
@Composable
private fun Article(passage: String) = Sheet {
    val paragraphs = passage.trim().split(Regex("""\n\s*\n"""))
    val headline = paragraphs.first().takeIf { paragraphs.size > 1 && it.length <= 80 }
    headline?.let {
        Text(it, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium.printTitle().copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold))
        HorizontalDivider(Modifier.padding(top = 10.dp, bottom = 12.dp), 2.dp, MaterialTheme.colorScheme.printInk)
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (paragraph in if (headline == null) paragraphs else paragraphs.drop(1))
            Text(paragraph, style = MaterialTheme.typography.bodyLarge.print().copy(fontFamily = FontFamily.Serif))
    }
}

private val gap = Regex("""\[\d+] ?_*""")

/** A letter or any other text. Its numbered gaps stand out, because the questions refer to them. */
@Composable
private fun Letter(passage: String) = Sheet {
    val accent = MaterialTheme.colorScheme.primary
    Text(buildAnnotatedString {
        append(passage)
        for (match in gap.findAll(passage)) addStyle(SpanStyle(accent, fontWeight = FontWeight.Bold), match.range.first, match.range.last + 1)
    }, style = MaterialTheme.typography.bodyLarge.print().copy(lineHeight = 1.6.em))
}

/** The headlines to choose from in Lesen 1, set like cuttings from different newspapers. */
@Composable
fun PrintedHeadline(text: String, index: Int, modifier: Modifier = Modifier) {
    val large = MaterialTheme.typography.titleLarge
    val style = when (index % 6) {
        0 -> large.copy(fontWeight = FontWeight.Black)
        1 -> large.copy(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
        2 -> large.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 23.sp)
        3 -> large.copy(fontFamily = condensed, fontWeight = FontWeight.Bold, fontSize = 24.sp)
        4 -> large.copy(fontFamily = condensed, fontWeight = FontWeight.Bold, fontSize = 18.sp, letterSpacing = 0.65.sp)
        else -> large.copy(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontWeight = FontWeight.SemiBold)
    }
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        Text(('a' + index).toString(), Modifier.alignByBaseline(), MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold))
        Text(text, Modifier.alignByBaseline().weight(1f).background(MaterialTheme.colorScheme.printPaper).padding(10.dp, 7.dp),
            MaterialTheme.colorScheme.printInk, style = style.printTitle())
    }
}

/** The classified ads of Lesen 3 in columns, like the page of a newspaper. */
@Composable
private fun Classifieds(ads: List<ClassifiedAd>) = BoxWithConstraints {
    val scale = LocalDensity.current.fontScale
    val columns = if (scale >= 1.6f) 1 else (maxWidth / (154.dp * scale + 12.dp)).toInt().coerceIn(1, 4)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        for (row in ads.withIndex().chunked(columns)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
            for ((index, ad) in row) ClassifiedCard(ad, AdDesign.entries[index % AdDesign.entries.size], Modifier.weight(1f).fillMaxHeight())
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

private enum class AdDesign { REVERSE, CENTERED, RULED, SERIF }

@Composable
private fun ClassifiedCard(ad: ClassifiedAd, design: AdDesign, modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.printInk
    val paper = MaterialTheme.colorScheme.printPaper
    val title = MaterialTheme.typography.titleMedium
    val reverse = design == AdDesign.REVERSE
    val align = if (design == AdDesign.CENTERED) TextAlign.Center else TextAlign.Start
    Column(modifier.testTag("ad-${ad.id}").semantics(mergeDescendants = true) {}, Arrangement.spacedBy(4.dp)) {
        Letter(ad.id, filled = false)
        Surface(Modifier.fillMaxWidth().weight(1f), color = paper, contentColor = ink, border = BorderStroke(1.dp, ink.copy(alpha = if (design == AdDesign.CENTERED) 0.35f else 0.8f))) {
            Column {
                Text(ad.headline, Modifier.fillMaxWidth().background(if (reverse) ink else Color.Transparent).padding(9.dp), if (reverse) paper else ink, textAlign = align, style = when (design) {
                    AdDesign.REVERSE -> title.copy(fontFamily = condensed, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    AdDesign.CENTERED -> title.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                    AdDesign.RULED -> title.copy(fontWeight = FontWeight.ExtraBold)
                    AdDesign.SERIF -> title.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
                }.printTitle(ad.headline))
                if (ad.details.isNotEmpty()) {
                    val ruled = design == AdDesign.RULED
                    if (ruled) HorizontalDivider(Modifier.padding(horizontal = 9.dp), 1.dp, ink)
                    Text(ad.details, Modifier.fillMaxWidth().padding(start = 9.dp, end = 9.dp, bottom = 9.dp, top = if (ruled || reverse) 7.dp else 0.dp),
                        textAlign = align, style = MaterialTheme.typography.bodyMedium.print())
                }
            }
        }
    }
}
