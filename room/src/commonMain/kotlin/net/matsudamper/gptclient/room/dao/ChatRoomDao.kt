package net.matsudamper.gptclient.room.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import net.matsudamper.gptclient.room.entity.ChatRoom
import net.matsudamper.gptclient.room.entity.ChatRoomId
import net.matsudamper.gptclient.room.entity.ChatRoomWithSummary

@Dao
interface ChatRoomDao {
    @Query("SELECT * FROM chat_room")
    fun getAll(): Flow<List<ChatRoom>>

    @Query(
        """
        SELECT *, project.name as project_name FROM chat_room
        LEFT JOIN chat ON chat.id = (
            SELECT first_chat.id FROM chat AS first_chat
            WHERE first_chat.chat_room_id = chat_room.id AND first_chat.text_message != ''
            ORDER BY first_chat.`index` ASC, first_chat.id ASC
            LIMIT 1
        )
        LEFT JOIN project ON chat_room.project_id = project.id
        ORDER BY  
            CASE WHEN :isAsc == TRUE THEN chat.`create_date_at` END ASC,
            CASE WHEN :isAsc == FALSE THEN  chat.`create_date_at` END DESC
        """,
    )
    fun getAllChatRoomWithStartChat(isAsc: Boolean): Flow<List<ChatRoomWithSummary>>

    @Query("SELECT * FROM chat_room where id = :chatRoomId")
    fun get(chatRoomId: Long): Flow<ChatRoom>

    @Query("SELECT * FROM chat_room where id = :chatRoomId")
    fun observeOrNull(chatRoomId: Long): Flow<ChatRoom?>

    @Query(
        """
        SELECT * FROM chat_room
        LEFT JOIN chat ON chat.id = (
            SELECT first_chat.id FROM chat AS first_chat
            WHERE first_chat.chat_room_id = chat_room.id AND first_chat.text_message != ''
            ORDER BY first_chat.`index` ASC, first_chat.id ASC
            LIMIT 1
        )
        WHERE builtin_project_id = :builtInChatRoomId
        ORDER BY  
            CASE WHEN :isAsc == TRUE THEN chat_room.`create_date_at` END ASC,
            CASE WHEN :isAsc == FALSE THEN  chat_room.`create_date_at` END DESC
    """,
    )
    fun getFromBuiltInChatRoomId(builtInChatRoomId: String, isAsc: Boolean): Flow<List<ChatRoomWithSummary>>

    @Query(
        """
        SELECT * FROM chat_room
        LEFT JOIN chat ON chat.id = (
            SELECT first_chat.id FROM chat AS first_chat
            WHERE first_chat.chat_room_id = chat_room.id AND first_chat.text_message != ''
            ORDER BY first_chat.`index` ASC, first_chat.id ASC
            LIMIT 1
        )
        WHERE project_id = :projectId
        ORDER BY  
            CASE WHEN :isAsc == TRUE THEN chat_room.`create_date_at` END ASC,
            CASE WHEN :isAsc == FALSE THEN  chat_room.`create_date_at` END DESC
    """,
    )
    fun getFromProjectInChatRoomId(projectId: Long, isAsc: Boolean): Flow<List<ChatRoomWithSummary>>

    @Insert
    suspend fun insert(chatRoom: ChatRoom): Long

    @Update
    suspend fun update(chatRoom: ChatRoom)

    @Query("DELETE FROM chat_room where id = :chatRoomId")
    suspend fun delete(chatRoomId: Long)

    @Query("DELETE FROM chat WHERE chat_room_id = :chatRoomId")
    suspend fun deleteChats(chatRoomId: Long)

    @Query("DELETE FROM chat_usage WHERE chat_room_id = :chatRoomId")
    suspend fun deleteUsages(chatRoomId: Long)

    /** チャットルームを、本文と使用量ごと削除する */
    @Transaction
    suspend fun deleteWithContents(chatRoomId: Long) {
        deleteChats(chatRoomId)
        deleteUsages(chatRoomId)
        delete(chatRoomId)
    }

    @Query("UPDATE chat_room SET worker_id = null, latest_error_message = null WHERE id = :chatRoomId")
    suspend fun clearRequestState(chatRoomId: Long)

    @Query("UPDATE chat_room SET worker_id = :workerId WHERE id = :chatRoomId")
    suspend fun updateWorkerId(chatRoomId: Long, workerId: String?)

    @Query("UPDATE chat_room SET worker_id = null WHERE id = :chatRoomId AND worker_id = :workerId")
    suspend fun clearWorkerId(chatRoomId: Long, workerId: String)

    @Query("UPDATE chat_room SET latest_error_message = :errorMessage WHERE id = :chatRoomId")
    suspend fun updateLatestErrorMessage(chatRoomId: Long, errorMessage: String?)

    suspend fun update(id: ChatRoomId, block: (ChatRoom) -> ChatRoom): ChatRoom {
        val chatRoom = get(id.value).first()
        val new = block(chatRoom)
        update(new)
        return new
    }
}
