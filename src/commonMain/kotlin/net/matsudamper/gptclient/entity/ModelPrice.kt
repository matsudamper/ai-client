package net.matsudamper.gptclient.entity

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
        return (inputTokens - cachedInputTokens) * rate.inputNanoUsdPerToken +
            cachedInputTokens * rate.cachedInputNanoUsdPerToken +
            outputTokens * rate.outputNanoUsdPerToken
    }

    data class Rate(
        val inputNanoUsdPerToken: Long,
        val cachedInputNanoUsdPerToken: Long,
        val outputNanoUsdPerToken: Long,
    )

    data class LongContext(
        val thresholdInputTokens: Int,
        val rate: Rate,
    )

    companion object {
        /**
         * https://developers.openai.com/api/docs/pricing
         * https://ai.google.dev/gemini-api/docs/pricing
         */
        private val prices: Map<String, ModelPrice> = mapOf(
            "gpt-5.4" to ModelPrice(
                standardRate = Rate(inputNanoUsdPerToken = 2_500, cachedInputNanoUsdPerToken = 250, outputNanoUsdPerToken = 15_000),
                longContext = LongContext(
                    thresholdInputTokens = 272_000,
                    rate = Rate(inputNanoUsdPerToken = 5_000, cachedInputNanoUsdPerToken = 500, outputNanoUsdPerToken = 22_500),
                ),
            ),
            "gpt-5.4-mini" to ModelPrice(
                standardRate = Rate(inputNanoUsdPerToken = 750, cachedInputNanoUsdPerToken = 75, outputNanoUsdPerToken = 4_500),
                longContext = null,
            ),
            "gpt-5.4-nano" to ModelPrice(
                standardRate = Rate(inputNanoUsdPerToken = 200, cachedInputNanoUsdPerToken = 20, outputNanoUsdPerToken = 1_250),
                longContext = null,
            ),
            "gemini-3.5-flash-lite" to ModelPrice(
                standardRate = Rate(inputNanoUsdPerToken = 300, cachedInputNanoUsdPerToken = 30, outputNanoUsdPerToken = 2_500),
                longContext = null,
            ),
            "gemini-helium" to ModelPrice(
                standardRate = Rate(inputNanoUsdPerToken = 1_500, cachedInputNanoUsdPerToken = 75, outputNanoUsdPerToken = 7_500),
                longContext = null,
            ),
            "gemini-4-neon" to ModelPrice(
                standardRate = Rate(inputNanoUsdPerToken = 3_000, cachedInputNanoUsdPerToken = 150, outputNanoUsdPerToken = 15_000),
                longContext = null,
            ),
            "gemini-transcribe-1" to ModelPrice(
                standardRate = Rate(inputNanoUsdPerToken = 1_250, cachedInputNanoUsdPerToken = 1_250, outputNanoUsdPerToken = 7_500),
                longContext = null,
            ),
            "gemini-transcribe-live-1" to ModelPrice(
                standardRate = Rate(inputNanoUsdPerToken = 2_500, cachedInputNanoUsdPerToken = 2_500, outputNanoUsdPerToken = 15_000),
                longContext = null,
            ),
        )

        fun findByModelName(modelName: String): ModelPrice? = prices[modelName]
    }
}
