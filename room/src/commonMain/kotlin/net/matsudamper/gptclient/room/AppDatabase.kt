package net.matsudamper.gptclient.room

import androidx.room.Database
import androidx.room.RoomDatabase
import net.matsudamper.gptclient.room.dao.ChatDao
import net.matsudamper.gptclient.room.dao.ChatRoomDao
import net.matsudamper.gptclient.room.dao.ChatUsageDao
import net.matsudamper.gptclient.room.dao.ProjectDao
import net.matsudamper.gptclient.room.dao.VoiceInputDao
import net.matsudamper.gptclient.room.dao.VoiceInputUsageDao
import net.matsudamper.gptclient.room.entity.Chat
import net.matsudamper.gptclient.room.entity.ChatRoom
import net.matsudamper.gptclient.room.entity.ChatUsage
import net.matsudamper.gptclient.room.entity.Project
import net.matsudamper.gptclient.room.entity.VoiceInput
import net.matsudamper.gptclient.room.entity.VoiceInputUsage

@Database(
    entities = [
        Chat::class,
        ChatRoom::class,
        ChatUsage::class,
        Project::class,
        VoiceInput::class,
        VoiceInputUsage::class,
    ],
    version = 10,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun chatRoomDao(): ChatRoomDao
    abstract fun chatUsageDao(): ChatUsageDao
    abstract fun projectDao(): ProjectDao
    abstract fun voiceInputDao(): VoiceInputDao
    abstract fun voiceInputUsageDao(): VoiceInputUsageDao
}
