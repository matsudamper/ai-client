package net.matsudamper.gptclient.client.gemini.transcribe

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class GeminiInteractionRequest(
    @SerialName("model") val model: String,
    @SerialName("input") val input: List<Input>,
) {
    @Serializable
    data class Input(
        @SerialName("type") val type: String,
        @SerialName("mime_type") val mimeType: String,
        @SerialName("data") val data: String?,
        @SerialName("uri") val uri: String?,
    )
}

@Serializable
internal data class GeminiInteractionResponse(
    @SerialName("status") val status: String? = null,
    @SerialName("steps") val steps: List<Step> = listOf(),
) {
    @Serializable
    data class Step(
        @SerialName("type") val type: String? = null,
        @SerialName("content") val content: List<Content> = listOf(),
    )

    @Serializable
    data class Content(
        @SerialName("text") val text: String? = null,
    )
}
