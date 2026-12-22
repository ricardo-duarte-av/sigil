package pt.aguiarvieira.sigil.core.data.write

import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlinx.coroutines.flow.first
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.poll.NoteKinds
import javax.inject.Inject
import javax.inject.Singleton

/** What a highlight quotes from: a note ([eventId]) or an article ([address]), by [author]. */
data class HighlightSource(
    val author: String,
    val eventId: String? = null,
    val address: String? = null,
)

/** Publishes NIP-84 highlights (kind 9802): a passage, where it's from, and an optional comment. */
@Singleton
class Highlights
    @Inject
    constructor(
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val publisher: Publisher,
    ) {
        suspend fun publish(
            passage: String,
            comment: String,
            source: HighlightSource,
        ): PublishOutcome {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val event =
                signer.sign<Event>(
                    System.currentTimeMillis() / MILLIS,
                    NoteKinds.KIND_HIGHLIGHT,
                    tags(comment, source).map { it.toTypedArray() }.toTypedArray(),
                    passage.trim(),
                )
            return publisher.publish(event)
        }

        companion object {
            private const val MILLIS = 1000L

            fun tags(
                comment: String,
                source: HighlightSource,
            ): List<List<String>> =
                buildList {
                    source.eventId?.let { add(listOf("e", it)) }
                    source.address?.let { add(listOf("a", it)) }
                    add(listOf("p", source.author, "", "author"))
                    comment.trim().takeIf { it.isNotEmpty() }?.let { add(listOf("comment", it)) }
                }
        }
    }
