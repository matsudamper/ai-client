package net.matsudamper.gptclient.client.gemini.transcribe

import java.io.File
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import net.matsudamper.gptclient.client.AiClient
import net.matsudamper.gptclient.client.gemini.transcribe.GeminiHttp.bodyOrThrow
import net.matsudamper.gptclient.voice.VoiceAudioEncoder

class GeminiBatchTranscriber(
    private val apiKey: String,
    private val audioEncoder: VoiceAudioEncoder?,
) {
    suspend fun transcribe(
        wavFile: File,
        onUsage: suspend (AiClient.AiResponse.Usage) -> Unit,
    ): String {
        return GeminiHttp.createClient().use { client ->
            GeminiAudioSource.use(client = client, apiKey = apiKey, wavFile = wavFile, audioEncoder = audioEncoder) { audioSource ->
                val request = GeminiInteractionRequest(
                    model = MODEL_NAME,
                    input = listOf(audioSource.toInput()),
                )
                val response = client.post("${GeminiHttp.BASE_URL}/v1beta/interactions") {
                    header(GeminiHttp.API_KEY_HEADER, apiKey)
                    header("Api-Revision", API_REVISION)
                    header(HttpHeaders.ContentType, ContentType.Application.Json)
                    setBody(GeminiHttp.requestJson.encodeToString(GeminiInteractionRequest.serializer(), request))
                }
                val interactionResponse = GeminiHttp.responseJson.decodeFromString(
                    GeminiInteractionResponse.serializer(),
                    response.bodyOrThrow(),
                )
                val usage = interactionResponse.usage
                if (usage != null) onUsage(usage.toUsage())
                interactionResponse.toTranscript()
            }
        }
    }

    private fun GeminiAudioSource.toInput(): GeminiInteractionRequest.Input {
        return when (this) {
            is GeminiAudioSource.Inline -> GeminiInteractionRequest.Input(
                type = "audio",
                mimeType = mimeType,
                data = base64,
                uri = null,
            )

            is GeminiAudioSource.Uploaded -> GeminiInteractionRequest.Input(
                type = "audio",
                mimeType = mimeType,
                data = null,
                uri = uri,
            )
        }
    }

    private fun GeminiInteractionResponse.Usage.toUsage(): AiClient.AiResponse.Usage {
        return AiClient.AiResponse.Usage(
            modelName = MODEL_NAME,
            inputTokens = totalInputTokens ?: 0,
            cachedInputTokens = totalCachedTokens ?: 0,
            outputTokens = (totalOutputTokens ?: 0) + (totalThoughtTokens ?: 0),
        )
    }

    private fun GeminiInteractionResponse.toTranscript(): String {
        if (status != null && status != STATUS_COMPLETED) {
            throw GeminiVoiceException("音声認識が完了しませんでした (status: $status)")
        }
        return steps
            .filter { step -> step.type == STEP_TYPE_MODEL_OUTPUT }
            .flatMap { step -> step.content }
            .mapNotNull { content -> content.text }
            .joinToString("")
            .trim()
    }

    private companion object {
        private const val MODEL_NAME = "gemini-transcribe-1"
        private const val API_REVISION = "2026-05-20"
        private const val STATUS_COMPLETED = "completed"
        private const val STEP_TYPE_MODEL_OUTPUT = "model_output"
    }
}
