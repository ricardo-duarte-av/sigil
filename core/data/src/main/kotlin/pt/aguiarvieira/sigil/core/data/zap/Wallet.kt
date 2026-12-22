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
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcRequestEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcResponseEvent
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetBalanceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.IErrorResponseLike
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.ListTransactionsSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcTransaction
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response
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
 * Nostr Wallet Connect (NIP-47): pays invoices through the user's own wallet service, and shows
 * its balance and latest payments. The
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
            when (val result = request(PAY_TIMEOUT_MS) { it.payInvoice(invoice) }) {
                is PayInvoiceSuccessResponse -> return
                else -> unexpected(result)
            }
        }

        /** What the wallet holds, in sats. */
        suspend fun balanceSats(): Long =
            when (val result = request(QUERY_TIMEOUT_MS) { it.getBalance() }) {
                is GetBalanceSuccessResponse -> (result.result?.balance ?: 0L) / MSATS_PER_SAT
                else -> unexpected(result)
            }

        /** The wallet's latest payments, newest first. */
        suspend fun transactions(limit: Int = HISTORY_LIMIT): List<WalletTransaction> =
            when (val result = request(QUERY_TIMEOUT_MS) { it.listTransactions(null, null, limit) }) {
                is ListTransactionsSuccessResponse -> {
                    result.result
                        ?.transactions
                        .orEmpty()
                        .map { it.toTransaction() }
                        .sortedByDescending { it.createdAt }
                }

                else -> {
                    unexpected(result)
                }
            }

        /** Sends one NIP-47 request built by [build] and returns the wallet's answer. */
        private suspend fun request(
            timeoutMillis: Long,
            build: suspend (Nip47Client) -> NwcRequestEvent,
        ): Response? {
            val prefs = context.walletStore.data.first()
            val walletKey = prefs[WALLET_KEY] ?: walletError("No wallet connected")
            val relayText = prefs[RELAY] ?: walletError("No wallet connected")
            val relay = RelayUrl.parse(relayText) ?: walletError("The wallet's relay is invalid")
            val normalized =
                RelayUrlNormalizer.normalizeOrNull(relayText) ?: walletError("The wallet's relay is invalid")
            val signer = keys.use(KeySlot.Wallet) { secret -> NostrSignerInternal(KeyPair(secret.copyOf())) }
            val client = Nip47Client(walletKey, normalized, signer)
            val request = build(client)
            val response =
                coroutineScope {
                    // Listen before asking, so a fast wallet's answer isn't missed.
                    val answer =
                        async(start = CoroutineStart.UNDISPATCHED) {
                            withTimeoutOrNull(timeoutMillis) {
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
            return client.parseResponse(
                NwcResponseEvent(
                    response.id,
                    response.pubKey,
                    response.createdAt,
                    response.tags,
                    response.content,
                    response.sig,
                ),
            )
        }

        private companion object {
            val WALLET_KEY = stringPreferencesKey("wallet_pubkey")
            val RELAY = stringPreferencesKey("relay")
            val LUD16 = stringPreferencesKey("lud16")
            const val SECRET_BYTES = 32
            const val PAY_TIMEOUT_MS = 60_000L
            const val QUERY_TIMEOUT_MS = 20_000L
            const val HISTORY_LIMIT = 50
            const val MSATS_PER_SAT = 1000L
        }
    }

private fun walletError(message: String): Nothing = throw WalletException(message)

private fun unexpected(result: Response?): Nothing =
    if (result is IErrorResponseLike) {
        walletError(result.errorMessage() ?: "The wallet refused")
    } else {
        walletError("The wallet sent an unexpected answer")
    }

/** One payment, in or out. */
data class WalletTransaction(
    val incoming: Boolean,
    val sats: Long,
    val feeSats: Long,
    val description: String?,
    val createdAt: Long,
    val settled: Boolean,
)

private fun NwcTransaction.toTransaction() =
    WalletTransaction(
        incoming = type == "incoming",
        sats = (amount ?: 0L) / MSATS,
        feeSats = (fees_paid ?: 0L) / MSATS,
        description = description?.takeIf { it.isNotBlank() },
        createdAt = settled_at ?: created_at ?: 0L,
        settled = settled_at != null || state == "settled",
    )

private const val MSATS = 1000L
