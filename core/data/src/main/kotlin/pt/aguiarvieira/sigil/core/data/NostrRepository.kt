package pt.aguiarvieira.sigil.core.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What screens read: the cache only, as [Flow]s that update as events arrive. [NostrRefresh]
 * fills the cache from relays.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class NostrRepository
    @Inject
    constructor(
        private val dao: NostrDao,
    ) {
        // ---- Reads ----

        fun follows(account: PublicKey): Flow<List<String>> =
            dao.followList(account.hex).map { list ->
                list
                    ?.follows
                    ?.lines()
                    ?.filter(String::isNotEmpty)
                    .orEmpty()
            }

        /** Top-level notes and reposts by the accounts [account] follows, and their own. */
        fun homeFeed(
            account: PublicKey,
            limit: Int,
        ): Flow<List<Note>> =
            follows(account).flatMapLatest { follows ->
                dao.feed(follows + account.hex, limit).map { rows -> rows.mapNotNull { it.toNote() } }
            }

        /** Every top-level note the cache holds: what the starter relays sent for Global, and all else seen. */
        fun globalFeed(limit: Int): Flow<List<Note>> =
            dao.everything(limit).map { rows -> rows.mapNotNull { it.toNote() } }

        fun notesBy(
            author: PublicKey,
            limit: Int,
        ): Flow<List<Note>> = dao.byAuthor(author.hex, limit).map { rows -> rows.mapNotNull { it.toNote() } }

        /** One note, or null until it has arrived. */
        fun note(id: String): Flow<Note?> = dao.note(id).map { it?.toNote() }

        /** Ids of the notes [account] has liked, and of those it has reposted. */
        fun interactions(account: PublicKey): Flow<Interactions> =
            combine(dao.reactedBy(account.hex), dao.repostedBy(account.hex)) { liked, reposted ->
                Interactions(liked.toSet(), reposted.toSet())
            }

        fun profile(key: PublicKey): Flow<Profile?> = dao.profile(key.hex).map { it?.toProfile() }

        /** The cached profiles among [keys] (hex), by key. */
        fun profiles(keys: List<String>): Flow<Map<String, Profile>> =
            if (keys.isEmpty()) {
                flowOf(emptyMap())
            } else {
                dao.profiles(keys).map { rows -> rows.mapNotNull { it.toProfile() }.associateBy { it.key.hex } }
            }

        /** [noteId]'s whole thread, root first; follows the root as soon as the note itself is known. */
        fun thread(noteId: String): Flow<List<Note>> =
            dao.note(noteId).flatMapLatest { row ->
                when {
                    row == null -> flow { emit(emptyList()) }
                    else -> dao.thread(row.rootId ?: row.id).map { rows -> rows.mapNotNull { it.toNote() } }
                }
            }

        /** [key]'s NIP-65 relays in list order, or null when no list has been seen. */
        fun relayList(key: PublicKey): Flow<List<RelayEntry>?> =
            dao.relayList(key.hex).map { list ->
                list?.let { relayEntries(it.read.toRelays(), it.write.toRelays()) }
            }

        private fun String.toRelays(): List<RelayUrl> = lineSequence().mapNotNull(RelayUrl::parse).toList()
    }

/** Merges read and write lists into entries, keeping first-seen order. */
internal fun relayEntries(
    read: List<RelayUrl>,
    write: List<RelayUrl>,
): List<RelayEntry> = (read + write).distinct().map { RelayEntry(it, read = it in read, write = it in write) }
