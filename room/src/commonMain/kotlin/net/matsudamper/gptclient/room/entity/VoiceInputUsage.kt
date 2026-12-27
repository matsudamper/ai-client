package net.matsudamper.gptclient.room.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverters
import java.time.Instant
import net.matsudamper.gptclient.room.converter.InstantConverter

@Entity("voice_input_usage")
@TypeConverters(
    InstantConverter::class,
    VoiceInputId.Converter::class,
)
data class VoiceInputUsage(
    @ColumnInfo(name = "id") @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "voice_input_id") val voiceInputId: VoiceInputId,
    @ColumnInfo(name = "model_name") override val modelName: String,
    @ColumnInfo(name = "input_tokens") override val inputTokens: Int,
    @ColumnInfo(name = "cached_input_tokens") override val cachedInputTokens: Int,
    @ColumnInfo(name = "output_tokens") override val outputTokens: Int,
    @ColumnInfo(name = "create_date_at") val createDateAt: Instant,
) : TokenUsage
