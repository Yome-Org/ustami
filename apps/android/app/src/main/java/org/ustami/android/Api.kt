package org.ustami.android

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.KeyStore
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class ApiError(val status: Int, val code: String, val retryAt: String?) : Exception(code)
class NoAddress : Exception()

/** The message for the learner, in the language of the app. */
fun describe(context: Context, failure: Throwable): String {
    if (failure is NoAddress) return context.getString(R.string.no_address)
    if (failure is IOException) return context.getString(R.string.no_connection)
    if (failure !is ApiError) return context.getString(R.string.action_failed)
    val until = failure.retryAt?.let(::local)?.let { context.getString(R.string.resets_at, it) }.orEmpty()
    return when (failure.code) {
        "session_expired", "session_required" -> context.getString(R.string.session_ended)
        "ai_unavailable" -> context.getString(R.string.ai_unavailable)
        "ai_busy" -> context.getString(R.string.ai_busy)
        "ai_in_progress" -> context.getString(R.string.ai_in_progress)
        "ai_failed" -> context.getString(R.string.ai_failed)
        "ai_daily_budget_exhausted" -> context.getString(R.string.ai_daily_budget, until)
        "ai_learner_limit" -> context.getString(R.string.ai_learner_limit, until)
        "rate_limited" -> context.getString(R.string.rate_limited, until)
        "no_readable_letter" -> context.getString(R.string.no_readable_letter)
        "invalid_photo", "photo_too_large" -> context.getString(R.string.invalid_photo)
        "content_unavailable" -> context.getString(R.string.content_unavailable)
        "not_found" -> context.getString(R.string.not_found)
        "writing_too_long" -> context.getString(R.string.writing_too_long)
        "empty_writing" -> context.getString(R.string.empty_writing)
        "invalid_email" -> context.getString(R.string.invalid_email)
        "code_invalid" -> context.getString(R.string.code_invalid)
        "code_expired" -> context.getString(R.string.code_expired)
        "code_already_sent" -> context.getString(R.string.code_already_sent)
        "mail_unavailable", "mail_failed", "mail_daily_limit" -> context.getString(R.string.mail_failed)
        else -> context.getString(R.string.server_code, failure.status)
    }
}

fun local(raw: String): String? = runCatching {
    OffsetDateTime.parse(raw).atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT))
}.getOrNull()

fun objects(array: JSONArray?): List<JSONObject> = if (array == null) emptyList() else (0 until array.length()).map(array::getJSONObject)
fun strings(array: JSONArray?): List<String> = if (array == null) emptyList() else (0 until array.length()).map(array::getString)
fun JSONObject.text(name: String): String? = if (isNull(name)) null else getString(name)

/** [language] tells the server which language to use for labels, explanations and feedback. */
open class Api(private val language: () -> String = { "en" }, private val base: () -> String) {
    suspend fun json(path: String, method: String = "GET", token: String? = null, body: JSONObject? = null, timeout: Int = 20_000): JSONObject {
        val content = String(bytes(path, method, token, body?.toString()?.toByteArray(), "application/json", timeout))
        return if (content.isBlank()) JSONObject() else JSONObject(content)
    }

    open suspend fun bytes(path: String, method: String = "GET", token: String? = null, body: ByteArray? = null,
                      contentType: String = "application/json", timeout: Int = 60_000): ByteArray = withContext(Dispatchers.IO) {
        val root = base().trimEnd('/')
        if (root.isBlank()) throw NoAddress()
        val connection = URI(root + path).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 5_000
            connection.readTimeout = timeout
            connection.setRequestProperty("Accept-Language", language())
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType)
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            if (connection.responseCode !in 200..299) {
                val refusal = runCatching { JSONObject(connection.errorStream.bufferedReader().use { it.readText() }) }.getOrDefault(JSONObject())
                throw ApiError(connection.responseCode, refusal.optString("code"), refusal.optString("retry_at").ifBlank { null })
            }
            connection.inputStream.use { it.readBytes() }
        } finally { connection.disconnect() }
    }
}

interface Tokens {
    fun load(): String?
    fun save(token: String)
    fun clear()
}

/** The learner token is encrypted with a key from the Android Keystore. */
class TokenStore(private val saved: SharedPreferences) : Tokens {
    override fun load(): String? {
        saved.getString("token", null)?.let { old -> save(old); return old }
        val parts = saved.getString("sealedToken", null)?.split(":") ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
            String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)))
        }.getOrNull()
    }

    override fun save(token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = listOf(cipher.iv, cipher.doFinal(token.toByteArray())).joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }
        saved.edit().putString("sealedToken", sealed).remove("token").apply()
    }

    override fun clear() = saved.edit().remove("sealedToken").remove("token").apply()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("learner", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("learner", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
}
