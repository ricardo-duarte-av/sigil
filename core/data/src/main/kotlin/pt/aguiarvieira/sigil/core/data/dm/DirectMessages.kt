package pt.aguiarvieira.sigil.core.data.dm

import android.net.Uri
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.aguiarvieira.sigil.core.data.account.Account
import pt.aguiarvieira.sigil.core.data.account.BunkerException
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.media.Blossom
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.data.write.PublishOutcome
import pt.aguiarvieira.sigil.core.data.write.Publisher
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import pt.aguiarvieira.sigil.core.database.GiftWrapEntity
import pt.aguiarvieira.sigil.core.database.MessageEntity
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.database.RoomRow
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import pt.aguiarvieira.sigil.core.relay.RelayMessage
import javax.inject.Inject
import javax.inject.Singleton

/** What [DirectMessages.send] sends. */
sealed interface Outgoing {
    data class Text(
        val content: String,
        val replyTo: String? = null,
    ) : Outgoing

    /** A photo or video picked on the phone, encrypted before upload (NIP-17 kind 15). */
    data class File(
        val uri: Uri,
    ) : Outgoing

    /** [emoji] on the message [id] by [author], of [kind]. */
    data class Reaction(
        val emoji: String,
        val id: String,
        val author: String,
        val kind: Int,
    ) : Outgoing
}

/** Private messages nobody has been told about: opened ones, and a count of still-sealed ones. */
data class Unannounced(
    val messages: List<MessageEntity>,
    val sealed: Int,
    val wrapIds: List<String>,
)

/** Whether the people in a conversation can be messaged, and where. */
data class Delivery(
    /** Participants with no relays at all to deliver to (no inbox list, no relay list). */
    val unreachable: Set<String>,
    /** Participants who never set up a NIP-17 inbox; their wraps go to their read relays instead. */
    val noInbox: Set<String>,
)

/**
 * NIP-17 private messages: fetches the account's gift wraps from its inbox relays, opens them with
 * the account's signer, and sends new messages wrapped once per participant to each one's inbox.
 * Old-style NIP-04 messages ([Nip04]) are read the same way, but never sent.
 * Only opened messages are stored in the clear, and they're deleted on sign-out.
 */
