package net.matsudamper.gptclient.room.migration

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import kotlin.use

object Migration4to5 : Migration(4, 5) {
    override fun migrate(connection: SQLiteConnection) {
        connection.prepare(
            """
            CREATE TABLE IF NOT EXISTS `voice_input` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `audio_file_name` TEXT NOT NULL,
                `text` TEXT NOT NULL,
                `text_before_correction` TEXT,
                `recognition_completed` INTEGER NOT NULL,
                `created_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        ).use { statement ->
            statement.step()
        }
    }
}
