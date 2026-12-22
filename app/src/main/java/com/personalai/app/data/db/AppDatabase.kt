package com.personalai.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ChatMessageEntity::class,
        ChatSessionEntity::class,
        TaskEntity::class,
        SpaceEntity::class,
        RecordingEntity::class,
        NoteEntity::class,
        MemoryEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun chatMessageDao(): ChatMessageDao
    abstract fun chatSessionDao(): ChatSessionDao
    abstract fun taskDao(): TaskDao
    abstract fun spaceDao(): SpaceDao
    abstract fun recordingDao(): RecordingDao
    abstract fun noteDao(): NoteDao
    abstract fun memoryDao(): MemoryDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "personal_ai.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build()
    }
}

/**
 * Adds chat sessions and tasks without touching existing chat history. Pre-existing rows in
 * chat_messages (from before sessions existed) get folded into one "Previous chat" session so
 * a user's on-device history survives the upgrade instead of being wiped.
 */
private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS chat_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                title TEXT NOT NULL,
                lastMessagePreview TEXT NOT NULL,
                createdAtMillis INTEGER NOT NULL,
                updatedAtMillis INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS tasks (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                title TEXT NOT NULL,
                sourceSessionId INTEGER NOT NULL,
                isDone INTEGER NOT NULL,
                createdAtMillis INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL("ALTER TABLE chat_messages ADD COLUMN sessionId INTEGER NOT NULL DEFAULT 0")

        val hasExistingMessages = db.query("SELECT COUNT(*) FROM chat_messages").use { cursor ->
            cursor.moveToFirst() && cursor.getInt(0) > 0
        }

        if (hasExistingMessages) {
            val now = System.currentTimeMillis()
            db.execSQL(
                "INSERT INTO chat_sessions (title, lastMessagePreview, createdAtMillis, updatedAtMillis) VALUES (?, ?, ?, ?)",
                arrayOf("Previous chat", "", now, now),
            )
            val defaultSessionId = db.query("SELECT last_insert_rowid()").use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else 0L
            }

            db.execSQL("UPDATE chat_messages SET sessionId = ? WHERE sessionId = 0", arrayOf(defaultSessionId))

            val preview = db.query(
                "SELECT content FROM chat_messages WHERE sessionId = ? ORDER BY timestampMillis DESC LIMIT 1",
                arrayOf(defaultSessionId),
            ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else "" }

            db.execSQL(
                "UPDATE chat_sessions SET lastMessagePreview = ? WHERE id = ?",
                arrayOf(preview, defaultSessionId),
            )
        }
    }
}

/** Adds an optional reminder time to tasks so they can back a real OS alarm. */
private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tasks ADD COLUMN reminderAtMillis INTEGER")
    }
}

/** Adds spaces (a named context with an optional skill file) and links chat sessions to them. */
private val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS spaces (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                name TEXT NOT NULL,
                skillFileName TEXT,
                skillContent TEXT NOT NULL,
                createdAtMillis INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("ALTER TABLE chat_sessions ADD COLUMN spaceId INTEGER")
    }
}

/** Adds voice recordings and notes, and links tasks to the recording they came from. */
private val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS recordings (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                title TEXT NOT NULL,
                audioFileName TEXT,
                createdAtMillis INTEGER NOT NULL,
                durationMillis INTEGER NOT NULL,
                status TEXT NOT NULL,
                transcript TEXT NOT NULL,
                transcribedSamples INTEGER NOT NULL,
                summary TEXT NOT NULL,
                error TEXT
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS notes (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                body TEXT NOT NULL,
                sourceRecordingId INTEGER,
                createdAtMillis INTEGER NOT NULL,
                updatedAtMillis INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("ALTER TABLE tasks ADD COLUMN sourceRecordingId INTEGER")
    }
}

/** Adds cleaned-up transcripts, photos in chats, and what the app has learned about the user. */
private val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE recordings ADD COLUMN refined TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE recordings ADD COLUMN refinedParts INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE chat_messages ADD COLUMN imageFileName TEXT")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memories (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                body TEXT NOT NULL,
                sourceRecordingId INTEGER,
                createdAtMillis INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }
}
