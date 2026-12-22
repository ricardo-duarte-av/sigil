package pt.aguiarvieira.sigil.core.data.status

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.flow.first
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.sync.OutboxRouter
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.data.write.Publisher
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject
import javax.inject.Singleton

/** A NIP-38 status (kind 30315): what someone is up to ([GENERAL]) or listening to ([MUSIC]). */
data class UserStatus(
    val type: String,
    val content: String,
    /** A link it points at (`r`), if any. */
    val url: String?,
) {
    companion object {
        const val GENERAL = "general"
        const val MUSIC = "music"
    }
}

/** Reads people's statuses from their relays, and sets the account's own. */
@Singleton
class UserStatuses
    @Inject
    constructor(
        private val sync: NostrSync,
        private val router: OutboxRouter,
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val publisher: Publisher,
    ) {
        /** [key]'s current statuses, general first; cleared and expired ones are left out. */
        suspend fun of(key: PublicKey): List<UserStatus> {
            val relays = (router.route(listOf(key.hex)).keys + DefaultRelays.indexers).distinct()
            val filter = Filter(kinds = listOf(KIND), authors = listOf(key.hex), limit = LIMIT)
            val newest = mutableMapOf<String, Event>()
            sync.fetch(relays, listOf(filter), ingest = false) { event ->
                val type = tag(event.tags, "d") ?: return@fetch
                if (event.createdAt > (newest[type]?.createdAt ?: -1)) newest[type] = event
            }
            return current(newest.values.toList(), System.currentTimeMillis() / MILLIS)
        }

        /** Sets the account's general status; blank clears it. */
        suspend fun set(content: String): PublishOutcome {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val tags = arrayOf(arrayOf("d", UserStatus.GENERAL))
            val event = signer.sign<Event>(System.currentTimeMillis() / MILLIS, KIND, tags, content.trim())
            return publisher.publish(event)
        }

        companion object {
            const val KIND = 30315
            private const val LIMIT = 10
            private const val MILLIS = 1000L

            private fun tag(
                tags: Array<Array<String>>,
                name: String,
            ) = tags.firstOrNull { it.size > 1 && it[0] == name }?.get(1)

            /** The newest status of each type, as shown: not blank and not past its `expiration`. */
            fun current(
                events: List<Event>,
                now: Long,
            ): List<UserStatus> =
                events
                    .filter { event ->
                        event.content.isNotBlank() &&
                            (tag(event.tags, "expiration")?.toLongOrNull()?.let { it > now } ?: true)
                    }.mapNotNull { event ->
                        val type = tag(event.tags, "d") ?: return@mapNotNull null
                        UserStatus(
                            type = type,
                            content = event.content.trim(),
                            url = tag(event.tags, "r")?.takeIf { it.startsWith("https://") },
                        )
                    }.sortedBy { if (it.type == UserStatus.GENERAL) 0 else 1 }
        }
    }
