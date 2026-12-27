package net.matsudamper.gptclient.room

import androidx.room.Database
import androidx.room.RoomDatabase
import net.matsudamper.gptclient.room.dao.ChatDao
import net.matsudamper.gptclient.room.dao.ChatRoomDao
import net.matsudamper.gptclient.room.dao.ChatUsageDao
import net.matsudamper.gptclient.room.dao.ProjectDao
import net.matsudamper.gptclient.room.dao.VoiceInputDao
import net.matsudamper.gptclient.room.entity.Chat
import net.matsudamper.gptclient.room.entity.ChatRoom
import net.matsudamper.gptclient.room.entity.ChatUsage
import net.matsudamper.gptclient.room.entity.Project
import net.matsudamper.gptclient.room.entity.VoiceInput

@Database(
    entities = [
        Chat::class,
        ChatRoom::class,
        ChatUsage::class,
        Project::class,
        VoiceInput::class,
    ],
    version = 8,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun chatRoomDao(): ChatRoomDao
    abstract fun chatUsageDao(): ChatUsageDao
    abstract fun projectDao(): ProjectDao
    abstract fun voiceInputDao(): VoiceInputDao
}
