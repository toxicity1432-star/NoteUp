package com.noteup.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        FolderEntity::class,
        NoteEntity::class,
        NoteFtsEntity::class,
        TagEntity::class,
        NoteTagCrossRef::class,
        NoteImageEntity::class,
    ],
    version = 2,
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

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notes ADD COLUMN is_pinned INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_notes_deleted_at_is_pinned_updated_at " +
                        "ON notes(deleted_at, is_pinned, updated_at)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_notes_folder_id_deleted_at_is_pinned_updated_at " +
                        "ON notes(folder_id, deleted_at, is_pinned, updated_at)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_notes_is_favorite_deleted_at_is_pinned_updated_at " +
                        "ON notes(is_favorite, deleted_at, is_pinned, updated_at)"
                )
                db.execSQL("DROP TABLE IF EXISTS notes_fts")
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `notes_fts` " +
                        "USING FTS4(`title` TEXT NOT NULL, `plain_text` TEXT NOT NULL, tokenize=unicode61, content=`notes`)"
                )
                db.execSQL("INSERT INTO notes_fts(notes_fts) VALUES('rebuild')")
            }
        }

        fun create(context: Context): NoteUpDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                NoteUpDatabase::class.java,
                DB_NAME,
            )
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
