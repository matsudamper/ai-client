package net.matsudamper.gptclient.viewmodel

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import net.matsudamper.gptclient.entity.ChatGptModel
import net.matsudamper.gptclient.entity.ModelPrice
import net.matsudamper.gptclient.room.entity.Chat
import net.matsudamper.gptclient.room.entity.ChatUsage
import net.matsudamper.gptclient.ui.ChatListUiState

class CreateUsageUiStateUseCase {
    fun create(
        usages: List<ChatUsage>,
        chats: List<Chat>,
        model: ChatGptModel?,
        usesGeminiFreeKey: Boolean,
    ): ChatListUiState.Usage {
        if (model is ChatGptModel.Local) {
            return ChatListUiState.Usage.NotRecorded(message = "ローカルモデルのため料金はかかりません")
        }
        if (usages.isEmpty()) {
            return ChatListUiState.Usage.NotRecorded(message = "トークン数の記録がありません")
        }

        val inputTokens = usages.sumOf { it.inputTokens.toLong() }
        val outputTokens = usages.sumOf { it.outputTokens.toLong() }
        return ChatListUiState.Usage.Recorded(
            inputTokens = formatTokens(inputTokens),
            cachedInputTokens = formatTokens(usages.sumOf { it.cachedInputTokens.toLong() }),
            outputTokens = formatTokens(outputTokens),
            totalTokens = formatTokens(inputTokens + outputTokens),
            estimatedCost = calculateCostNanoUsd(usages)?.let(::formatCost) ?: "不明",
            notes = buildList {
                if (usesGeminiFreeKey) {
                    add("有料枠の単価で計算しています。無料枠では請求されません")
                }
                if (hasUnrecordedResponse(usages = usages, chats = chats)) {
                    add("記録を始める前のやりとりは含まれません")
                }
            },
        )
    }

    private fun calculateCostNanoUsd(usages: List<ChatUsage>): Long? {
        return usages.sumOf { usage ->
            val price = ModelPrice.findByModelName(usage.modelName) ?: return null
            price.calculateNanoUsd(
                inputTokens = usage.inputTokens,
                cachedInputTokens = usage.cachedInputTokens,
                outputTokens = usage.outputTokens,
            )
        }
    }

    private fun hasUnrecordedResponse(usages: List<ChatUsage>, chats: List<Chat>): Boolean {
        val recordingStartedAt = usages.minOf { it.createDateAt }
        return chats.any { it.role == Chat.Role.Assistant && it.createDateAt < recordingStartedAt }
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
