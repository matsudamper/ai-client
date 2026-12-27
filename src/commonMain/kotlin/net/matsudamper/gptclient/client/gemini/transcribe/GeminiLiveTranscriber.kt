package net.matsudamper.gptclient.client.gemini.transcribe

import java.io.IOException
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.readBytes
import net.matsudamper.gptclient.client.AiClient
import net.matsudamper.gptclient.util.toDetailMessage
import net.matsudamper.gptclient.voice.VoiceAudioFormat

/**
 * 1 接続は 10 分までのため、上限の手前で発話の切れ目を待って接続し直す。
 */
class GeminiLiveTranscriber(
    private val apiKey: String,
    private val endpoint: String,
) {
    sealed interface Event {
        /** 発話中の認識結果。後続の文脈によって内容が置き換わる */
        data class Interim(val text: String) : Event

        /** 確定した発話。これまでの確定結果の後ろに続く */
        data class Final(val text: String) : Event

        /** 1 接続分の使用量。送信した音声の長さから計算した目安 */
        data class EstimatedUsage(val usage: AiClient.AiResponse.Usage) : Event
    }

    /** @param audio [VoiceAudioFormat] の PCM。閉じると残りの認識結果を受け取って完了する */
    fun transcribe(audio: ReceiveChannel<ByteArray>): Flow<Event> = channelFlow {
        try {
            createClient().use { client ->
                while (true) {
                    val firstChunk = audio.receiveCatching().getOrNull() ?: break
                    val sentPcmByteCount = AtomicLong(0)
                    try {
                        client.webSocket("$endpoint?key=$apiKey") {
                            runSession(
                                firstChunk = firstChunk,
                                audio = audio,
                                onAudioSent = { pcm -> sentPcmByteCount.addAndGet(pcm.size.toLong()) },
                                onEvent = { event -> this@channelFlow.send(event) },
                            )
                        }
                    } finally {
                        if (sentPcmByteCount.get() > 0) {
                            send(Event.EstimatedUsage(estimateUsage(pcmByteCount = sentPcmByteCount.get())))
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GeminiVoiceException) {
            throw e
        } catch (e: Exception) {
            // 例外メッセージに含まれる接続先 URL から API キーが画面に出るのを防ぐ
            throw GeminiVoiceException("リアルタイム認識に失敗しました\n${e.toDetailMessage().replace(apiKey, "***")}")
        }
    }

    private fun createClient(): HttpClient = HttpClient(CIO) {
        install(WebSockets)
        install(HttpTimeout) {
            connectTimeoutMillis = CONNECT_TIMEOUT.inWholeMilliseconds
        }
    }

    private suspend fun DefaultClientWebSocketSession.runSession(
        firstChunk: ByteArray,
        audio: ReceiveChannel<ByteArray>,
        onAudioSent: (ByteArray) -> Unit,
        onEvent: suspend (Event) -> Unit,
    ) {
        sendMessage(createSetupMessage())
        awaitSetupComplete()

        val sessionStartedAt = TimeSource.Monotonic.markNow()
        val reconnectRequested = AtomicBoolean(false)
        val audioStreamEnded = CompletableDeferred<Unit>()
        var interimText = ""
        var finalReceivedAfterEnd = false

        coroutineScope {
            val sender = launch {
                try {
                    sendMessage(createAudioMessage(firstChunk))
                    onAudioSent(firstChunk)
                    while (!reconnectRequested.get() && sessionStartedAt.elapsedNow() < SESSION_MAX_DURATION) {
                        val chunk = audio.receiveCatching().getOrNull() ?: break
                        sendMessage(createAudioMessage(chunk))
                        onAudioSent(chunk)
                    }
                    sendMessage(
                        GeminiLiveClientMessage(
                            realtimeInput = GeminiLiveClientMessage.RealtimeInput(audioStreamEnd = true),
                        ),
                    )
                    audioStreamEnded.complete(Unit)
                } catch (_: ClosedSendChannelException) {
                    // 切断理由は受信側で判定する
                } catch (_: IOException) {
                    // 切断理由は受信側で判定する
                }
            }

            while (true) {
                val received = receiveUntilSettled(
                    audioStreamEnded = audioStreamEnded,
                    settleTimeout = when {
                        interimText.isNotEmpty() -> FINAL_RESULT_TIMEOUT
                        finalReceivedAfterEnd -> SETTLE_TIMEOUT_AFTER_FINAL
                        else -> SETTLE_TIMEOUT
                    },
                )
                val message = when (received) {
                    is Received.Message -> received.message
                    Received.Settled -> break
                    Received.Closed -> {
                        val receivedAllResults = finalReceivedAfterEnd && interimText.isEmpty()
                        if (receivedAllResults || (audioStreamEnded.isCompleted && isClosedNormally())) break
                        throw createClosedException()
                    }
                }

                val content = message.serverContent
                val interim = content?.interimInputTranscription
                if (interim != null) {
                    interimText = interim.text.orEmpty()
                    onEvent(Event.Interim(interimText))
                }
                val final = content?.inputTranscription
                if (final != null) {
                    interimText = ""
                    finalReceivedAfterEnd = audioStreamEnded.isCompleted
                    onEvent(Event.Final(final.text.orEmpty()))
                }

                val isUtteranceBoundary = final != null && sessionStartedAt.elapsedNow() > SESSION_PREFERRED_DURATION
                if (message.goAway != null || isUtteranceBoundary) {
                    reconnectRequested.set(true)
                }
            }
            sender.cancel()
        }

        if (interimText.isNotEmpty()) {
            onEvent(Event.Final(interimText))
        }
    }

    /** 音声の終端を示すメッセージは無いため、送信完了後に一定時間何も届かなければ全て受け取ったとみなす */
    private suspend fun DefaultClientWebSocketSession.receiveUntilSettled(
        audioStreamEnded: CompletableDeferred<Unit>,
        settleTimeout: Duration,
    ): Received {
        if (!audioStreamEnded.isCompleted) {
            val received = select<Received?> {
                incoming.onReceiveCatching { result -> result.getOrNull()?.toReceived() ?: Received.Closed }
                audioStreamEnded.onAwait { null }
            }
            if (received != null) return received
        }
        return withTimeoutOrNull(settleTimeout) {
            incoming.receiveCatching().getOrNull()?.toReceived() ?: Received.Closed
        } ?: Received.Settled
    }

    private suspend fun DefaultClientWebSocketSession.awaitSetupComplete() {
        val completed = withTimeoutOrNull(CONNECT_TIMEOUT) {
            while (true) {
                val frame = incoming.receiveCatching().getOrNull() ?: throw createClosedException()
                if (frame.toReceived().message.setupComplete != null) break
            }
            true
        }
        if (completed == null) {
            throw GeminiVoiceException("リアルタイム認識の開始がタイムアウトしました")
        }
    }

    private suspend fun DefaultClientWebSocketSession.isClosedNormally(): Boolean {
        val reason = withTimeoutOrNull(CLOSE_REASON_TIMEOUT) { closeReason.await() }
        return reason?.knownReason == CloseReason.Codes.NORMAL
    }

    private suspend fun DefaultClientWebSocketSession.createClosedException(): GeminiVoiceException {
        val reason = withTimeoutOrNull(CLOSE_REASON_TIMEOUT) { closeReason.await() }
        val detail = reason?.message?.takeIf { it.isNotBlank() } ?: "接続が切断されました"
        return GeminiVoiceException("リアルタイム認識が中断されました: $detail")
    }

    private suspend fun DefaultClientWebSocketSession.sendMessage(message: GeminiLiveClientMessage) {
        send(Frame.Text(GeminiHttp.requestJson.encodeToString(GeminiLiveClientMessage.serializer(), message)))
    }

    private fun Frame.toReceived(): Received.Message {
        return Received.Message(
            GeminiHttp.responseJson.decodeFromString(
                GeminiLiveServerMessage.serializer(),
                readBytes().decodeToString(),
            ),
        )
    }

    /**
     * usageMetadata が接続の累計か差分かは公式の資料に無く、合算すると過大になり得る。
     * そのため、料金表に載っている換算値で計算する。
     *
     * https://ai.google.dev/gemini-api/docs/pricing#gemini-transcribe-live-1
     */
    private fun estimateUsage(pcmByteCount: Long): AiClient.AiResponse.Usage {
        val durationMillis = VoiceAudioFormat.bytesToMillis(pcmByteCount)
        return AiClient.AiResponse.Usage(
            modelName = MODEL_NAME,
            inputTokens = (durationMillis * INPUT_TOKENS_PER_MINUTE / MILLIS_PER_MINUTE).toInt(),
            cachedInputTokens = 0,
            outputTokens = (durationMillis * OUTPUT_TOKENS_PER_MINUTE / MILLIS_PER_MINUTE).toInt(),
        )
    }

    private fun createSetupMessage() = GeminiLiveClientMessage(
        setup = GeminiLiveClientMessage.Setup(
            model = "models/$MODEL_NAME",
            generationConfig = GeminiLiveClientMessage.GenerationConfig(responseModalities = listOf("TEXT")),
            inputAudioTranscription = GeminiLiveClientMessage.InputAudioTranscription(languageCodes = listOf()),
        ),
    )

    private fun createAudioMessage(pcm: ByteArray) = GeminiLiveClientMessage(
        realtimeInput = GeminiLiveClientMessage.RealtimeInput(
            audio = GeminiLiveClientMessage.Audio(
                data = Base64.getEncoder().encodeToString(pcm),
                mimeType = "audio/pcm;rate=${VoiceAudioFormat.SAMPLE_RATE}",
            ),
        ),
    )

    private sealed interface Received {
        data class Message(val message: GeminiLiveServerMessage) : Received
        data object Closed : Received
        data object Settled : Received
    }

    companion object {
        const val DEFAULT_ENDPOINT =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

        const val MODEL_NAME = "gemini-transcribe-live-1"

        private const val INPUT_TOKENS_PER_MINUTE = 25 * 60
        private const val OUTPUT_TOKENS_PER_MINUTE = 175
        private const val MILLIS_PER_MINUTE = 60 * 1000
        private val CONNECT_TIMEOUT = 15.seconds
        private val SESSION_PREFERRED_DURATION = 8.minutes
        private val SESSION_MAX_DURATION = 9.minutes + 30.seconds
        private val FINAL_RESULT_TIMEOUT = 4.seconds
        private val SETTLE_TIMEOUT = 2.seconds
        private val SETTLE_TIMEOUT_AFTER_FINAL = 700.milliseconds
        private val CLOSE_REASON_TIMEOUT = 500.milliseconds
    }
}
