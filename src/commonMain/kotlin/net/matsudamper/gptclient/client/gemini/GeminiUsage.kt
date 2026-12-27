package net.matsudamper.gptclient.client.gemini

import net.matsudamper.gptclient.client.AiClient

/**
 * 課金されない応答にも usageMetadata が付くため、終了理由で課金の対象を判定する。
 *
 * https://ai.google.dev/gemini-api/docs/billing#am-i-charged-for-failed-requests
 *
 * @return 課金されない応答の場合は null
 */
internal fun GeminiResponse.toBilledUsage(requestedModelName: String): AiClient.AiResponse.Usage? {
    val metadata = usageMetadata ?: return null
    val candidate = candidates.firstOrNull() ?: return null
    val outputTokens = when (candidate.finishReason) {
        null, "STOP", "MAX_TOKENS", "CONTINUATION" -> {
            (metadata.candidatesTokenCount ?: 0) + (metadata.thoughtsTokenCount ?: 0)
        }

        "SAFETY" -> 0
        else -> return null
    }
    return AiClient.AiResponse.Usage(
        modelName = resolveModelName(requestedModelName = requestedModelName),
        inputTokens = metadata.promptTokenCount ?: 0,
        cachedInputTokens = metadata.cachedContentTokenCount ?: 0,
        outputTokens = outputTokens,
    )
}

private fun GeminiResponse.resolveModelName(requestedModelName: String): String {
    // latest エイリアスは指す先のモデルが変わり、料金も変わる
    return if (requestedModelName.endsWith("-latest")) {
        modelVersion ?: requestedModelName
    } else {
        requestedModelName
    }
}
