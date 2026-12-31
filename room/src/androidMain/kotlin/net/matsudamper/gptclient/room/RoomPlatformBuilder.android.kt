package net.matsudamper.gptclient.room

import android.content.Context
import androidx.room.Room
import net.matsudamper.gptclient.room.migration.Migration1to2
import net.matsudamper.gptclient.room.migration.Migration2to3
import net.matsudamper.gptclient.room.migration.Migration3to4
import net.matsudamper.gptclient.room.migration.Migration4to5
import net.matsudamper.gptclient.room.migration.Migration5to6
import net.matsudamper.gptclient.room.migration.Migration6to7
import net.matsudamper.gptclient.room.migration.Migration7to8
import net.matsudamper.gptclient.room.migration.Migration8to9
import net.matsudamper.gptclient.room.migration.Migration9to10

object RoomPlatformBuilder {
    fun create(context: Context): AppDatabase = Room.databaseBuilder<AppDatabase>(
        context = context,
        "app-database",
    ).addMigrations(
        Migration1to2,
        Migration2to3,
        Migration3to4,
        Migration4to5,
        Migration5to6,
        Migration6to7,
        Migration7to8,
        Migration8to9,
        Migration9to10,
    ).build()
}
