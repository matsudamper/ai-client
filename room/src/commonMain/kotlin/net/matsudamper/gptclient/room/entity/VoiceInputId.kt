package net.matsudamper.gptclient.room.entity

import androidx.room.TypeConverter
import kotlinx.serialization.Serializable

@JvmInline
@Serializable
value class VoiceInputId(val value: Long) {
    object Converter {
        @TypeConverter
        fun from(value: Long): VoiceInputId = VoiceInputId(value)

        @TypeConverter
        fun to(value: VoiceInputId): Long = value.value
    }
}
