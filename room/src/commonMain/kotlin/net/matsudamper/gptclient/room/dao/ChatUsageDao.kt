package net.matsudamper.gptclient.room.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import net.matsudamper.gptclient.room.entity.ChatUsage

@Dao
interface ChatUsageDao {
    @Query("SELECT * FROM chat_usage WHERE chat_room_id = :chatRoomId ORDER BY id ASC")
    fun get(chatRoomId: Long): Flow<List<ChatUsage>>

    @Query("SELECT EXISTS(SELECT 1 FROM chat_room WHERE id = :chatRoomId)")
    suspend fun existsChatRoom(chatRoomId: Long): Boolean

    @Insert
    suspend fun insert(chatUsage: ChatUsage)

    @Transaction
    suspend fun insertIfChatRoomExists(chatUsage: ChatUsage) {
        if (existsChatRoom(chatUsage.chatRoomId.value)) insert(chatUsage)
    }

    @Query("DELETE FROM chat_usage WHERE chat_room_id = :chatRoomId")
    suspend fun deleteByChatRoomId(chatRoomId: Long)
}