@Singleton
class DirectMessages
    @Inject
    constructor(
        private val dao: NostrDao,
        private val sync: NostrSync,
        private val signers: SignerProvider,
        private val publisher: Publisher,
        private val blossom: Blossom,
    ) {
        private val opening = Mutex()

        val rooms: Flow<List<RoomRow>> = dao.rooms()

        /** Gift wraps fetched but not yet opened (an external signer may be waiting for approval). */
        val unopened: Flow<Int> = dao.pendingGiftWrapCount()

        /** For the Messages badge: messages not looked at yet, plus those still sealed. */
        val unread: Flow<Int> = combine(dao.unseenMessageCount(), unopened) { unseen, sealed -> unseen + sealed }

        /**
         * What hasn't been announced or seen yet: messages from others (opened) and how many are
         * still sealed. [Unannounced.wrapIds] are marked with [markAnnounced] once told.
         */
        suspend fun unannounced(account: Account): Unannounced {
            val wraps = dao.unannouncedGiftWraps()
            val opened = wraps.mapNotNull { it.messageId }
            val messages = dao.messagesByIds(opened).filter { it.sender != account.key.hex }
            val sealed = wraps.count { it.state == GiftWrapEntity.PENDING }
            return Unannounced(messages.sortedByDescending { it.createdAt }, sealed, wraps.map { it.id })
        }

        suspend fun markAnnounced(wrapIds: List<String>) {
            wrapIds.chunked(ID_CHUNK).forEach { dao.markGiftWrapsAnnounced(it) }
        }

        /**
         * Messages are on screen: whatever has arrived no longer needs a system notification, and
         * the messages of [room], if a conversation is open, count as read.
         */
        suspend fun markSeen(room: String? = null) {
            dao.markAllGiftWrapsAnnounced()
            room?.let { dao.markRoomSeen(it) }
        }

        fun messages(
            room: String,
            limit: Int,
        ): Flow<List<MessageEntity>> = dao.messages(room, limit)

        /** The account's inbox relays (kind 10050), or null if it never published one. */
        fun inbox(account: Account): Flow<List<RelayUrl>?> =
            dao.dmRelayList(account.key.hex).map { list -> list?.relays?.lines()?.mapNotNull(RelayUrl::parse) }

        /**
         * Fetches new gift wraps for [account] and opens what it can. Background work passes
         * [silent]: a signer app then only opens what the user told it to remember, and the rest
         * waits for Sigil to be on screen.
         */
        suspend fun sync(
            account: Account,
            silent: Boolean = false,
        ) {
            val me = account.key.hex
            // Wraps are backdated up to two days (NIP-59), so look back that far past the newest one.
            val since = dao.newestGiftWrap()?.let { it - BACKDATE_SECONDS }
            val inbox = inboxRelays(me)
            sync.fetch(
                inbox,
                listOf(Filter(kinds = listOf(Nip17.KIND_GIFT_WRAP), tags = mapOf("p" to listOf(me)), since = since)),
            )
            // Old-style (NIP-04) messages wait beside the wraps; they're never backdated.
            sync.fetch(Nip04.relays(inbox, dao.relayLists(listOf(me)).firstOrNull()), Nip04.filters(me, since))
            open(account, silent)
        }

        /**
         * Opens pending gift wraps. Stops at the first one the signer won't open right now (not
         * approved, timed out), so a signer app isn't asked again and again; those stay pending.
         */
        suspend fun open(
            account: Account,
            silent: Boolean = false,
        ) {
            val signer = (if (silent) signers.silentSignerFor(account) else signers.signerFor(account)) ?: return
            opening.withLock {
                for (wrap in dao.pendingGiftWraps(OPEN_BATCH)) {
                    val event = Event.fromJsonOrNull(wrap.json)
                    val state =
                        try {
                            event ?: throw NotAMessageException("unparseable")
                            val message =
                                if (event.kind == Nip04.KIND_DM) {
                                    Nip04.open(event, signer, account.key.hex)
                                } else {
                                    Nip17.open(event, signer)
                                }
                            store(account.key.hex, message)
                            dao.markGiftWrapOpened(wrap.id, message.id)
                            continue
                        } catch (_: TimeoutCancellationException) {
                            return@withLock // A bunker that didn't answer: try again later.
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: SignerExceptions) {
                            if (e.isRetryable()) return@withLock
                            GiftWrapEntity.UNREADABLE
                        } catch (_: BunkerException) {
                            return@withLock // A bunker's error may be a refusal, not a bad message: keep it.
                        } catch (
                            @Suppress("TooGenericExceptionCaught") _: Exception,
                        ) {
                            GiftWrapEntity.UNREADABLE
                        }
                    dao.setGiftWrapState(wrap.id, state)
                }
            }
        }

        /**
         * Sends [message] (text, an encrypted file, or a reaction) to the other participants of
         * [room]. The local copy shows at once.
         */
        suspend fun send(
            account: Account,
            room: String,
            message: Outgoing,
        ): PublishOutcome {
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val me = account.key.hex
            val others = Nip17.participants(me, room) - me
            val outgoing =
                when (message) {
                    is Outgoing.Text -> {
                        Nip17.compose(message.content, others, signer, message.replyTo)
                    }

                    is Outgoing.File -> {
                        Nip17.composeFile(blossom.uploadSealed(message.uri), others, signer)
                    }

                    is Outgoing.Reaction -> {
                        Nip17.composeReaction(message.emoji, message.id, message.author, message.kind, others, signer)
                    }
                }
            store(me, outgoing.message)
            val lists = deliveryLists(outgoing.wraps.map { it.first })
            var accepted = 0
            var tried = 0
            var queued = false
            for ((recipient, wrap) in outgoing.wraps) {
                val relays = lists[recipient].orEmpty()
                if (relays.isEmpty()) continue
                val outcome = publisher.publishTo(wrap, relays)
                accepted += outcome.accepted
                tried += outcome.tried
                queued = queued || outcome.queued
            }
            return PublishOutcome(accepted = accepted, tried = tried, queued = queued)
        }

        /** Who in [room] can be reached, and how. */
        suspend fun delivery(
            account: Account,
            room: String,
        ): Delivery {
            val others = Nip17.participants(account.key.hex, room) - account.key.hex
            val inboxes = dao.dmRelayLists(others.toList()).associateBy { it.pubkey }
            val noInbox = others.filter { inboxes[it]?.relays.isNullOrBlank() }.toSet()
            val lists = dao.relayLists(noInbox.toList()).associateBy { it.pubkey }
            return Delivery(unreachable = noInbox.filter { lists[it]?.read.isNullOrBlank() }.toSet(), noInbox = noInbox)
        }

        /** Publishes [relays] as the account's NIP-17 inbox (kind 10050). */
        suspend fun publishInbox(
            account: Account,
            relays: List<RelayUrl>,
        ): PublishOutcome {
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val tags = relays.map { arrayOf("relay", it.value) }.toTypedArray()
            val event = signer.sign<Event>(System.currentTimeMillis() / MILLIS, Nip17.KIND_DM_RELAYS, tags, "")
            return publisher.publish(event, extraRelays = relays)
        }

        /** Fetches the participants' profiles and inbox lists (needed before the first message to someone). */
        suspend fun refreshPeople(others: Collection<String>) {
            if (others.isEmpty()) return
            sync.fetch(
                DefaultRelays.indexers,
                others.chunked(PEOPLE_PER_FILTER).map { chunk ->
                    Filter(authors = chunk, kinds = listOf(KIND_METADATA, Nip17.KIND_DM_RELAYS, KIND_RELAY_LIST))
                },
            )
        }

        /**
         * Keeps a subscription open on the account's inbox relays while collected, opening new
         * messages as they arrive. Emits after each batch is opened. [silent] as for [sync].
         */
        @OptIn(FlowPreview::class)
        fun live(
            account: Account,
            silent: Boolean = false,
        ): Flow<Unit> =
            flow {
                val me = account.key.hex
                val since = System.currentTimeMillis() / MILLIS - BACKDATE_SECONDS
                val filter =
                    Filter(
                        kinds = listOf(Nip17.KIND_GIFT_WRAP, Nip04.KIND_DM),
                        tags = mapOf("p" to listOf(me)),
                        since = since
                    )
                emitAll(sync.live(inboxRelays(me), listOf(filter)).filter { it is RelayMessage.Received })
            }.debounce(OPEN_DEBOUNCE_MS).map { open(account, silent) }

        private suspend fun store(
            me: String,
            message: OpenedMessage,
        ) {
            if (message.kind == Nip17.KIND_REACTION) {
                val target = message.tags.firstOrNull { it.size > 1 && it[0] == "e" }?.get(1) ?: return
                dao.upsertMessageReactionIfNewer(target, message.sender, message.content, message.createdAt)
                return
            }
            dao.insertMessage(
                MessageEntity(
                    id = message.id,
                    room = Nip17.room(me, message.recipients + message.sender),
                    sender = message.sender,
                    createdAt = message.createdAt,
                    content = message.content,
                    replyTo = message.replyTo,
                    seen = message.sender == me,
                    kind = message.kind,
                    tags = EventIngestor.tagsToJson(message.tags.map { it.toTypedArray() }.toTypedArray()),
                ),
            )
        }

        /** Where to deliver each participant's wrap: their inbox list, else their read relays. */
        private suspend fun deliveryLists(pubkeys: List<String>): Map<String, List<RelayUrl>> {
            val inboxes = dao.dmRelayLists(pubkeys).associateBy { it.pubkey }
            val lists = dao.relayLists(pubkeys).associateBy { it.pubkey }
            return pubkeys.associateWith { key ->
                val inbox = inboxes[key]?.relays.toRelays()
                inbox.ifEmpty { lists[key]?.read.toRelays().take(FALLBACK_RELAYS) }
            }
        }

        /** Where the account's own wraps arrive: its inbox list, else read relays, else the starters. */
        private suspend fun inboxRelays(me: String): List<RelayUrl> =
            deliveryLists(listOf(me))[me].orEmpty().ifEmpty { DefaultRelays.starters }

        companion object {
            private const val BACKDATE_SECONDS = 2 * 24 * 60 * 60L
            private const val OPEN_BATCH = 200
            private const val ID_CHUNK = 500
            private const val FALLBACK_RELAYS = 3
            private const val MILLIS = 1000
            private const val KIND_RELAY_LIST = 10002
            private const val KIND_METADATA = 0
            private const val PEOPLE_PER_FILTER = 200
            private const val OPEN_DEBOUNCE_MS = 400L
        }
    }

private fun String?.toRelays(): List<RelayUrl> =
    this
        ?.lineSequence()
        ?.mapNotNull(RelayUrl::parse)
        ?.toList()
        .orEmpty()

/** The signer said "not now" (not approved, timed out, app missing): the message may open later. */
private fun SignerExceptions.isRetryable(): Boolean =
    this is SignerExceptions.ManuallyUnauthorizedException ||
        this is SignerExceptions.AutomaticallyUnauthorizedException ||
        this is SignerExceptions.TimedOutException ||
        this is SignerExceptions.RunningOnBackgroundWithoutAutomaticPermissionException ||
        this is SignerExceptions.SignerNotFoundException
