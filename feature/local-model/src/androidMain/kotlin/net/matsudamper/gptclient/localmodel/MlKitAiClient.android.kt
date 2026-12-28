package net.matsudamper.gptclient.localmodel

import android.graphics.BitmapFactory
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.CancellationException
import com.google.mlkit.genai.common.ExperimentalGenAiApi
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.GenerateTypedContentResponse
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerationConfig
import com.google.mlkit.genai.prompt.ImagePart
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateTypedContentRequest
import net.matsudamper.gptclient.client.AiClient
import net.matsudamper.gptclient.util.toDetailMessage

internal class MlKitAiClient(
    private val modelId: LocalModelId,
    private val generationConfig: GenerationConfig,
) : AiClient {
    @OptIn(ExperimentalEncodingApi::class)
    override suspend fun request(
        messages: List<AiClient.GptMessage>,
        format: AiClient.Format,
    ): AiClient.GptResult {
        val client = Generation.getClient(generationConfig)
        LocalModelExecutionPhaseStore.update(modelId, LocalModelExecutionPhase.Generating)

        return try {
            val textParts = mutableListOf<String>()
            var firstImagePart: ImagePart? = null

            for (message in messages) {
                val rolePrefix = when (message.role) {
                    AiClient.GptMessage.Role.System -> "[System] "
                    AiClient.GptMessage.Role.User -> "[User] "
                    AiClient.GptMessage.Role.Assistant -> "[Assistant] "
                }
                for (content in message.contents) {
                    when (content) {
                        is AiClient.GptMessage.Content.Text -> {
                            textParts.add(rolePrefix + content.text)
                        }

                        is AiClient.GptMessage.Content.Base64Image -> {
                            if (firstImagePart == null) {
                                val bytes = Base64.decode(content.base64)
                                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                if (bitmap != null) {
                                    firstImagePart = ImagePart(bitmap)
                                }
                            }
                        }

                        is AiClient.GptMessage.Content.ImageUrl -> Unit
                    }
                }
            }

            if (format == AiClient.Format.Json) {
                textParts.add(0, "[System] 応答はそのままJSONパーサに渡されます。マークダウンのコードブロックや余分なテキストを含めず、有効なJSONのみを返してください。")
            }
            val combinedText = textParts.joinToString("\n")
            val textPart = TextPart(combinedText)
            val request = if (firstImagePart != null) {
                GenerateContentRequest.Builder(firstImagePart, textPart)
            } else {
                GenerateContentRequest.Builder(textPart)
            }.build()

            val text = when (format) {
                AiClient.Format.Text,
                AiClient.Format.Json,
                -> client.generateContent(request).candidates.firstOrNull()?.text.orEmpty()

                is AiClient.Format.StructuredJson -> client.generateStructuredJson(request, format.schema)
            }
            if (text.isBlank()) {
                return AiClient.GptResult.Error(
                    AiClient.GptResult.ErrorReason.Unknown("ML Kitモデルの応答が空でした"),
                )
            }
            AiClient.GptResult.Success(
                AiClient.AiResponse(
                    choices = listOf(
                        AiClient.AiResponse.Choice(
                            message = AiClient.AiResponse.Choice.Message(
                                role = AiClient.AiResponse.Choice.Role.Assistant,
                                content = text,
                            ),
                        ),
                    ),
                    usage = null,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AiClient.GptResult.Error(
                AiClient.GptResult.ErrorReason.Unknown(
                    "ML Kitモデルでの推論に失敗しました\n${e.toDetailMessage()}",
                ),
            )
        } finally {
            client.close()
        }
    }

    @OptIn(ExperimentalGenAiApi::class)
    private suspend fun com.google.mlkit.genai.prompt.GenerativeModel.generateStructuredJson(
        request: GenerateContentRequest,
        schema: AiClient.JsonSchema,
    ): String = when (schema) {
        AiClient.JsonSchema.Calendar -> generateContent(generateTypedContentRequest(request, CalendarOutput::class)).json()
        AiClient.JsonSchema.Money -> generateContent(generateTypedContentRequest(request, MoneyOutput::class)).json()
        AiClient.JsonSchema.Emoji -> generateContent(generateTypedContentRequest(request, EmojiOutput::class)).json()
    }

    private fun <T : JsonOutput> GenerateTypedContentResponse<T>.json(): String =
        requireNotNull(candidates.firstOrNull()?.response) { "構造化出力を生成できませんでした" }.toJson()
}
