package pt.aguiarvieira.sigil.core.data.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.database.SigilDatabase
import pt.aguiarvieira.sigil.core.relay.RelayPool
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides
    @Singleton
    fun database(
        @ApplicationContext context: Context,
    ): SigilDatabase = SigilDatabase.build(context)

    @Provides
    fun nostrDao(database: SigilDatabase): NostrDao = database.nostrDao()

    @Provides
    @Singleton
    fun relayPool(): RelayPool = RelayPool()
}
