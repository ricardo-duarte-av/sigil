package pt.aguiarvieira.sigil.core.data.notifications

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.sync.OutboxRouter
import pt.aguiarvieira.sigil.core.data.zap.ZapReceipts
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.database.NotificationRow
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import pt.aguiarvieira.sigil.core.relay.RelayMessage
import javax.inject.Inject
import javax.inject.Singleton

private val Context.notificationStore by preferencesDataStore(name = "notifications")

/** What a notification is about. */
enum class NotificationKind { Reply, Repost, Reaction, Zap }

/** A reply, mention, repost, reaction or zap by [actor]. */
data class Notification(
    val id: String,
    val kind: NotificationKind,
    val actor: PublicKey,
    val actorName: String?,
    val actorPicture: String?,
    val createdAt: Long,
    /** The note it's about: the reply itself for [NotificationKind.Reply], else the account's note. */
    val noteId: String?,
    /** The reply's text, or the reaction (`+`, an emoji…). Empty for reposts. */
    val content: String,
    /** The text of [noteId], if cached. */
    val noteContent: String?,
    /** For [NotificationKind.Zap]: how many sats. */
    val sats: Long = 0,
    /** An anonymous zap: nobody to name or open. */
    val anonymous: Boolean = false,
)

/**
 * The account's notifications, read from its inbox relays (NIP-65 read relays, where others send
 * what tags it), and how many arrived since the user last looked.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class Notifications
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val dao: NostrDao,
        private val sync: NostrSync,
        private val router: OutboxRouter,
        private val repository: NostrRepository,
    ) {
        fun feed(
            account: PublicKey,
            limit: Int,
        ): Flow<List<Notification>> =
            combine(dao.notifications(account.hex, pTag(account), limit), repository.mutes) { rows, mutes ->
                // Muted people's replies, reactions and reposts don't show either.
                rows.mapNotNull { it.toNotification() }.filterNot { it.actor.hex in mutes.people }
            }

        /** Notifications newer than the last [markSeen]. */
        fun unread(account: PublicKey): Flow<Int> =
            context.notificationStore.data
                .map { it[seenKey(account)] ?: 0L }
                .flatMapLatest { seen -> dao.notificationsSince(account.hex, pTag(account), seen) }

        suspend fun markSeen(account: PublicKey) {
            val now = System.currentTimeMillis() / MILLIS
            context.notificationStore.edit { it[seenKey(account)] = now }
        }

        /** When the user last looked (epoch seconds), 0 if never. */
        suspend fun seenAt(account: PublicKey): Long = context.notificationStore.data.first()[seenKey(account)] ?: 0L

        /** Fetches recent notifications, and the account's notes they're about if not cached. */
        suspend fun sync(account: PublicKey) {
            sync.fetch(inbox(account), listOf(filter(account, since = null)))
            val targets = dao.reactedNoteIds(account.hex, TARGETS)
            val missing = targets.distinct() - dao.knownNotes(targets.distinct()).toSet()
            if (missing.isNotEmpty()) {
                sync.fetch(router.route(listOf(account.hex)).keys, listOf(Filter(ids = missing)))
            }
            // Whoever replied or reacted, so they show with a name.
            val actors =
                dao
                    .notifications(account.hex, pTag(account), LIMIT)
                    .first()
                    .map { it.actor }
                    .distinct()
            val nameless = actors - dao.knownProfiles(actors).toSet()
            if (nameless.isNotEmpty()) {
                sync.fetch(
                    DefaultRelays.indexers + DefaultRelays.starters,
                    nameless.chunked(LIMIT).map { Filter(authors = it, kinds = listOf(KIND_METADATA)) },
                )
            }
        }

        /** Keeps a subscription open on the inbox relays for new notifications while collected. */
        fun live(account: PublicKey): Flow<RelayMessage> =
            flow {
                val since = System.currentTimeMillis() / MILLIS
                emitAll(sync.live(inbox(account), listOf(filter(account, since))))
            }

        private fun filter(
            account: PublicKey,
            since: Long?,
        ) = Filter(kinds = KINDS, tags = mapOf("p" to listOf(account.hex)), since = since, limit = LIMIT)

        private suspend fun inbox(account: PublicKey): List<RelayUrl> {
            val read =
                dao
                    .relayLists(listOf(account.hex))
                    .firstOrNull()
                    ?.read
                    ?.lineSequence()
                    ?.mapNotNull(RelayUrl::parse)
                    ?.toList()
                    .orEmpty()
            return read.ifEmpty { DefaultRelays.starters }
        }

        private fun NotificationRow.toNotification(): Notification? {
            val key = PublicKey.parse(actor) ?: return null
            val kind =
                when (this.kind) {
                    KIND_NOTE -> NotificationKind.Reply
                    KIND_REACTION -> NotificationKind.Reaction
                    ZapReceipts.KIND -> NotificationKind.Zap
                    else -> NotificationKind.Repost
                }
            return Notification(
                id,
                kind,
                key,
                actorName.takeUnless { anonymous },
                actorPicture.takeUnless { anonymous },
                createdAt,
                noteId,
                content,
                noteContent,
                sats = msats / MSATS_PER_SAT,
                anonymous = anonymous,
            )
        }

        companion object {
            private const val MILLIS = 1000
            private const val LIMIT = 300
            private const val TARGETS = 300
            private const val KIND_NOTE = 1
            private const val KIND_METADATA = 0
            private const val KIND_REACTION = 7
            private const val MSATS_PER_SAT = 1000
            private val KINDS = listOf(1, 6, 7, 16, ZapReceipts.KIND)

            private fun pTag(account: PublicKey) = "%[\"p\",\"${account.hex}\"%"

            private fun seenKey(account: PublicKey) = longPreferencesKey("seen_${account.hex}")
        }
    }
