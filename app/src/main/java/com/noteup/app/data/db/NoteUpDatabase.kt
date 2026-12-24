package com.noteup.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        FolderEntity::class,
        NoteEntity::class,
        NoteFtsEntity::class,
        TagEntity::class,
        NoteTagCrossRef::class,
        NoteImageEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(NoteUpTypeConverters::class)
abstract class NoteUpDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
    abstract fun folderDao(): FolderDao
    abstract fun tagDao(): TagDao
    abstract fun noteImageDao(): NoteImageDao

    companion object {
        private const val DB_NAME = "noteup.db"

        fun create(context: Context): NoteUpDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                NoteUpDatabase::class.java,
                DB_NAME,
            ).build()
    }
}
