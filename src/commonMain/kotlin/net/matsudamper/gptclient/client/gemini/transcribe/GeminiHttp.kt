package net.matsudamper.gptclient.client.gemini.transcribe

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess

internal object GeminiHttp {
    const val BASE_URL = "https://generativelanguage.googleapis.com"
    const val API_KEY_HEADER = "x-goog-api-key"

    private const val REQUEST_TIMEOUT_MILLIS = 10 * 60 * 1000L

    val requestJson = Json {
        encodeDefaults = true
        explicitNulls = false
    }

    val responseJson = Json {
        ignoreUnknownKeys = true
    }

    fun createClient(): HttpClient = HttpClient(CIO) {
        install(HttpTimeout) {
            requestTimeoutMillis = REQUEST_TIMEOUT_MILLIS
        }
    }

    suspend fun HttpResponse.bodyOrThrow(): String {
        val body = bodyAsText()
        if (status.isSuccess()) return body
        val apiMessage = try {
            // エンドポイントによっては、エラーが配列に包まれて返る
            val element = responseJson.parseToJsonElement(body)
            val errorElement = if (element is JsonArray) element.firstOrNull() else element
            errorElement?.let { responseJson.decodeFromJsonElement(ErrorResponse.serializer(), it).error?.message }
        } catch (_: SerializationException) {
            null
        }
        throw GeminiVoiceException("Gemini API Error: ${apiMessage ?: status.toString()}")
    }

    @Serializable
    private data class ErrorResponse(
        @SerialName("error") val error: Error? = null,
    ) {
        @Serializable
        data class Error(
            @SerialName("message") val message: String? = null,
        )
    }
}
