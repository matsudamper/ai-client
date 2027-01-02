package net.matsudamper.gptclient.room.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import net.matsudamper.gptclient.room.entity.VoiceInput

@Dao
interface VoiceInputDao {
    @Query("SELECT * FROM voice_input ORDER BY created_at DESC, id DESC")
    fun getAll(): Flow<List<VoiceInput>>

    @Query("SELECT * FROM voice_input WHERE id = :id")
    suspend fun get(id: Long): VoiceInput?

    @Insert
    suspend fun insert(voiceInput: VoiceInput): Long

    @Query(
        """
        UPDATE voice_input
        SET text = :text,
            text_before_correction = :textBeforeCorrection,
            locked_text_length = :lockedTextLength,
            locked_trailing_text_length = :lockedTrailingTextLength,
            locked_pcm_byte_count = :lockedPcmByteCount
        WHERE id = :id
        """,
    )
    suspend fun updateText(
        id: Long,
        text: String,
        textBeforeCorrection: String?,
        lockedTextLength: Int,
        lockedTrailingTextLength: Int,
        lockedPcmByteCount: Long,
    )

    @Query("UPDATE voice_input SET summary = :summary WHERE id = :id AND summary IS NULL")
    suspend fun setSummaryIfAbsent(id: Long, summary: String)

    @Query("DELETE FROM voice_input WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM voice_input_usage WHERE voice_input_id = :id")
    suspend fun deleteUsages(id: Long)

    @Transaction
    suspend fun deleteWithUsages(id: Long) {
        deleteUsages(id)
        delete(id)
    }
}
