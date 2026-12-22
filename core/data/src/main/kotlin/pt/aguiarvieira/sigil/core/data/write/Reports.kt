package pt.aguiarvieira.sigil.core.data.write

import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlinx.coroutines.flow.first
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import javax.inject.Inject
import javax.inject.Singleton

/** Why something is reported, as NIP-56 names it. */
enum class ReportReason(
    val tag: String,
) {
    Spam("spam"),
    Nudity("nudity"),
    Profanity("profanity"),
    Illegal("illegal"),
    Impersonation("impersonation"),
    Malware("malware"),
    Other("other"),
}

/**
 * NIP-56 reports (kind 1984): a public, signed statement that a person, or one of their notes, is
 * a problem. Relays and clients that trust the reporter may act on it; Sigil itself only mutes.
 */
@Singleton
class Reports
    @Inject
    constructor(
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val publisher: Publisher,
    ) {
        suspend fun report(
            person: String,
            noteId: String?,
            reason: ReportReason,
            comment: String,
        ): PublishOutcome {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val event =
                signer.sign<Event>(
                    System.currentTimeMillis() / MILLIS,
                    KIND,
                    tags(person, noteId, reason).map { it.toTypedArray() }.toTypedArray(),
                    comment.trim(),
                )
            return publisher.publish(event)
        }

        companion object {
            const val KIND = 1984
            private const val MILLIS = 1000L

            /** A note's report names it with the reason and its author plainly; a person's names them with it. */
            fun tags(
                person: String,
                noteId: String?,
                reason: ReportReason,
            ): List<List<String>> =
                if (noteId != null) {
                    listOf(listOf("e", noteId, reason.tag), listOf("p", person))
                } else {
                    listOf(listOf("p", person, reason.tag))
                }
        }
    }
