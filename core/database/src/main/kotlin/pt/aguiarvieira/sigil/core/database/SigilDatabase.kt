package pt.aguiarvieira.sigil.core.database

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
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
    ],
    version = 3,
    exportSchema = false,
)
abstract class SigilDatabase : RoomDatabase() {
    abstract fun nostrDao(): NostrDao

    companion object {
        /**
         * A cache of what relays hold: on any schema change it is dropped and refilled from the
         * relays, so there are no migrations.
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
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
