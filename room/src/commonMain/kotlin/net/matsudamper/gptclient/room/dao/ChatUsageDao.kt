package net.matsudamper.gptclient.room.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import net.matsudamper.gptclient.room.entity.ChatUsage

@Dao
interface ChatUsageDao {
    @Query("SELECT * FROM chat_usage WHERE chat_room_id = :chatRoomId ORDER BY id ASC")
    fun get(chatRoomId: Long): Flow<List<ChatUsage>>

    @Insert
    suspend fun insert(chatUsage: ChatUsage)

    @Query("DELETE FROM chat_usage WHERE chat_room_id = :chatRoomId")
    suspend fun deleteByChatRoomId(chatRoomId: Long)
}
