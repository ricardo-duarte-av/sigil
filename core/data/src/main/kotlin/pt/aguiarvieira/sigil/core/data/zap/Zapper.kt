package pt.aguiarvieira.sigil.core.data.zap

import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlinx.coroutines.flow.first
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.sync.OutboxRouter
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject
import javax.inject.Singleton

/** How a zap ended. */
sealed interface ZapOutcome {
    /** The connected wallet paid it; the recipient's service will publish the receipt. */
    data object Paid : ZapOutcome

    /** No wallet is connected: [invoice] is for a wallet app to pay. */
    data class Invoice(
        val invoice: String,
    ) : ZapOutcome
}

/** Why a zap couldn't start. */
class ZapException(
    message: String,
) : Exception(message)

/**
 * NIP-57 zaps: resolves the recipient's lightning address, signs a zap request (kind 9734) with the
 * account's signer, gets an invoice for it, and pays it with the connected wallet, or hands it to a
 * wallet app. The recipient's service publishes the receipt (kind 9735) to the relays named.
 */
@Singleton
class Zapper
    @Inject
    constructor(
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val dao: NostrDao,
        private val router: OutboxRouter,
        private val lnurl: Lnurl,
        private val wallet: Wallet,
    ) {
        /** The recipient's lightning address, if their profile has one. */
        suspend fun address(recipient: PublicKey): String? =
            dao
                .profile(recipient.hex)
                .first()
                ?.lud16
                ?.trim()
                ?.takeIf { it.contains('@') || LnurlBech32.decode(it) != null }

        /** Zaps [recipient], for a note ([noteId]) or an addressable event such as a stream ([eventAddress]). */
        suspend fun zap(
            recipient: PublicKey,
            noteId: String?,
            sats: Long,
            comment: String,
            eventAddress: String? = null,
        ): ZapOutcome {
            val address = address(recipient) ?: throw ZapException("No lightning address on this profile")
            val pay = lnurl.resolve(address)
            val msats = sats * MSATS
            val request =
                if (pay.allowsNostr &&
                    pay.nostrPubkey != null
                ) {
                    zapRequest(
                        recipient,
                        listOfNotNull(noteId?.let { "e" to it }, eventAddress?.let { "a" to it }),
                        msats,
                        comment
                    )
                } else {
                    null
                }
            val invoice = lnurl.invoice(pay, msats, request?.toJson(), comment.takeIf { request == null })
            if (wallet.info.first() == null) return ZapOutcome.Invoice(invoice)
            wallet.pay(invoice)
            return ZapOutcome.Paid
        }

        /** The signed kind-9734 request: who is zapped, what, how much, and where to publish the receipt. */
        private suspend fun zapRequest(
            recipient: PublicKey,
            about: List<Pair<String, String>>,
            msats: Long,
            comment: String,
        ): Event {
            val account = accounts.account.first() ?: throw ZapException("Sign in to zap")
            val signer =
                signers.signerFor(account) ?: throw ZapException("This account is read-only: it can't sign a zap")
            // Where the recipient reads, so they see the receipt, plus a few well-read relays.
            val relays =
                (router.route(listOf(recipient.hex)).keys.map { it.value } + DefaultRelays.starters.map { it.value })
                    .distinct()
                    .take(MAX_RELAYS)
            val tags =
                buildList {
                    add(listOf("relays") + relays)
                    add(listOf("amount", msats.toString()))
                    add(listOf("p", recipient.hex))
                    about.forEach { (name, value) -> add(listOf(name, value)) }
                }
            return signer.sign(
                createdAt = System.currentTimeMillis() / MILLIS,
                kind = KIND_ZAP_REQUEST,
                tags = tags.map { it.toTypedArray() }.toTypedArray(),
                content = comment,
            )
        }

        companion object {
            const val KIND_ZAP_REQUEST = 9734
            private const val MSATS = 1000L
            private const val MILLIS = 1000L
            private const val MAX_RELAYS = 6
        }
    }
