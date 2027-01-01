package org.ustami

import java.sql.ResultSet
import java.time.DateTimeException
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.random.Random
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.*

/** The learner's day. It ends at four in the morning, as in Anki, so that studying past midnight still belongs to the evening. */
class StudyDay(val zone: ZoneId, val now: OffsetDateTime) {
    /** By the clock on the wall: the night in which the clocks change is an hour shorter or longer. */
    fun day(at: OffsetDateTime): LocalDate = at.atZoneSameInstant(zone).toLocalDateTime().minusHours(NIGHT).toLocalDate()
    /** The beginning of the day that is [days] away from today. */
    fun start(days: Long = 0): OffsetDateTime = day(now).plusDays(days).atTime(LocalTime.of(NIGHT.toInt(), 0)).atZone(zone).toOffsetDateTime()
    fun since(earlier: OffsetDateTime): Long = maxOf(0, ChronoUnit.DAYS.between(day(earlier), day(now)))

    companion object {
        private const val NIGHT = 4L
        fun of(zone: String, now: OffsetDateTime = OffsetDateTime.now(ZoneOffset.UTC)) =
            StudyDay(try { ZoneId.of(zone) } catch (_: DateTimeException) { invalid("invalid_zone") }, now)
    }
}

data class Deck(val id: UUID, val parent: UUID?, val name: String, val newPerDay: Int, val reviewsPerDay: Int)
/** [new] and [review] respect the daily limits of the deck, [total] does not. Subdecks are included. */
data class DeckCounts(val new: Long, val learning: Long, val review: Long, val total: Long)
data class Card(val id: UUID, val note: Note, val deck: UUID, val ordinal: Int, val memory: Memory, val due: OffsetDateTime?, val lastReview: OffsetDateTime?,
                val reps: Int, val lapses: Int, val suspended: Boolean)

@Component
class Decks(private val db: JdbcClient, private val notes: Notes) {
    fun all(learner: UUID): List<Deck> = db.sql("select * from deck where learner=:learner order by lower(name), created_at").param("learner", learner)
        .query { rs, _ -> Deck(rs.getObject("id", UUID::class.java), rs.getObject("parent_id", UUID::class.java), rs.getString("name"), rs.getInt("new_per_day"), rs.getInt("reviews_per_day")) }.list()

    fun require(id: UUID, learner: UUID): Deck = all(learner).find { it.id == id } ?: missing()

    /** The decks of one learner change one at a time, so two moves cannot close a circle. */
    fun lock(learner: UUID) {
        db.sql("select 1 from pg_advisory_xact_lock(hashtextextended(:learner, 4))").param("learner", learner.toString()).query(Int::class.javaObjectType).single()
    }

    @Transactional
    fun create(learner: UUID, id: UUID, name: String, parent: UUID?): Deck {
        lock(learner)
        val decks = all(learner)
        decks.find { it.id == id }?.let { return it }
        if (decks.size >= MAX_DECKS) invalid("too_many_decks")
        if (parent != null && path(decks, parent).size >= MAX_DEPTH) invalid("invalid_parent")
        val added = db.sql("insert into deck(id,learner,parent_id,name) values(:id,:learner,:parent,:name) on conflict do nothing")
            .param("id", id).param("learner", learner).param("parent", parent).param("name", name(name)).update()
        if (added == 0) missing()
        return require(id, learner)
    }

    @Transactional
    fun change(learner: UUID, id: UUID, change: DeckChange): Deck {
        lock(learner)
        val decks = all(learner)
        val deck = decks.find { it.id == id } ?: missing()
        val parent = if (change.top) null else change.parent ?: deck.parent
        if (parent != null && parent != deck.parent) {
            val above = path(decks, parent)
            if (id in above || above.size + height(decks, id) > MAX_DEPTH) invalid("invalid_parent")
        }
        val limits = listOf(change.new_per_day ?: deck.newPerDay, change.reviews_per_day ?: deck.reviewsPerDay)
        if (limits.any { it !in 0..9_999 }) invalid("invalid_limit")
        db.sql("update deck set name=:name, parent_id=:parent, new_per_day=:new, reviews_per_day=:reviews where id=:id")
            .param("name", change.name?.let(::name) ?: deck.name).param("parent", parent).param("new", limits[0]).param("reviews", limits[1]).param("id", id).update()
        return require(id, learner)
    }

