package ru.newfastpizza.android

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal enum class Role { CUSTOMER, DRIVER }

internal class ApiFailure(val status: Int, message: String) : IOException(message)

internal class SessionExpired : IOException("Сессия истекла. Войдите снова.")

internal fun gatewayAddress(input: String, allowHttp: Boolean): String {
    val uri = runCatching { URI(input.trim()) }.getOrNull()
    require(uri?.host != null && uri.userInfo == null && uri.rawQuery == null &&
        uri.rawFragment == null && uri.rawPath in listOf("", "/") &&
        (uri.scheme == "https" || (allowHttp && uri.scheme == "http")) &&
        (uri.port == -1 || uri.port in 1..65535)
    ) { "Введите адрес шлюза, например https://pizza.example.ru" }
    return uri.toString().trimEnd('/')
}

internal fun json(vararg values: Pair<String, Any>): JSONObject = JSONObject(mapOf(*values))
internal fun JSONObject?.text(key: String): String =
    if (this == null || isNull(key)) "" else optString(key)
internal fun JSONObject?.objects(key: String): List<JSONObject> = this?.optJSONArray(key).objects()
private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)
internal fun JSONObject?.number(key: String): Double? =
    this?.optDouble(key)?.takeIf(Double::isFinite)

internal class Gateway(private val base: String, private val store: TokenStore) {
    private data class Tokens(val access: String, val refresh: String)

    // One refresh at a time even when location and delivery requests overlap.
    private val lock = Mutex()
    private var tokens: Tokens? = null

    suspend fun authenticate(path: String, fields: JSONObject): Role = io {
        accept(exchange("POST", "/auth/" + path, fields) as JSONObject)
    }

    /**
     * Восстанавливает вход после перезапуска приложения по сохранённому refresh-токену.
     *
     * @return роль или null, если сохранённого токена нет или сервер его не принял
     */
    suspend fun restore(): Role? = io {
        val saved = store.load() ?: return@io null
        try {
            accept(exchange("POST", "/auth/refresh", json("refreshToken" to saved)) as JSONObject)
        } catch (rejected: ApiFailure) {
            if (rejected.status !in listOf(401, 403)) throw rejected
            store.clear()
            null
        }
    }

    suspend fun apply(fields: JSONObject) = io {
        exchange("POST", "/drivers/applications", fields)
        Unit
    }

    suspend fun menu(): List<JSONObject> = io { (exchange("GET", "/menu") as JSONArray).objects() }

    suspend fun data(path: String, method: String = "GET", body: JSONObject? = null): JSONObject? = io {
        val session = tokens ?: throw SessionExpired()
        try {
            exchange(method, path, body, session.access) as JSONObject?
        } catch (failure: ApiFailure) {
            if (failure.status != 401) throw failure
            val renewed = try {
                (exchange("POST", "/auth/refresh", json("refreshToken" to session.refresh)) as JSONObject).toTokens()
            } catch (rejected: ApiFailure) {
                if (rejected.status !in listOf(401, 403)) throw rejected
                tokens = null
                store.clear()
                throw SessionExpired()
            }
            tokens = renewed
            store.save(renewed.refresh)
            try {
                exchange(method, path, body, renewed.access) as JSONObject?
            } catch (rejected: ApiFailure) {
                if (rejected.status != 401) throw rejected
                tokens = null
                store.clear()
                throw SessionExpired()
            }
        }
    }

    suspend fun optional(path: String): JSONObject? = try {
        data(path)
    } catch (failure: ApiFailure) {
        if (failure.status == 404) null else throw failure
    }

    /** Запоминает выданные токены (refresh — на устройстве) и возвращает роль пользователя. */
    private fun accept(response: JSONObject): Role {
        val role = when (response.getString("role")) {
            "CUSTOMER" -> Role.CUSTOMER
            "DRIVER" -> Role.DRIVER
            else -> throw ApiFailure(403, "Для администратора предусмотрена веб-панель.")
        }
        val issued = response.toTokens()
        tokens = issued
        store.save(issued.refresh)
        return role
    }

    private fun JSONObject.toTokens() = Tokens(getString("accessToken"), getString("refreshToken"))

    private suspend fun <T> io(action: () -> T): T =
        lock.withLock { withContext(Dispatchers.IO) { action() } }

    private fun exchange(method: String, path: String, body: JSONObject? = null, access: String? = null): Any? {
        val connection = URI(base + "/api" + path).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 5_000
            // Расчёт доставки и оформление заказа идут через шлюз → cart → tracking → Яндекс; 7 с не хватало
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            if (access != null) connection.setRequestProperty("Authorization", "Bearer " + access)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            if (status !in 200..299) {
                val raw = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                val error = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
                val details = error?.optJSONArray("details")
                val validation = if (details == null) emptyList() else
                    (0 until details.length()).mapNotNull { details.optString(it).takeIf(String::isNotBlank) }
                val message = (listOf(error.text("message")) + validation).filter(String::isNotBlank)
                throw ApiFailure(status, message.joinToString("\n").ifBlank { "Ошибка сервера (HTTP " + status + ")" })
            }
            if (status == 204) return null
            val response = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return response.takeIf(String::isNotBlank)?.let { JSONTokener(it).nextValue() }
        } finally {
            connection.disconnect()
        }
    }
}
