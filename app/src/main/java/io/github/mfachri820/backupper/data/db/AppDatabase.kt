package io.github.mfachri820.backupper.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * The phone-side database. Schema changes MUST ship with a migration
 * (never fallbackToDestructiveMigration): the Tray and the Trash restore index live here.
 */
@Database(
    entities = [FileEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun fileDao(): FileDao

    companion object {
        const val NAME = "backupper.db"
    }
}
