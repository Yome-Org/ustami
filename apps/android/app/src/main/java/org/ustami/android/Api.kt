package org.ustami.android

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

class ApiError(val status: Int, val code: String, retryAt: String?) : Exception(message(status, code, retryAt)) {
    private companion object {
        fun message(status: Int, code: String, retryAt: String?): String {
            val until = retryAt?.let(::local)?.let { ". Обновление в $it" }.orEmpty()
            return when (code) {
                "session_expired", "session_required" -> "Сессия закончилась. Открой раздел ещё раз."
                "ai_unavailable" -> "Разбор и распознавание сейчас отключены. Письмо сохранено."
                "ai_busy" -> "Сейчас много запросов. Попробуй через минуту, письмо сохранено."
                "ai_in_progress" -> "Этот запрос уже выполняется. Проверь результат через несколько секунд."
                "ai_failed" -> "Не получилось. Письмо сохранено, можно попробовать ещё раз."
                "ai_daily_budget_exhausted" -> "Общий дневной лимит AI закончился$until. Письмо сохранено, писать можно дальше."
                "ai_learner_limit" -> "На сегодня твои AI-запросы закончились$until. Писать новые письма можно дальше."
                "rate_limited" -> "Слишком много запросов$until."
                "no_readable_letter" -> "Текст на фото не удалось прочитать. Сделай снимок при хорошем освещении."
                "invalid_photo", "photo_too_large" -> "Это фото не подходит. Выбери другое."
                "content_unavailable" -> "Это задание больше недоступно. Начни новое."
                "not_found" -> "Работа не найдена."
                "writing_too_long" -> "Письмо длиннее 5000 знаков. Сократи его."
                "empty_writing" -> "Письмо пустое. Напиши текст перед сдачей."
                else -> "Сервер ответил кодом $status."
            }
        }
    }
}

fun local(raw: String): String? = runCatching {
    OffsetDateTime.parse(raw).atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT))
}.getOrNull()

fun objects(array: JSONArray?): List<JSONObject> = if (array == null) emptyList() else (0 until array.length()).map(array::getJSONObject)
fun strings(array: JSONArray?): List<String> = if (array == null) emptyList() else (0 until array.length()).map(array::getString)
fun JSONObject.text(name: String): String? = if (isNull(name)) null else getString(name)

open class Api(private val base: () -> String) {
    suspend fun json(path: String, method: String = "GET", token: String? = null, body: JSONObject? = null, timeout: Int = 20_000): JSONObject {
        val content = String(bytes(path, method, token, body?.toString()?.toByteArray(), "application/json", timeout))
        return if (content.isBlank()) JSONObject() else JSONObject(content)
    }

    open suspend fun bytes(path: String, method: String = "GET", token: String? = null, body: ByteArray? = null,
                      contentType: String = "application/json", timeout: Int = 60_000): ByteArray = withContext(Dispatchers.IO) {
        val root = base().trimEnd('/')
        if (root.isBlank()) throw IllegalStateException("Адрес сервера не настроен.")
        val connection = URI(root + path).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 5_000
            connection.readTimeout = timeout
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
        } catch (failure: IOException) {
            throw IOException("Нет связи с сервером. Ответы сохранены на устройстве.", failure)
        } finally { connection.disconnect() }
    }
}

interface Tokens {
    fun load(): String?
    fun save(token: String)
}

/** Токен ученика зашифрован ключом из Android Keystore. */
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

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("learner", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("learner", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
}
