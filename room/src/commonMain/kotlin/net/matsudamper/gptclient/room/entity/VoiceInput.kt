package net.matsudamper.gptclient.room.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverters
import java.time.Instant
import net.matsudamper.gptclient.room.converter.InstantConverter

@Entity("voice_input")
@TypeConverters(VoiceInputId.Converter::class, InstantConverter::class)
data class VoiceInput(
    @ColumnInfo("id") @PrimaryKey(autoGenerate = true) val id: VoiceInputId = VoiceInputId(0),
    @ColumnInfo("audio_file_name") val audioFileName: String,
    @ColumnInfo("text") val text: String,
    /** 最初に確定した内容。以降は変更しない */
    @ColumnInfo("summary") val summary: String?,
    @ColumnInfo("text_before_correction") val textBeforeCorrection: String?,
    /** 先頭からこの長さまでの文章は確定済みで、文章修正の対象にしない */
    @ColumnInfo("locked_text_length", defaultValue = "0") val lockedTextLength: Int,
    /** 末尾からこの長さまでの文章は確定済みで、文章修正の対象にしない */
    @ColumnInfo("locked_trailing_text_length", defaultValue = "0") val lockedTrailingTextLength: Int,
    /** 先頭からこの長さまでの音声は確定済みで、文章修正に使わない */
    @ColumnInfo("locked_pcm_byte_count", defaultValue = "0") val lockedPcmByteCount: Long,
    @ColumnInfo("created_at") val createdAt: Instant,
)
