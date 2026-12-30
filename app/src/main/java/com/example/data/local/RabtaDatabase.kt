package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        MessageFtsEntity::class,
        ContactEntity::class,
        ManagedUserEntity::class,
        SupportTicketEntity::class,
        AdminAuditLogEntity::class,
        CallRecordEntity::class,
        StatusUpdateEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class RabtaDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun contactDao(): ContactDao
    abstract fun adminDao(): AdminDao
    abstract fun callAndStatusDao(): CallAndStatusDao

    companion object {
        @Volatile
        private var INSTANCE: RabtaDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE status_updates ADD COLUMN mediaUrl TEXT")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE contacts ADD COLUMN normalizedPhone TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE contacts ADD COLUMN syncedAtEpoch INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE contacts ADD COLUMN source TEXT NOT NULL DEFAULT 'SEED'")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_contacts_normalizedPhone ON contacts(normalizedPhone)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN draftText TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE conversations ADD COLUMN draftUpdatedAtEpoch INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN isPendingSync INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN expiresAtEpoch INTEGER")
                db.execSQL("ALTER TABLE messages ADD COLUMN editedAtEpoch INTEGER")
                db.execSQL("ALTER TABLE messages ADD COLUMN mediaMimeType TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN mediaSizeBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_messages_chatId_isPinned ON messages(chatId, isPinned)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_messages_isStarred ON messages(isStarred)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_messages_isPendingSync ON messages(isPendingSync)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_messages_expiresAtEpoch ON messages(expiresAtEpoch)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN participantUidsCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE conversations ADD COLUMN remoteSyncedAtEpoch INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN receiverId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN cloudSyncedAtEpoch INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE status_updates ADD COLUMN userAvatar TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE status_updates ADD COLUMN viewersCsv TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): RabtaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RabtaDatabase::class.java,
                    "rabta_secure_db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build()
                    .also { INSTANCE = it }
            }
        }

        /**
         * Sanitizes user search input into safe SQLite FTS4 prefix query tokens.
         */
        fun buildFtsQuery(rawInput: String): String {
            val tokens = rawInput
                .trim()
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
            return tokens.joinToString(" ") { "$it*" }
        }
    }
}
