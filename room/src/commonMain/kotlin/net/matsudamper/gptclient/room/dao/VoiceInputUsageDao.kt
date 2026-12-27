package net.matsudamper.gptclient.room.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import net.matsudamper.gptclient.room.entity.VoiceInputUsage

@Dao
interface VoiceInputUsageDao {
    @Query("SELECT * FROM voice_input_usage WHERE voice_input_id = :voiceInputId ORDER BY id ASC")
    fun get(voiceInputId: Long): Flow<List<VoiceInputUsage>>

    @Query("SELECT EXISTS(SELECT 1 FROM voice_input WHERE id = :voiceInputId)")
    suspend fun existsVoiceInput(voiceInputId: Long): Boolean

    @Insert
    suspend fun insert(voiceInputUsage: VoiceInputUsage)

    @Transaction
    suspend fun insertIfVoiceInputExists(voiceInputUsage: VoiceInputUsage) {
        if (existsVoiceInput(voiceInputUsage.voiceInputId.value)) insert(voiceInputUsage)
    }

    @Query("DELETE FROM voice_input_usage WHERE voice_input_id = :voiceInputId")
    suspend fun deleteByVoiceInputId(voiceInputId: Long)
}
