package net.matsudamper.gptclient.viewmodel

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import net.matsudamper.gptclient.entity.ModelPrice
import net.matsudamper.gptclient.room.entity.TokenUsage
import net.matsudamper.gptclient.ui.component.UsageUiState

class CreateUsageUiStateUseCase {
    fun create(usages: List<TokenUsage>): UsageUiState {
        if (usages.isEmpty()) {
            return UsageUiState.NotRecorded(message = "トークン数の記録がありません")
        }

        val inputTokens = usages.sumOf { it.inputTokens.toLong() }
        val outputTokens = usages.sumOf { it.outputTokens.toLong() }
        return UsageUiState.Recorded(
            inputTokens = formatTokens(inputTokens),
            cachedInputTokens = formatTokens(usages.sumOf { it.cachedInputTokens.toLong() }),
            outputTokens = formatTokens(outputTokens),
            totalTokens = formatTokens(inputTokens + outputTokens),
            estimatedCost = calculateCostNanoUsd(usages)?.let(::formatCost) ?: "不明",
        )
    }

    private fun calculateCostNanoUsd(usages: List<TokenUsage>): Long? {
        return usages.sumOf { usage ->
            val price = ModelPrice.findByModelName(usage.modelName) ?: return null
            price.calculateNanoUsd(
                inputTokens = usage.inputTokens,
                cachedInputTokens = usage.cachedInputTokens,
                outputTokens = usage.outputTokens,
            )
        }
    }

    private fun formatTokens(tokens: Long): String = String.format(Locale.US, "%,d", tokens)

    private fun formatCost(nanoUsd: Long): String {
        val usd = BigDecimal.valueOf(nanoUsd, NANO_USD_SCALE)
        return if (nanoUsd > 0 && usd < MIN_DISPLAY_USD) {
            "$${MIN_DISPLAY_USD.toPlainString()}未満"
        } else {
            "$${usd.setScale(MIN_DISPLAY_USD.scale(), RoundingMode.HALF_UP).toPlainString()}"
        }
    }

    private companion object {
        private const val NANO_USD_SCALE = 9
        private val MIN_DISPLAY_USD = BigDecimal("0.0001")
    }
}
