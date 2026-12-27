package net.matsudamper.gptclient.room.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverters
import java.time.Instant
import net.matsudamper.gptclient.room.converter.InstantConverter

@Entity("chat_usage")
@TypeConverters(
    InstantConverter::class,
    ChatRoomId.Converter::class,
)
data class ChatUsage(
    @ColumnInfo(name = "id") @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "chat_room_id") val chatRoomId: ChatRoomId,
    @ColumnInfo(name = "model_name") val modelName: String,
    @ColumnInfo(name = "input_tokens") val inputTokens: Int,
    @ColumnInfo(name = "cached_input_tokens") val cachedInputTokens: Int,
    @ColumnInfo(name = "output_tokens") val outputTokens: Int,
    @ColumnInfo(name = "create_date_at") val createDateAt: Instant,
)
