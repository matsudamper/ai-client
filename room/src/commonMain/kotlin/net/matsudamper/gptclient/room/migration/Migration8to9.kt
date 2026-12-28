package net.matsudamper.gptclient.room.migration

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import kotlin.use

object Migration8to9 : Migration(8, 9) {
    override fun migrate(connection: SQLiteConnection) {
        connection.prepare(
            """
            CREATE TABLE IF NOT EXISTS voice_input_usage (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                voice_input_id INTEGER NOT NULL,
                model_name TEXT NOT NULL,
                input_tokens INTEGER NOT NULL,
                cached_input_tokens INTEGER NOT NULL,
                output_tokens INTEGER NOT NULL,
                create_date_at INTEGER NOT NULL
            )
            """.trimIndent(),
        ).use { statement ->
            statement.step()
        }
    }
}
