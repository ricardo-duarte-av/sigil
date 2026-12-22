package pt.aguiarvieira.sigil.core.data.zap

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47Client
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcResponseEvent
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.IErrorResponseLike
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceSuccessResponse
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import pt.aguiarvieira.sigil.core.data.account.KeySlot
import pt.aguiarvieira.sigil.core.data.account.LocalKeyStore
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import pt.aguiarvieira.sigil.core.relay.RelayMessage
import pt.aguiarvieira.sigil.core.relay.RelayPool
import javax.inject.Inject
import javax.inject.Singleton

private val Context.walletStore by preferencesDataStore(name = "wallet")

/** The connected NIP-47 wallet, as shown: its relay and, when it said, its lightning address. */
data class WalletInfo(
    val relay: String,
    val lud16: String?,
)

/** The wallet refused or didn't answer; [message] says why. */
class WalletException(
    message: String,
) : Exception(message)

/**
 * Nostr Wallet Connect (NIP-47): pays invoices through the user's own wallet service. The
 * connection's secret is sealed in the Keystore like a private key ([KeySlot.Wallet]); only the
 * wallet's public key, relay and address are kept in plain preferences.
 */
@Singleton
class Wallet
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val keys: LocalKeyStore,
        private val pool: RelayPool,
    ) {
        val info: Flow<WalletInfo?> =
            context.walletStore.data
                .map { prefs ->
                    val relay = prefs[RELAY]
                    if (prefs[WALLET_KEY] == null || relay == null || !keys.exists(KeySlot.Wallet)) {
                        null
                    } else {
                        WalletInfo(relay, prefs[LUD16])
                    }
                }.distinctUntilChanged()

        /** Connects a `nostr+walletconnect://` URI; throws [IllegalArgumentException] when it isn't one. */
        suspend fun connect(uri: String) {
            val parsed = Nip47WalletConnect.parse(uri.trim())
            val secret = requireNotNull(parsed.secret) { "The connection has no secret" }.hexToByteArray()
            require(secret.size == SECRET_BYTES) { "The connection's secret isn't a key" }
            try {
                keys.save(secret, KeySlot.Wallet)
            } finally {
                secret.fill(0)
            }
            context.walletStore.edit { prefs ->
                prefs[WALLET_KEY] = parsed.pubKeyHex
                prefs[RELAY] = parsed.relayUri.url
                parsed.lud16?.let { prefs[LUD16] = it } ?: prefs.remove(LUD16)
            }
        }

        /** Forgets the wallet: the sealed secret and everything about the connection. */
        suspend fun disconnect() {
            keys.delete(KeySlot.Wallet)
            context.walletStore.edit { it.clear() }
        }

        /**
         * Asks the wallet to pay [invoice] and waits for its answer. Returns when it says paid; throws
         * [WalletException] when it refuses or stays silent.
         */
        suspend fun pay(invoice: String) {
            val prefs = context.walletStore.data.first()
            val walletKey = prefs[WALLET_KEY] ?: walletError("No wallet connected")
            val relayText = prefs[RELAY] ?: walletError("No wallet connected")
            val relay = RelayUrl.parse(relayText) ?: walletError("The wallet's relay is invalid")
            val normalized =
                RelayUrlNormalizer.normalizeOrNull(relayText) ?: walletError("The wallet's relay is invalid")
            val signer = keys.use(KeySlot.Wallet) { secret -> NostrSignerInternal(KeyPair(secret.copyOf())) }
            val client = Nip47Client(walletKey, normalized, signer)
            val request = client.payInvoice(invoice)
            val response =
                coroutineScope {
                    // Listen before asking, so a fast wallet's answer isn't missed.
                    val answer =
                        async(start = CoroutineStart.UNDISPATCHED) {
                            withTimeoutOrNull(PAY_TIMEOUT_MS) {
                                pool
                                    .subscribe(listOf(relay), listOf(client.responseFilter(request.id)))
                                    .filterIsInstance<RelayMessage.Received>()
                                    .first()
                                    .event
                            }
                        }
                    pool.publish(listOf(relay), request)
                    answer.await()
                } ?: walletError("The wallet didn't answer")
            val result =
                client.parseResponse(
                    NwcResponseEvent(
                        response.id,
                        response.pubKey,
                        response.createdAt,
                        response.tags,
                        response.content,
                        response.sig
                    ),
                )
            when (result) {
                is PayInvoiceSuccessResponse -> return
                is IErrorResponseLike -> walletError(result.errorMessage() ?: "The wallet refused")
                else -> walletError("The wallet sent an unexpected answer")
            }
        }

        private companion object {
            val WALLET_KEY = stringPreferencesKey("wallet_pubkey")
            val RELAY = stringPreferencesKey("relay")
            val LUD16 = stringPreferencesKey("lud16")
            const val SECRET_BYTES = 32
            const val PAY_TIMEOUT_MS = 60_000L
        }
    }

private fun walletError(message: String): Nothing = throw WalletException(message)
