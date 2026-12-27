package net.matsudamper.gptclient.client

interface AiClient {
    suspend fun request(
        messages: List<GptMessage>,
        format: Format,
    ): GptResult

    sealed interface GptResult {
        data class Success(val response: AiResponse) : GptResult
        data class Error(val reason: ErrorReason) : GptResult

        sealed interface ErrorReason {
            val message: String

            data class ImageNotSupported(override val message: String = "画像をサポートしていないモデルです") : ErrorReason

            data class EmptyResponse(
                override val message: String,
                val usage: AiResponse.Usage?,
            ) : ErrorReason

            data class Unknown(override val message: String) : ErrorReason
        }
    }

    data class GptMessage(val role: Role, val contents: List<Content>) {
        enum class Role {
            User,
            Assistant,
            System,
        }

        sealed interface Content {
            data class Text(val text: String) : Content
            data class ImageUrl(val imageUrl: String) : Content
            data class Base64Image(val base64: String, val mimeType: String) : Content
        }
    }

    sealed interface Format {
        data object Text : Format
        data object Json : Format
        data class StructuredJson(val schema: JsonSchema) : Format
    }

    enum class JsonSchema {
        Calendar,
        Money,
        Emoji,
    }

    data class AiResponse(
        val choices: List<Choice>,
        val usage: Usage?,
    ) {
        /**
         * @property modelName 料金の判定に使うモデル名
         * @property inputTokens cachedInputTokens を含む
         * @property outputTokens 思考トークンを含む
         */
        data class Usage(
            val modelName: String,
            val inputTokens: Int,
            val cachedInputTokens: Int,
            val outputTokens: Int,
        )

        data class Choice(
            val message: Message,
        ) {
            data class Message(
                val role: Role?,
                val content: String,
            )

            enum class Role {
                System,
                User,
                Assistant,
            }
        }
    }
}
