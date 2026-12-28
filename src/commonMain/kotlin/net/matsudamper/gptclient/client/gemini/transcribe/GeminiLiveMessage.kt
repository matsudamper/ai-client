package net.matsudamper.gptclient.client.gemini.transcribe

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
internal data class GeminiLiveClientMessage(
    @SerialName("setup") val setup: Setup? = null,
    @SerialName("realtimeInput") val realtimeInput: RealtimeInput? = null,
) {
    @Serializable
    data class Setup(
        @SerialName("model") val model: String,
        @SerialName("generationConfig") val generationConfig: GenerationConfig,
        @SerialName("inputAudioTranscription") val inputAudioTranscription: InputAudioTranscription,
    )

    @Serializable
    data class GenerationConfig(
        @SerialName("responseModalities") val responseModalities: List<String>,
    )

    @Serializable
    data class InputAudioTranscription(
        @SerialName("languageCodes") val languageCodes: List<String>,
    )

    @Serializable
    data class RealtimeInput(
        @SerialName("audio") val audio: Audio? = null,
        @SerialName("audioStreamEnd") val audioStreamEnd: Boolean? = null,
    )

    @Serializable
    data class Audio(
        @SerialName("data") val data: String,
        @SerialName("mimeType") val mimeType: String,
    )
}

@Serializable
internal data class GeminiLiveServerMessage(
    @SerialName("setupComplete") val setupComplete: JsonObject? = null,
    @SerialName("serverContent") val serverContent: ServerContent? = null,
    @SerialName("goAway") val goAway: JsonObject? = null,
) {
    @Serializable
    data class ServerContent(
        @SerialName("interimInputTranscription") val interimInputTranscription: Transcription? = null,
        @SerialName("inputTranscription") val inputTranscription: Transcription? = null,
    )

    @Serializable
    data class Transcription(
        @SerialName("text") val text: String? = null,
    )
}
