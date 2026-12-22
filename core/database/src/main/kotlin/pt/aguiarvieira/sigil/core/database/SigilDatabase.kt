package pt.aguiarvieira.sigil.core.database

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.Dispatchers

@Database(
    entities = [
        NoteEntity::class,
        ProfileEntity::class,
        FollowListEntity::class,
        RelayListEntity::class,
        ReactionEntity::class,
        OutboxEntity::class,
        DmRelayListEntity::class,
        GiftWrapEntity::class,
        MessageEntity::class,
        MuteListEntity::class,
        InterestListEntity::class,
        ZapEntity::class,
        DeletionEntity::class,
        BookmarkListEntity::class,
        ArticleEntity::class,
        PeopleListEntity::class,
        PollVoteEntity::class,
        MessageReactionEntity::class,
    ],
    version = 14,
    exportSchema = false,
)
abstract class SigilDatabase : RoomDatabase() {
    abstract fun nostrDao(): NostrDao

    companion object {
        /**
         * Mostly a cache of what relays hold: older schemas are dropped and refilled from the
         * relays. From version 4 on, changes migrate, because opened private messages would
         * otherwise have to be decrypted again (a prompt per message with a signer app).
         */
        fun build(
            context: Context,
            name: String? = "sigil.db",
            driver: SQLiteDriver = BundledSQLiteDriver(),
        ): SigilDatabase {
            val builder =
                if (name == null) {
                    Room.inMemoryDatabaseBuilder(context, SigilDatabase::class.java)
                } else {
                    Room.databaseBuilder(context, SigilDatabase::class.java, name)
                }
            return builder
                .setDriver(driver)
                .setQueryCoroutineContext(Dispatchers.IO)
                .addMigrations(
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                ).fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}

/** Gift wraps learn which message they opened into and whether they were announced. */
internal val MIGRATION_4_5 =
    object : Migration(4, 5) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE gift_wraps ADD COLUMN messageId TEXT")
            // Everything received before this version counts as already announced: no backlog.
            connection.execSQL("ALTER TABLE gift_wraps ADD COLUMN announced INTEGER NOT NULL DEFAULT 1")
        }
    }

/** Messages learn whether they've been seen, for the unread badge. Older ones count as seen. */
internal val MIGRATION_5_6 =
    object : Migration(5, 6) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE messages ADD COLUMN seen INTEGER NOT NULL DEFAULT 1")
        }
    }

/** The NIP-51 mute list. */
internal val MIGRATION_6_7 =
    object : Migration(6, 7) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `mute_lists` (`pubkey` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                    "`tags` TEXT NOT NULL, `content` TEXT NOT NULL, PRIMARY KEY(`pubkey`))",
            )
        }
    }

/** NIP-51 interests (followed hashtags) and bookmarks, NIP-57 zap receipts and NIP-09 deletions. */
internal val MIGRATION_7_8 =
    object : Migration(7, 8) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `interest_lists` (`pubkey` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                    "`tags` TEXT NOT NULL, `content` TEXT NOT NULL, PRIMARY KEY(`pubkey`))",
            )
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `zaps` (`id` TEXT NOT NULL, `noteId` TEXT, `recipient` TEXT NOT NULL, " +
                    "`sender` TEXT, `msats` INTEGER NOT NULL, `comment` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`id`))",
            )
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_zaps_noteId` ON `zaps` (`noteId`)")
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `deletions` (`id` TEXT NOT NULL, `pubkey` TEXT NOT NULL, " +
                    "PRIMARY KEY(`id`))",
            )
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `bookmark_lists` (`pubkey` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                    "`tags` TEXT NOT NULL, `content` TEXT NOT NULL, PRIMARY KEY(`pubkey`))",
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_zaps_recipient_createdAt` ON `zaps` (`recipient`, `createdAt`)",
            )
        }
    }

/** Reactions keep a custom emoji's image (NIP-30), for `:shortcode:` reactions. */
internal val MIGRATION_8_9 =
    object : Migration(8, 9) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE reactions ADD COLUMN emojiUrl TEXT")
        }
    }

/** NIP-23 long-form articles. */
internal val MIGRATION_9_10 =
    object : Migration(9, 10) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `articles` (`address` TEXT NOT NULL, `id` TEXT NOT NULL,
                `pubkey` TEXT NOT NULL, `d` TEXT NOT NULL, `createdAt` INTEGER NOT NULL,
                `publishedAt` INTEGER NOT NULL, `title` TEXT, `summary` TEXT, `image` TEXT,
                `content` TEXT NOT NULL, `hashtags` TEXT NOT NULL, PRIMARY KEY(`address`))
                """.trimIndent(),
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_articles_pubkey_publishedAt` " +
                    "ON `articles` (`pubkey`, `publishedAt`)",
            )
        }
    }

/** NIP-51 follow sets: people lists that make feeds. */
internal val MIGRATION_10_11 =
    object : Migration(10, 11) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `people_lists` (`address` TEXT NOT NULL, `pubkey` TEXT NOT NULL,
                `d` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `title` TEXT NOT NULL, `members` TEXT NOT NULL,
                `tags` TEXT NOT NULL, `content` TEXT NOT NULL, PRIMARY KEY(`address`))
                """.trimIndent(),
            )
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_people_lists_pubkey` ON `people_lists` (`pubkey`)")
        }
    }

/** NIP-88 poll responses. */
internal val MIGRATION_11_12 =
    object : Migration(11, 12) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `poll_votes` (`pollId` TEXT NOT NULL, `pubkey` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL, `options` TEXT NOT NULL, PRIMARY KEY(`pollId`, `pubkey`))
                """.trimIndent(),
            )
        }
    }

/**
 * Zap receipts remember who signed them, and count once that's the recipient's lightning service.
 * Receipts stored before were never checked: they go, and are fetched (and checked) again.
 */
internal val MIGRATION_12_13 =
    object : Migration(12, 13) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE zaps ADD COLUMN signer TEXT NOT NULL DEFAULT ''")
            connection.execSQL("ALTER TABLE zaps ADD COLUMN verified INTEGER NOT NULL DEFAULT 0")
            connection.execSQL("DELETE FROM zaps")
        }
    }

/** Private messages may be files (kind 15), and private reactions to them are kept. */
internal val MIGRATION_13_14 =
    object : Migration(13, 14) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE messages ADD COLUMN kind INTEGER NOT NULL DEFAULT 14")
            connection.execSQL("ALTER TABLE messages ADD COLUMN tags TEXT NOT NULL DEFAULT '[]'")
            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `message_reactions` (`messageId` TEXT NOT NULL, `sender` TEXT NOT NULL,
                `content` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`messageId`, `sender`))
                """.trimIndent(),
            )
        }
    }
