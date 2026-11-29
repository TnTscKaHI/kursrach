package ru.silver.navigator.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

data class AuthUser(
    val id: Int,
    val email: String,
    val fullName: String,
    val birthDate: String
)

data class Recommendation(
    val title: String,
    val text: String,
    val kind: String
)

data class ChatReply(
    val question: String,
    val answer: String,
    val createdAt: String
)

data class ReminderPayload(
    val title: String,
    val place: String,
    val startsAt: String,
    val userId: Int? = null,
    val notificationsEnabled: Boolean = true
)

class ApiException(val statusCode: Int? = null, override val message: String) : IOException(message)

class ApiService(private val baseUrl: String) {
    private val endpoints = listOf(
        baseUrl.trimEnd('/'),
        "http://10.0.2.2:8000",
        "http://192.168.0.14:8000",
        "http://127.0.0.1:8000"
    ).distinct()

    suspend fun health() {
        request("/api/health")
    }

    suspend fun register(email: String, fullName: String, birthDate: String, password: String): AuthUser {
        val json = request(
            path = "/api/auth/register",
            method = "POST",
            body = JSONObject().apply {
                put("email", email)
                put("full_name", fullName)
                put("birth_date", birthDate.toApiDate())
                put("password", password)
            }
        )
        return JSONObject(json).toAuthUser()
    }

    suspend fun login(email: String, password: String): AuthUser {
        val json = request(
            path = "/api/auth/login",
            method = "POST",
            body = JSONObject().apply {
                put("email", email)
                put("password", password)
            }
        )
        return JSONObject(json).toAuthUser()
    }

    suspend fun recommendations(): List<Recommendation> {
        val response = JSONArray(request("/api/recommendations"))
        return List(response.length()) { index ->
            val item = response.getJSONObject(index)
            Recommendation(item.optString("title"), item.optString("text"), item.optString("kind"))
        }
    }

    suspend fun assistant(message: String, userId: Int? = null): ChatReply {
        val body = JSONObject().apply {
            put("text", message)
            if (userId != null) put("user_id", userId)
        }
        return JSONObject(request("/api/assistant", "POST", body)).toChatReply()
    }

    suspend fun assistantHistory(userId: Int? = null): List<ChatReply> {
        val query = userId?.let { "?user_id=$it" } ?: ""
        val response = JSONArray(request("/api/assistant/history$query"))
        return List(response.length()) { index ->
            val item = response.getJSONObject(index)
            ChatReply(item.optString("question"), item.optString("answer"), item.optString("created_at"))
        }.reversed()
    }

    suspend fun createReminder(reminder: ReminderPayload): Int {
        val body = JSONObject().apply {
            put("title", reminder.title)
            put("place", reminder.place)
            put("starts_at", reminder.startsAt)
            if (reminder.userId != null) put("user_id", reminder.userId)
            put("notifications_enabled", reminder.notificationsEnabled)
        }
        return JSONObject(request("/api/reminders", "POST", body)).optInt("id")
    }

    private suspend fun request(path: String, method: String = "GET", body: JSONObject? = null): String = withContext(Dispatchers.IO) {
        var lastNetworkError: ApiException? = null
        for (endpoint in endpoints) {
            try {
                return@withContext requestOnce(endpoint, path, method, body)
            } catch (exception: ApiException) {
                if (exception.statusCode != null) throw exception
                lastNetworkError = exception
            }
        }
        throw (lastNetworkError ?: ApiException(message = "Сервер не отвечает. Проверьте подключение к сети."))
    }

    private fun requestOnce(endpoint: String, path: String, method: String, body: JSONObject?): String {
        val connection = try {
            (URL(endpoint + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/json")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                }
            }
        } catch (_: SocketTimeoutException) {
            throw ApiException(message = "Сервер не отвечает. Проверьте подключение к интернету.")
        } catch (_: IOException) {
            throw ApiException(message = "Не удалось подключиться к серверу. Проверьте адрес и сеть.")
        }

        return try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                throw ApiException(status, serverError(status, response))
            }
            response
        } catch (exception: ApiException) {
            throw exception
        } catch (_: SocketTimeoutException) {
            throw ApiException(message = "Сервер не отвечает. Попробуйте ещё раз.")
        } catch (_: IOException) {
            throw ApiException(message = "Сервер не отвечает. Попробуйте ещё раз.")
        } finally {
            connection.disconnect()
        }
    }

    private fun serverError(status: Int, response: String): String {
        val detail = runCatching { JSONObject(response).optString("detail") }.getOrNull().orEmpty()
        return when {
            status == 401 -> "Неверная почта или пароль"
            status == 409 -> "Пользователь с такой почтой уже зарегистрирован"
            status == 422 -> "Проверьте формат введённых данных"
            detail.isNotBlank() -> detail
            else -> "Сервер вернул ошибку ($status)"
        }
    }
}

private fun JSONObject.toAuthUser() = AuthUser(
    id = optInt("id"),
    email = optString("email"),
    fullName = optString("full_name"),
    birthDate = optString("birth_date")
)

private fun JSONObject.toChatReply() = ChatReply(
    question = optString("question"),
    answer = optString("answer"),
    createdAt = optString("created_at")
)

private fun String.toApiDate(): String {
    val parts = trim().split('.')
    return if (parts.size == 3 && parts[0].length == 2) "${parts[2]}-${parts[1]}-${parts[0]}" else this
}