    /** Deletes the deck with its subdecks and cards, and the notes that have no other card. */
    @Transactional
    fun delete(learner: UUID, id: UUID) {
        lock(learner)
        db.sql("delete from deck where id=:id and learner=:learner").param("id", id).param("learner", learner).update()
        dropEmptyNotes(learner)
    }

    /** Deletes one card with its answers. Other cards of its note stay, the note goes with its last card. */
    @Transactional
    fun deleteCard(learner: UUID, id: UUID) {
        lock(learner)
        db.sql("delete from card where id=:id and note_id in (select id from note where learner=:learner)").param("id", id).param("learner", learner).update()
        dropEmptyNotes(learner)
    }

    private fun dropEmptyNotes(learner: UUID) {
        db.sql("delete from note where learner=:learner and not exists(select 1 from card where note_id=note.id)").param("learner", learner).update()
        db.dropUnusedImports(learner)
    }

    /**
     * The decks at these paths. Missing ones are created with everything above them. Names match as in Anki, without regard to case.
     * [limits] gives new cards and reviews a day for a new deck. The caller holds the [lock].
     */
    fun open(learner: UUID, paths: Collection<List<String>>, limits: (List<String>) -> Pair<Int?, Int?>): Map<List<String>, UUID> {
        val known = all(learner).associateTo(HashMap()) { (it.parent to it.name.lowercase()) to it.id }
        return paths.associateWith { path ->
            var parent: UUID? = null
            // Levels below the deepest one join it.
            path.take(MAX_DEPTH).forEachIndexed { level, raw ->
                val name = raw.take(100).trim()
                parent = known.getOrPut(parent to name.lowercase()) {
                    if (known.size >= MAX_DECKS) invalid("too_many_decks")
                    val (new, reviews) = limits(path.take(level + 1))
                    UUID.randomUUID().also { id ->
                        db.sql("insert into deck(id,learner,parent_id,name,new_per_day,reviews_per_day) values(:id,:learner,:parent,:name,:new,:reviews)")
                            .param("id", id).param("learner", learner).param("parent", parent).param("name", name)
                            .param("new", (new ?: 20).coerceIn(0, 9_999)).param("reviews", (reviews ?: 200).coerceIn(0, 9_999)).update()
                    }
                }
            }
            parent!!
        }
    }

    private fun name(raw: String) = raw.trim().also { if (it.isEmpty() || it.length > 100) invalid("invalid_name") }
    /** The deck and everything above it. */
    private fun path(decks: List<Deck>, id: UUID): List<UUID> {
        val byId = decks.associateBy { it.id }
        return generateSequence(byId[id] ?: missing()) { deck -> deck.parent?.let(byId::get) }.map { it.id }.toList()
    }
    private fun height(decks: List<Deck>, id: UUID): Int = 1 + (decks.filter { it.parent == id }.maxOfOrNull { height(decks, it.id) } ?: 0)
    fun tree(decks: List<Deck>, id: UUID): List<UUID> = listOf(id) + decks.filter { it.parent == id }.flatMap { tree(decks, it.id) }

