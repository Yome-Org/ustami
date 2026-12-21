package org.ustami

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.ObjectMapper
import tools.jackson.module.kotlin.jacksonObjectMapper

class RuleTests {
    private val json = ObjectMapper()
    private val skill = Skill("verb_order", "Порядок слов", "")
    private val task = WritingTask("t", 1, "Schreib.", listOf("Danke"), "informal")
    private fun accept(text: String, focus: Skill? = skill) = LetterReview.accept(json.readTree(text), task, "Hallo Nora,\nweil  ich muss arbeiten.", listOf(skill), focus, "m")

    @Test
    fun `quotes missing from the letter are not shown to the learner`() {
        val review = accept("""{"summary":"Ок","points":[{"covered":true,"quote":"Danke dir"}],"errors":[
            {"quote":"weil ich muss arbeiten","correction":"weil ich arbeiten muss","skill":"verb_order","explanation":"x"},
            {"quote":"ich habe gegeht","correction":"ich bin gegangen","skill":null,"explanation":"x"},
            {"quote":"Hallo Nora","correction":"Hallo  Nora","skill":null,"explanation":"x"}],
            "focus":{"status":"correct","quote":"weil ich Zeit habe","comment":"x"}}""")
        assertEquals(listOf("weil ich muss arbeiten"), review.errors.map { it.quote })
        assertNull(review.points.single().quote)
        assertEquals(false, review.points.single().covered)
        assertEquals("unconfirmed", review.points.single().status)
        fun point(json: String) = accept("""{"summary":"Ок","points":[$json],"errors":[]}""", null).points.single()
        assertEquals("missing", point("""{"covered":false,"quote":"Hallo Nora"}""").status)
        assertEquals("covered", point("""{"covered":true,"quote":"Hallo Nora, … ich muss arbeiten"}""").status)
        assertEquals("unconfirmed", point("""{"covered":true,"quote":"Hallo Nora … bis morgen"}""").status)
        assertEquals("not_observed", review.focus!!.status)
        assertFailsWith<IllegalStateException> { accept("""{"summary":"Ок","points":[],"errors":[]}""", null) }
    }

    @Test
    fun `next skill prefers mistakes that keep coming back`() {
        fun error(skill: String?) = LetterError("q", "c", skill, null, "")
        assertEquals("cases", LetterReview.nextSkill(listOf(error("tenses"), error("cases")), mapOf("cases" to 2)))
        assertEquals("tenses", LetterReview.nextSkill(listOf(error("tenses"), error("cases")), emptyMap()))
        assertNull(LetterReview.nextSkill(listOf(error(null)), mapOf("cases" to 5)))
    }

    @Test
    fun `a server reachable from outside needs an explicit choice about drafts`() {
        PublicContent("127.0.0.1", "none", "")
        PublicContent("0.0.0.0", "none", "true")
        assertFailsWith<IllegalStateException> { PublicContent("0.0.0.0", "none", "") }
        assertFailsWith<IllegalStateException> { PublicContent("127.0.0.1", "native", "") }
    }

    @Test
    fun `limiter refuses the request above the limit and names the time`() {
        val limiter = Limiter()
        repeat(3) { limiter.take("a", Limit(3, Duration.ofHours(1))) }
        val refusal = assertFailsWith<ApiError> { limiter.take("a", Limit(3, Duration.ofHours(1))) }
        assertEquals("rate_limited", refusal.code)
        assertEquals(true, refusal.retryAt != null)
        limiter.take("b", Limit(3, Duration.ofHours(1)))
    }

    @Test
    fun `migration keeps sessions, reviews and repeated letters of the previous version`() {
        postgres.createConnection("").use { it.createStatement().execute("create database legacy") }
        val source = DriverManagerDataSource(postgres.jdbcUrl.replace("/${postgres.databaseName}", "/legacy"), postgres.username, postgres.password)
        Flyway.configure().dataSource(source).target("4").load().migrate()
        val db = JdbcClient.create(source)
        db.sql("""insert into attempt(id,learner,mode,step,result,submitted_at,practiced_at,retested_at,retest,feedback,skill) values
            ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000aa','mock',2,'{}',now(),now(),now(),'Lieber Paul','Разбор','register')""").update()
        db.sql("insert into feedback_call(attempt_id,duration_ms,success,model) values('00000000-0000-0000-0000-000000000001',5,true,'m')").update()
        Flyway.configure().dataSource(source).load().migrate()
        val learner = Sessions(db, "", "").learner("Bearer 00000000-0000-0000-0000-0000000000aa")
        val tx = TransactionTemplate(DataSourceTransactionManager(source))
        val archive = AudioArchive(db, Catalog(jacksonObjectMapper(), "../../content", false), tx)
        val history = Attempts(db, json, archive).history(learner)
        assertEquals(2, history.size)
        assertEquals("Lieber Paul", history.single { it.mode == "schreiben" }.letter)
        assertEquals("Разбор", history.single { it.mode == "mock" }.review!!.path("summary").asString())
        assertEquals(listOf("treffen-im-park"), db.sql("select task from attempt_task where type='writing' and opened_at is not null").query(String::class.java).list())
        assertEquals("done", db.sql("select status from ai_call").query(String::class.java).single())
    }
}
