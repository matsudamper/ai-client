package net.matsudamper.gptclient.usecase

import kotlinx.coroutines.flow.first
import net.matsudamper.gptclient.room.AppDatabase
import net.matsudamper.gptclient.room.entity.ChatRoomId

class DeleteChatRoomUseCase(private val appDatabase: AppDatabase) {
    suspend fun deleteChatRoom(
        chatRoomId: ChatRoomId,
        deleteFile: suspend (String) -> Boolean,
    ) {
        val chatDao = appDatabase.chatDao()
        val allChat = chatDao.get(chatRoomId = chatRoomId.value)
        val allImageUri = allChat.first().mapNotNull { it.imageUri }.distinct()

        val otherRoomImageUri = chatDao.getOtherChatroomUseImageUri(
            chatRoomId = chatRoomId.value,
            imageUriList = allImageUri,
        ).mapNotNull { it.imageUri }.toSet()

        allImageUri.filterNot { it in otherRoomImageUri }.forEach { imageUri ->
            deleteFile(imageUri)
        }

        // 実行中のリクエストが後から書き込んだ内容を残さないよう、先にチャットルームを消す
        appDatabase.chatRoomDao().delete(chatRoomId = chatRoomId.value)
        appDatabase.chatDao().deleteByChatRoomId(
            chatRoomId = chatRoomId.value,
        )
        appDatabase.chatUsageDao().deleteByChatRoomId(
            chatRoomId = chatRoomId.value,
        )
    }
}