    fun counts(learner: UUID, decks: List<Deck>, day: StudyDay): Map<UUID, DeckCounts> {
        val waiting = db.sql("""select deck_id, count(*) filter (where state='new' and not suspended),
            count(*) filter (where state in ('learning','relearning') and not suspended and due<=:soon),
            count(*) filter (where state='review' and not suspended and due<=:now), count(*)
            from card where deck_id in (select id from deck where learner=:learner) group by deck_id""")
            .param("learner", learner).param("soon", day.now.plus(AHEAD)).param("now", day.now)
            .query { rs, _ -> rs.getObject(1, UUID::class.java) to DeckCounts(rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5)) }.list().toMap()
        val done = db.sql("""select card.deck_id, count(*) filter (where answer.state='new'), count(*) filter (where answer.state='review')
            from card_review answer join card on card.id=answer.card_id join deck on deck.id=card.deck_id
            where deck.learner=:learner and answer.reviewed_at>=:today group by card.deck_id""")
            .param("learner", learner).param("today", day.start())
            .query { rs, _ -> rs.getObject(1, UUID::class.java) to (rs.getLong(2) to rs.getLong(3)) }.list().toMap()
        return decks.associate { deck ->
            val tree = tree(decks, deck.id)
            val own = tree.mapNotNull(waiting::get)
            val today = tree.mapNotNull(done::get)
            deck.id to DeckCounts(minOf(own.sumOf { it.new }, maxOf(0, deck.newPerDay - today.sumOf { it.first })), own.sumOf { it.learning },
                minOf(own.sumOf { it.review }, maxOf(0, deck.reviewsPerDay - today.sumOf { it.second })), own.sumOf { it.total })
        }
    }

    /** The next cards: learning steps that are due, then reviews, then new cards. Steps due soon come early once nothing else is left. */
    fun queue(learner: UUID, id: UUID, day: StudyDay): Pair<DeckCounts, List<Card>> {
        val decks = all(learner)
        if (decks.none { it.id == id }) missing()
        val counts = counts(learner, decks, day).getValue(id)
        val tree = tree(decks, id)
        fun take(where: String, order: String, limit: Long) = if (limit <= 0) emptyList() else
            db.sql("$CARD where card.deck_id in (:tree) and not suspended and $where order by $order limit :limit")
                .param("tree", tree).param("limit", minOf(limit, QUEUE)).let { if (":at" in where) it.param("at", day.now) else it }.query { rs, _ -> card(rs) }.list()
        val steps = "state in ('learning','relearning') and due<=:at"
        val cards = take(steps, "due", QUEUE) + take("state='review' and due<=:at", "due, card.id", counts.review) +
            take("state='new'", "note.created_at, note.position, card.ordinal, card.id", counts.new)
        return counts to cards.ifEmpty { take("$steps + interval '${AHEAD.toMinutes()} minutes'", "due", QUEUE) }.take(QUEUE.toInt())
    }

    /** The cards of a deck with its subdecks for browsing. [query] is looked up in every text of the note. */
    fun browse(learner: UUID, id: UUID, query: String, offset: Int): List<Card> {
        val decks = all(learner)
        if (decks.none { it.id == id }) missing()
        val pattern = "%" + query.trim().replace(Regex("([\\\\%_])"), "\\\\$1") + "%"
        return db.sql("""$CARD where card.deck_id in (:tree) and (exists(select 1 from jsonb_path_query(note.content, 'strict $.** ? (@.type() == "string")') value
            where value #>> '{}' ilike :pattern) or exists(select 1 from unnest(note.tags) tag where tag ilike :pattern))
            order by note.created_at desc, note.position, card.ordinal, card.id limit $PAGE offset :offset""")
            .param("tree", tree(decks, id)).param("pattern", pattern).param("offset", maxOf(0, offset)).query { rs, _ -> card(rs) }.list()
    }

    fun card(id: UUID, learner: UUID, lock: Boolean = false): Card =
        db.sql("$CARD where card.id=:id and note.learner=:learner" + if (lock) " for update of card" else "")
            .param("id", id).param("learner", learner).query { rs, _ -> card(rs) }.optional().orElseThrow { ApiError(HttpStatus.NOT_FOUND, "not_found") }

    @Transactional
    fun move(learner: UUID, id: UUID, deck: UUID?, suspended: Boolean?): Card {
        val card = card(id, learner, lock = true)
        deck?.let { require(it, learner) }
        db.sql("update card set deck_id=:deck, suspended=:suspended where id=:id")
            .param("deck", deck ?: card.deck).param("suspended", suspended ?: card.suspended).param("id", id).update()
        return card(id, learner)
    }

    /** What each answer would do now. The spread is fixed for the card and its answer number, so the promise is kept. */
    fun outcome(card: Card, rating: Int, day: StudyDay): Scheduled = Fsrs.next(card.memory, rating, card.lastReview?.let(day::since),
        Random(card.id.mostSignificantBits xor card.id.leastSignificantBits xor card.reps.toLong()))

    /** A repeated [answer] changes nothing. [reps] tells an answer to a card that another device has already moved on. */
    @Transactional
    fun review(learner: UUID, id: UUID, answer: Answer, day: StudyDay): Card {
        val card = card(id, learner, lock = true)
        db.sql("select card_id from card_review where id=:id").param("id", answer.id).query(UUID::class.java).optional().orElse(null)
            ?.let { return if (it == id) card else invalid("invalid_answer") }
        if (answer.rating !in Fsrs.AGAIN..Fsrs.EASY) invalid("invalid_answer")
        if (answer.reps != card.reps) throw ApiError(HttpStatus.CONFLICT, "card_changed")
        val next = outcome(card, answer.rating, day)
        val due = next.days?.let(day::start) ?: day.now.plus(next.wait)
        val memory = next.memory
        db.sql("""insert into card_review(id,card_id,rating,state,elapsed_days,stability,difficulty,due,duration_ms,reviewed_at)
            values(:id,:card,:rating,:state,:elapsed,:stability,:difficulty,:due,:duration,:now)""")
            .param("id", answer.id).param("card", id).param("rating", answer.rating).param("state", card.memory.state)
            .param("elapsed", card.lastReview?.let(day::since)?.toInt()).param("stability", memory.stability).param("difficulty", memory.difficulty)
            .param("due", due).param("duration", answer.duration_ms?.coerceIn(0, 600_000)).param("now", day.now).update()
        db.sql("""update card set state=:state, step=:step, stability=:stability, difficulty=:difficulty, due=:due, last_review=:now,
            reps=reps+1, lapses=lapses+:lapse where id=:id""")
            .param("state", memory.state).param("step", memory.step).param("stability", memory.stability).param("difficulty", memory.difficulty)
            .param("due", due).param("now", day.now).param("lapse", if (card.memory.state == "review" && answer.rating == Fsrs.AGAIN) 1 else 0).param("id", id).update()
        return card(id, learner)
    }

    private fun card(rs: ResultSet) = Card(rs.getObject("card_id", UUID::class.java), notes.map(rs), rs.getObject("deck_id", UUID::class.java), rs.getInt("ordinal"),
        Memory(rs.getString("state"), rs.getObject("step") as Int?, rs.getObject("stability") as Double?, rs.getObject("difficulty") as Double?),
        rs.getObject("due", OffsetDateTime::class.java), rs.getObject("last_review", OffsetDateTime::class.java), rs.getInt("reps"), rs.getInt("lapses"), rs.getBoolean("suspended"))

    companion object {
        const val MAX_NOTES = 50_000
        const val PAGE = 50
        private const val MAX_DECKS = 500
        private const val MAX_DEPTH = 10
        private const val QUEUE = 20L
        private val AHEAD: Duration = Duration.ofMinutes(20)
        private const val CARD = """select note.*, card.id as card_id, card.deck_id, card.ordinal, card.state, card.step, card.stability, card.difficulty, card.due,
            card.last_review, card.reps, card.lapses, card.suspended from card join note on note.id=card.note_id"""
    }
}

