package net.matsudamper.gptclient.entity

/**
 * 有料枠の標準料金。
 *
 * 100万トークンあたり1ドルは、1トークンあたり1000ナノドルになる。
 *
 * - https://developers.openai.com/api/docs/pricing
 * - https://ai.google.dev/gemini-api/docs/pricing
 */
data class ModelPrice(
    private val standardRate: Rate,
    private val longContext: LongContext?,
) {
    fun calculateNanoUsd(
        inputTokens: Int,
        cachedInputTokens: Int,
        outputTokens: Int,
    ): Long {
        val rate = if (longContext != null && inputTokens > longContext.thresholdInputTokens) {
            longContext.rate
        } else {
            standardRate
        }
        return (inputTokens - cachedInputTokens) * rate.inputNanoUsd +
            cachedInputTokens * rate.cachedInputNanoUsd +
            outputTokens * rate.outputNanoUsd
    }

    data class Rate(
        val inputNanoUsd: Long,
        val cachedInputNanoUsd: Long,
        val outputNanoUsd: Long,
    )

    data class LongContext(
        val thresholdInputTokens: Int,
        val rate: Rate,
    )

    companion object {
        private val prices: Map<String, ModelPrice> = mapOf(
            "gpt-5.4" to ModelPrice(
                standardRate = Rate(inputNanoUsd = 2_500, cachedInputNanoUsd = 250, outputNanoUsd = 15_000),
                longContext = LongContext(
                    thresholdInputTokens = 272_000,
                    rate = Rate(inputNanoUsd = 5_000, cachedInputNanoUsd = 500, outputNanoUsd = 22_500),
                ),
            ),
            "gpt-5.4-mini" to ModelPrice(
                standardRate = Rate(inputNanoUsd = 750, cachedInputNanoUsd = 75, outputNanoUsd = 4_500),
                longContext = null,
            ),
            "gpt-5.4-nano" to ModelPrice(
                standardRate = Rate(inputNanoUsd = 200, cachedInputNanoUsd = 20, outputNanoUsd = 1_250),
                longContext = null,
            ),
            "gemini-3.5-flash-lite" to ModelPrice(
                standardRate = Rate(inputNanoUsd = 300, cachedInputNanoUsd = 30, outputNanoUsd = 2_500),
                longContext = null,
            ),
            "gemini-helium" to ModelPrice(
                standardRate = Rate(inputNanoUsd = 1_500, cachedInputNanoUsd = 75, outputNanoUsd = 7_500),
                longContext = null,
            ),
            "gemini-4-neon" to ModelPrice(
                standardRate = Rate(inputNanoUsd = 3_000, cachedInputNanoUsd = 150, outputNanoUsd = 15_000),
                longContext = null,
            ),
            "gemini-transcribe-1" to ModelPrice(
                standardRate = Rate(inputNanoUsd = 1_250, cachedInputNanoUsd = 1_250, outputNanoUsd = 7_500),
                longContext = null,
            ),
            "gemini-transcribe-live-1" to ModelPrice(
                standardRate = Rate(inputNanoUsd = 2_500, cachedInputNanoUsd = 2_500, outputNanoUsd = 15_000),
                longContext = null,
            ),
        )

        fun findByModelName(modelName: String): ModelPrice? = prices[modelName]
    }
}
