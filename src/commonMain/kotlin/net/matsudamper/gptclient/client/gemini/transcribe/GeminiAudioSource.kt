package net.matsudamper.gptclient.client.gemini.transcribe

import java.io.File
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.OutgoingContent
import io.ktor.util.cio.readChannel
import io.ktor.utils.io.ByteReadChannel
import net.matsudamper.gptclient.client.gemini.transcribe.GeminiHttp.bodyOrThrow
import net.matsudamper.gptclient.util.Log
import net.matsudamper.gptclient.voice.VoiceAudioEncoder
import net.matsudamper.gptclient.voice.VoiceAudioFormat

/** リクエスト全体で 20MB の上限があるため、大きい音声は Files API を経由して渡す */
internal sealed interface GeminiAudioSource {
    val mimeType: String

    data class Inline(override val mimeType: String, val base64: String) : GeminiAudioSource
    data class Uploaded(override val mimeType: String, val uri: String) : GeminiAudioSource

    companion object {
        private const val INLINE_MAX_BYTES = 10 * 1024 * 1024L
        private const val FILE_STATE_PROCESSING = "PROCESSING"
        private const val FILE_STATE_FAILED = "FAILED"
        private const val FILE_STATE_POLLING_INTERVAL_MILLIS = 1000L
        private const val FILE_DELETE_TIMEOUT_MILLIS = 10 * 1000L

        suspend fun <R> use(
            client: HttpClient,
            apiKey: String,
            wavFile: File,
            audioEncoder: VoiceAudioEncoder?,
            block: suspend (GeminiAudioSource) -> R,
        ): R {
            if (audioEncoder == null) {
                return send(
                    client = client,
                    apiKey = apiKey,
                    audioFile = wavFile,
                    mimeType = VoiceAudioFormat.WAV_MIME_TYPE,
                    block = block,
                )
            }
            val compressedFile = File.createTempFile("voice_input", audioEncoder.fileExtension, wavFile.parentFile)
            try {
                audioEncoder.encode(wavFile = wavFile, outputFile = compressedFile)
                return send(
                    client = client,
                    apiKey = apiKey,
                    audioFile = compressedFile,
                    mimeType = audioEncoder.mimeType,
                    block = block,
                )
            } finally {
                compressedFile.delete()
            }
        }

        private suspend fun <R> send(
            client: HttpClient,
            apiKey: String,
            audioFile: File,
            mimeType: String,
            block: suspend (GeminiAudioSource) -> R,
        ): R {
            if (audioFile.length() <= INLINE_MAX_BYTES) {
                val base64 = withContext(Dispatchers.IO) {
                    Base64.getEncoder().encodeToString(audioFile.readBytes())
                }
                return block(Inline(mimeType = mimeType, base64 = base64))
            }

            val uploadedFile = upload(client = client, apiKey = apiKey, audioFile = audioFile, mimeType = mimeType)
            try {
                val activeFile = awaitActive(client = client, apiKey = apiKey, uploadedFile = uploadedFile)
                return block(Uploaded(mimeType = mimeType, uri = activeFile.uri))
            } finally {
                withContext(NonCancellable) {
                    delete(client = client, apiKey = apiKey, fileName = uploadedFile.name)
                }
            }
        }

        private suspend fun upload(client: HttpClient, apiKey: String, audioFile: File, mimeType: String): GeminiFile {
            val startResponse = client.post("${GeminiHttp.BASE_URL}/upload/v1beta/files") {
                header(GeminiHttp.API_KEY_HEADER, apiKey)
                header("X-Goog-Upload-Protocol", "resumable")
                header("X-Goog-Upload-Command", "start")
                header("X-Goog-Upload-Header-Content-Length", audioFile.length().toString())
                header("X-Goog-Upload-Header-Content-Type", mimeType)
                header(HttpHeaders.ContentType, ContentType.Application.Json)
                setBody("""{"file":{"display_name":"voice_input"}}""")
            }
            startResponse.bodyOrThrow()
            val uploadUrl = startResponse.headers["X-Goog-Upload-URL"]
                ?: throw GeminiVoiceException("音声のアップロード先を取得できませんでした")

            val uploadResponse = client.post(uploadUrl) {
                header("X-Goog-Upload-Offset", "0")
                header("X-Goog-Upload-Command", "upload, finalize")
                setBody(
                    object : OutgoingContent.ReadChannelContent() {
                        override val contentLength: Long = audioFile.length()
                        override fun readFrom(): ByteReadChannel = audioFile.readChannel()
                    },
                )
            }
            return GeminiHttp.responseJson.decodeFromString(
                UploadResponse.serializer(),
                uploadResponse.bodyOrThrow(),
            ).file
        }

        private suspend fun awaitActive(client: HttpClient, apiKey: String, uploadedFile: GeminiFile): GeminiFile {
            var file = uploadedFile
            while (file.state == FILE_STATE_PROCESSING) {
                delay(FILE_STATE_POLLING_INTERVAL_MILLIS)
                val response = client.get("${GeminiHttp.BASE_URL}/v1beta/${uploadedFile.name}") {
                    header(GeminiHttp.API_KEY_HEADER, apiKey)
                }
                file = GeminiHttp.responseJson.decodeFromString(GeminiFile.serializer(), response.bodyOrThrow())
            }
            if (file.state == FILE_STATE_FAILED) {
                throw GeminiVoiceException("アップロードした音声を Gemini が処理できませんでした")
            }
            return file
        }

        private suspend fun delete(client: HttpClient, apiKey: String, fileName: String) {
            try {
                withTimeoutOrNull(FILE_DELETE_TIMEOUT_MILLIS) {
                    client.delete("${GeminiHttp.BASE_URL}/v1beta/$fileName") {
                        header(GeminiHttp.API_KEY_HEADER, apiKey)
                    }
                }
            } catch (e: IOException) {
                // 削除できなくても 48 時間で自動削除されるため、認識結果は失敗にしない
                Log.e("GeminiAudioSource", e.stackTraceToString())
            }
        }
    }

    @Serializable
    private data class UploadResponse(
        @SerialName("file") val file: GeminiFile,
    )

    @Serializable
    private data class GeminiFile(
        @SerialName("name") val name: String,
        @SerialName("uri") val uri: String,
        @SerialName("state") val state: String? = null,
    )
}
