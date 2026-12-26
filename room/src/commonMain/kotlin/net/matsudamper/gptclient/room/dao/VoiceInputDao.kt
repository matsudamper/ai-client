package net.matsudamper.gptclient.room.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import net.matsudamper.gptclient.room.entity.VoiceInput

@Dao
interface VoiceInputDao {
    @Query("SELECT * FROM voice_input ORDER BY created_at DESC, id DESC")
    fun getAll(): Flow<List<VoiceInput>>

    @Insert
    suspend fun insert(voiceInput: VoiceInput): Long

    @Query(
        """
        UPDATE voice_input
        SET text = :text,
            text_before_correction = :textBeforeCorrection,
            recognition_completed = :recognitionCompleted
        WHERE id = :id
        """,
    )
    suspend fun updateText(
        id: Long,
        text: String,
        textBeforeCorrection: String?,
        recognitionCompleted: Boolean,
    )

    @Query("DELETE FROM voice_input WHERE id = :id")
    suspend fun delete(id: Long)
}
