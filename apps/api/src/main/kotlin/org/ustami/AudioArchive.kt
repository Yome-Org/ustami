package org.ustami

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import org.springframework.beans.factory.DisposableBean
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

/**
 * A URL with a hash keeps working after a file in the catalog is replaced or removed.
 * Requests read a copy on disk: a recording of several megabytes must not take memory for every download.
 */
@Component
@DependsOnDatabaseInitialization
class AudioArchive(private val db: JdbcClient, private val catalog: Catalog, tx: TransactionTemplate) : DisposableBean {
    private val folder = lazy { Files.createTempDirectory("ustami-audio") }
    private val copies: Path by folder

    private val current: Map<String, Map<String, String>> = tx.execute {
        catalog.exams.mapValues { (id, exam) ->
            val tracks = exam.audio.listFiles { file -> file.isFile && file.extension == "m4a" }.orEmpty().associate { file ->
                val body = file.readBytes()
                val hash = sha256(body)
                if (!stored(hash)) db.sql("insert into audio_asset(hash,body) values(:hash,:body) on conflict do nothing")
                    .param("hash", hash).param("body", body).update()
                db.sql("insert into audio_alias(exam,name,hash) values(:exam,:name,:hash) on conflict do nothing")
                    .param("exam", id).param("name", file.name).param("hash", hash).update()
                file.name to hash
            }
            val references = sequenceOf(exam.info.sound_check) +
                exam.tasks.values.asSequence().flatten().map(Task::audio) +
                exam.drills.asSequence().flatMap { drill -> drill.parts.asSequence().map(Part::audio) }
            references.filterNotNull().forEach { check(it in tracks) { "Missing audio for $id: $it. Run node tools/media.mjs fetch" } }
            tracks
        }.also {
            val missing = db.sql("""select active.exam, part->>'audio' as name
                from (select distinct exam, content_hash from attempt where submitted_at is null) active
                join content_snapshot snapshot on snapshot.hash=active.content_hash
                cross join lateral jsonb_array_elements(snapshot.body) block
                cross join lateral jsonb_array_elements(block->'parts') part
                left join audio_alias alias on alias.exam=active.exam and alias.name=part->>'audio'
                where part->>'audio' is not null and part->>'audioHash' is null and alias.hash is null limit 1""")
                .query { row, _ -> "${row.getString("exam")}/${row.getString("name")}" }.optional()
            check(missing.isEmpty) { "Original audio missing for an unfinished attempt: ${missing.get()}" }
        }
    }

    fun hash(exam: String, name: String): String = current.getValue(exam).getValue(name)

    /** The catalog file with this recording or a later edition of the same speech, or nothing once other words have replaced it. */
    fun name(exam: String, hash: String): String? = current[exam]?.entries?.find { it.value == hash }?.key ?: catalog.sameSpeech(exam, hash)

    /** The first request unloads the recording from the database, later ones read the file. If the temporary folder is cleaned, the copy reappears. */
    fun file(hash: String): Path {
        val copy = copies.resolve("$hash.m4a")
        if (!Files.exists(copy)) synchronized(this) { if (!Files.exists(copy)) unload(hash, copy) }
        return copy
    }

    private fun unload(hash: String, copy: Path) {
        val body = db.sql("select body from audio_asset where hash=:hash").param("hash", hash)
            .query { row, _ -> row.getBytes("body") }.optional().orElseThrow { notFound() }
        Files.createDirectories(copies)
        val draft = Files.createTempFile(copies, hash, ".part")
        Files.write(draft, body)
        Files.move(draft, copy, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun stored(hash: String): Boolean =
        db.sql("select exists(select 1 from audio_asset where hash=:hash)").param("hash", hash).query(Boolean::class.javaObjectType).single()

    override fun destroy() { if (folder.isInitialized()) copies.toFile().deleteRecursively() }

    fun legacyHash(exam: String, name: String): String = findLegacyHash(exam, name) ?: throw notFound()

    fun findLegacyHash(exam: String, name: String): String? = db.sql("select hash from audio_alias where exam=:exam and name=:name")
        .param("exam", exam).param("name", name).query(String::class.java).optional().orElse(null)

    private fun notFound() = ApiError(HttpStatus.NOT_FOUND, "not_found")
}