data class NewDeck(val id: UUID, val name: String = "", val parent: UUID? = null)
/** An absent field stays as it is. [top] moves the deck to the top level. */
data class DeckChange(val name: String? = null, val parent: UUID? = null, val top: Boolean = false, val new_per_day: Int? = null, val reviews_per_day: Int? = null)
data class CardChange(val deck: UUID? = null, val suspended: Boolean? = null)
data class Answer(val id: UUID, val rating: Int = 0, val reps: Int = -1, val duration_ms: Int? = null)

/** zone is the IANA time zone of the device. It decides when the study day begins. */
@RestController
class DeckController(private val sessions: Sessions, private val decks: Decks, private val notes: Notes, private val pages: AnkiPages, private val anki: AnkiSettings) {
    @GetMapping("/api/decks")
    fun list(@RequestHeader("Authorization", required = false) auth: String?, @RequestParam(defaultValue = "UTC") zone: String): Map<String, Any?> {
        val learner = sessions.learner(auth)
        val all = decks.all(learner)
        val counts = decks.counts(learner, all, StudyDay.of(zone))
        return mapOf("decks" to all.map { view(it) + ("counts" to counts.getValue(it.id)) }, "package_bytes" to anki.packageBytes)
    }

    @PostMapping("/api/decks")
    @Transactional
    fun create(@RequestHeader("Authorization", required = false) auth: String?, @RequestBody deck: NewDeck) =
        view(decks.create(sessions.writer(auth), deck.id, deck.name, deck.parent))

