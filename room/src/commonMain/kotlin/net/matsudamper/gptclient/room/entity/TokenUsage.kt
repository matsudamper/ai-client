package net.matsudamper.gptclient.room.entity

interface TokenUsage {
    val modelName: String
    val inputTokens: Int
    val cachedInputTokens: Int
    val outputTokens: Int
}
