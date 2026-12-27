package net.matsudamper.gptclient.client.gemini

import net.matsudamper.gptclient.client.AiClient

internal fun GeminiResponse.toBilledUsage(requestedModelName: String): AiClient.AiResponse.Usage? {
    val metadata = usageMetadata ?: return null
    val candidate = candidates.firstOrNull() ?: return null
    // https://ai.google.dev/gemini-api/docs/billing#am-i-charged-for-failed-requests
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
    return if (requestedModelName.endsWith("-latest")) {
        modelVersion ?: requestedModelName
    } else {
        requestedModelName
    }
}
