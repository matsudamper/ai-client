package net.matsudamper.gptclient.room.migration

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import kotlin.use

object Migration9to10 : Migration(9, 10) {
    override fun migrate(connection: SQLiteConnection) {
        connection.prepare("ALTER TABLE voice_input ADD COLUMN locked_trailing_text_length INTEGER NOT NULL DEFAULT 0").use { statement ->
            statement.step()
        }
    }
}
