package net.matsudamper.gptclient.room.migration

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import kotlin.use

object Migration5to6 : Migration(5, 6) {
    override fun migrate(connection: SQLiteConnection) {
        connection.prepare("ALTER TABLE voice_input ADD COLUMN summary TEXT").use { statement ->
            statement.step()
        }
        connection.prepare("UPDATE voice_input SET summary = text WHERE text != ''").use { statement ->
            statement.step()
        }
        connection.prepare("ALTER TABLE voice_input DROP COLUMN recognition_completed").use { statement ->
            statement.step()
        }
    }
}
