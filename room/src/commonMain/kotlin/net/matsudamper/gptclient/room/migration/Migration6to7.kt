package net.matsudamper.gptclient.room.migration

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import kotlin.use

object Migration6to7 : Migration(6, 7) {
    override fun migrate(connection: SQLiteConnection) {
        connection.prepare("ALTER TABLE voice_input ADD COLUMN locked_text_length INTEGER NOT NULL DEFAULT 0").use { statement ->
            statement.step()
        }
        connection.prepare("ALTER TABLE voice_input ADD COLUMN locked_pcm_byte_count INTEGER NOT NULL DEFAULT 0").use { statement ->
            statement.step()
        }
    }
}
