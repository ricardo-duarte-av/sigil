package pt.aguiarvieira.sigil.core.data.di

import android.content.Context
import com.vitorpamplona.quartz.nip01Core.core.Event
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.database.SigilDatabase
import pt.aguiarvieira.sigil.core.relay.Authenticator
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

    /** The relay pool, answering NIP-42 AUTH with the signed-in account's signer. */
    @Provides
    @Singleton
    fun relayPool(
        accounts: AccountStore,
        signers: SignerProvider,
    ): RelayPool =
        RelayPool().apply {
            authenticator =
                Authenticator { relay, challenge ->
                    val signer = accounts.account.first()?.let(signers::signerFor)
                    signer?.sign<Event>(
                        createdAt = System.currentTimeMillis() / MILLIS,
                        kind = KIND_RELAY_AUTH,
                        tags = arrayOf(arrayOf("relay", relay.value), arrayOf("challenge", challenge)),
                        content = "",
                    )
                }
        }

    private const val MILLIS = 1000L

    /** NIP-42 relay authentication. */
    const val KIND_RELAY_AUTH = 22242
}