    @PatchMapping("/api/decks/{id}")
    fun change(@PathVariable id: UUID, @RequestHeader("Authorization", required = false) auth: String?, @RequestBody change: DeckChange) =
        view(decks.change(sessions.learner(auth), id, change))

    @DeleteMapping("/api/decks/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@PathVariable id: UUID, @RequestHeader("Authorization", required = false) auth: String?) = decks.delete(sessions.learner(auth), id)

    @GetMapping("/api/decks/{id}/cards")
    fun browse(@PathVariable id: UUID, @RequestHeader("Authorization", required = false) auth: String?,
               @RequestParam(defaultValue = "") query: String, @RequestParam(defaultValue = "0") offset: Int): Map<String, Any?> {
        val cards = decks.browse(sessions.learner(auth), id, query, offset)
        return mapOf("cards" to view(cards), "next_offset" to (offset + cards.size).takeIf { cards.size == Decks.PAGE })
    }

    @GetMapping("/api/decks/{id}/queue")
    fun queue(@PathVariable id: UUID, @RequestHeader("Authorization", required = false) auth: String?, @RequestParam(defaultValue = "UTC") zone: String): Map<String, Any?> {
        val day = StudyDay.of(zone)
        val (counts, cards) = decks.queue(sessions.learner(auth), id, day)
        return mapOf("counts" to counts, "cards" to cards.zip(view(cards)) { card, view -> view + ("answers" to (Fsrs.AGAIN..Fsrs.EASY).map { rating ->
            val next = decks.outcome(card, rating, day)
            mapOf("rating" to rating, "minutes" to next.wait?.let { it.toSeconds() / 60.0 }, "days" to next.days)
        }) })
    }

    @PostMapping("/api/cards/{id}/reviews")
    fun review(@PathVariable id: UUID, @RequestHeader("Authorization", required = false) auth: String?, @RequestParam(defaultValue = "UTC") zone: String, @RequestBody answer: Answer) =
        view(listOf(decks.review(sessions.learner(auth), id, answer, StudyDay.of(zone)))).single()

    @PatchMapping("/api/cards/{id}")
    fun move(@PathVariable id: UUID, @RequestHeader("Authorization", required = false) auth: String?, @RequestBody change: CardChange) =
        view(listOf(decks.move(sessions.learner(auth), id, change.deck, change.suspended))).single()

    @DeleteMapping("/api/cards/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteCard(@PathVariable id: UUID, @RequestHeader("Authorization", required = false) auth: String?) = decks.deleteCard(sessions.learner(auth), id)

    private fun view(deck: Deck): Map<String, Any?> = mapOf("id" to deck.id, "parent" to deck.parent, "name" to deck.name,
        "new_per_day" to deck.newPerDay, "reviews_per_day" to deck.reviewsPerDay)

    /** An imported card comes with its two sides as [AnkiPages] shows them. */
    private fun view(cards: List<Card>): List<Map<String, Any?>> {
        val pages = pages.of(cards)
        return cards.map { card ->
            mapOf("id" to card.id, "deck" to card.deck, "note" to notes.view(card.note), "page" to pages[card.id], "state" to card.memory.state,
                "due" to card.due?.toInstant()?.toString(), "reps" to card.reps, "lapses" to card.lapses, "suspended" to card.suspended)
        }
    }
}
