package pt.aguiarvieira.sigil.core.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor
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
        accounts: AccountStore,
        privateMutes: PrivateMutes,
        private val privateBookmarks: PrivateBookmarks,
    ) {
        // ---- Reads ----

        /** The signed-in account's mutes, applied to every feed and thread below. */
        val mutes: Flow<Mutes> =
            accounts.account
                .map { it?.key?.hex }
                .distinctUntilChanged()
                .flatMapLatest { me ->
                    if (me == null) {
                        flowOf(Mutes())
                    } else {
                        combine(dao.muteList(me), privateMutes.tags(me)) { list, hidden ->
                            Mutes.from(list?.let { EventIngestor.tagsFromJson(it.tags) }.orEmpty(), hidden)
                        }
                    }
                }.distinctUntilChanged()

        /** The hashtags the signed-in account follows (NIP-51 kind 10015), in list order. */
        val followedHashtags: Flow<List<String>> =
            accounts.account
                .map { it?.key?.hex }
                .distinctUntilChanged()
                .flatMapLatest { me ->
                    if (me == null) {
                        flowOf(emptyList())
                    } else {
                        dao.interestList(me).map { list ->
                            list?.let { Interests.hashtags(EventIngestor.tagsFromJson(it.tags)) }.orEmpty()
                        }
                    }
                }.distinctUntilChanged()

        private fun Flow<List<Note>>.unmuted(): Flow<List<Note>> =
            combine(this, mutes) { notes, mutes -> if (mutes.isEmpty) notes else notes.filterNot(mutes::hides) }

        fun follows(account: PublicKey): Flow<List<String>> =
            dao.followList(account.hex).map { list ->
                list
                    ?.follows
                    ?.lines()
                    ?.filter(String::isNotEmpty)
                    .orEmpty()
            }

        /**
         * Top-level notes and reposts by the accounts [account] follows, and their own; or, given
         * [members] (a people list's), by those alone.
         */
        fun homeFeed(
            account: PublicKey,
            limit: Int,
            members: List<String>? = null,
        ): Flow<List<Note>> =
            (if (members != null) flowOf(members) else follows(account).map { it + account.hex })
                .flatMapLatest { authors ->
                    dao.feed(authors, limit).map { rows -> rows.mapNotNull { it.toNote() } }
                }.unmuted()

        /** Every top-level note the cache holds: what the starter relays sent for Global, and all else seen. */
        fun globalFeed(limit: Int): Flow<List<Note>> =
            dao.everything(limit).map { rows -> rows.mapNotNull { it.toNote() } }.unmuted()

        /** Top-level notes tagged `#`[tag], newest first, mutes applied. */
        fun hashtagFeed(
            tag: String,
            limit: Int,
        ): Flow<List<Note>> {
            val escaped =
                Interests
                    .normalize(tag)
                    .replace("\\", "\\\\")
                    .replace("%", "\\%")
                    .replace("_", "\\_")
            return dao
                .withHashtag("%[\"t\",\"$escaped\"%", limit)
                .map { rows -> rows.mapNotNull { it.toNote() } }
                .unmuted()
        }

        fun notesBy(
            author: PublicKey,
            limit: Int,
        ): Flow<List<Note>> = dao.byAuthor(author.hex, limit).map { rows -> rows.mapNotNull { it.toNote() } }

        /** The cached notes among [ids], newest first, mutes applied. */
        fun notes(ids: List<String>): Flow<List<Note>> =
            if (ids.isEmpty()) {
                flowOf(emptyList())
            } else {
                dao.notesByIds(ids).map { rows -> rows.mapNotNull { it.toNote() } }.unmuted()
            }

        /** Cached profiles matching [query] by name or NIP-05. */
        fun searchProfiles(
            query: String,
            limit: Int,
        ): Flow<List<Profile>> {
            val escaped = query.trim().replace("%", "").replace("_", "")
            return if (escaped.length < 2) {
                flowOf(emptyList())
            } else {
                dao.searchProfiles("%$escaped%", limit).map { rows -> rows.mapNotNull { it.toProfile() } }
            }
        }

        /** One note, or null until it has arrived. */
        fun note(id: String): Flow<Note?> = dao.note(id).map { it?.toNote() }

        /** Ids of the notes [account] has liked, reposted and zapped, and every note's zapped sats. */
        fun interactions(account: PublicKey): Flow<Interactions> =
            combine(
                dao.reactionsBy(account.hex),
                dao.repostedBy(account.hex),
                dao.zappedBy(account.hex),
                dao.zapTotals(),
                bookmarks(account),
            ) { reactions, reposted, zapped, totals, bookmarks ->
                Interactions(
                    // Newest first: a note's first row is the reaction it shows.
                    reactions =
                        reactions.distinctBy { it.noteId }.associate {
                            it.noteId to
                                Reaction(it.content, it.emojiUrl)
                        },
                    reposted = reposted.toSet(),
                    zapped = zapped.toSet(),
                    zapSats = totals.associate { it.noteId to it.msats / MSATS_PER_SAT },
                    bookmarked = bookmarks.toSet(),
                )
            }

        /** The note ids in [account]'s bookmark list, public and private, newest bookmark first. */
        fun bookmarks(account: PublicKey): Flow<List<String>> =
            combine(dao.bookmarkList(account.hex), privateBookmarks.tags(account.hex)) { list, hidden ->
                (list?.let { EventIngestor.tagsFromJson(it.tags) }.orEmpty() + hidden)
                    .filter { it.size > 1 && it[0] == "e" && EventIngestor.isHexKey(it[1]) }
                    .map { it[1] }
                    .distinct()
                    .reversed()
            }

        fun profile(key: PublicKey): Flow<Profile?> = dao.profile(key.hex).map { it?.toProfile() }

        /** The cached profiles among [keys] (hex), by key. */
        fun profiles(keys: List<String>): Flow<Map<String, Profile>> =
            if (keys.isEmpty()) {
                flowOf(emptyMap())
            } else {
                // In chunks: SQLite caps how many values one query may bind.
                combine(keys.distinct().chunked(PROFILE_CHUNK).map(dao::profiles)) { chunks ->
                    chunks.asList().flatMap { rows -> rows.mapNotNull { it.toProfile() } }.associateBy { it.key.hex }
                }
            }

        /** [noteId]'s whole thread, root first; follows the root as soon as the note itself is known. */
        fun thread(noteId: String): Flow<List<Note>> =
            dao
                .note(noteId)
                .flatMapLatest { row ->
                    when {
                        row == null -> flow { emit(emptyList()) }
                        else -> dao.thread(row.rootId ?: row.id).map { rows -> rows.mapNotNull { it.toNote() } }
                    }
                }.let { thread ->
                    // The note asked for always shows; muted replies around it don't.
                    combine(thread, mutes) { notes, mutes -> notes.filter { it.id == noteId || !mutes.hides(it) } }
                }

        /** [key]'s NIP-65 relays in list order, or null when no list has been seen. */
        fun relayList(key: PublicKey): Flow<List<RelayEntry>?> =
            dao.relayList(key.hex).map { list ->
                list?.let { relayEntries(it.read.toRelays(), it.write.toRelays()) }
            }
    }

private const val MSATS_PER_SAT = 1000L

/** Keys per profile query, well under SQLite's bound-value cap. */
private const val PROFILE_CHUNK = 500

private fun String.toRelays(): List<RelayUrl> = lineSequence().mapNotNull(RelayUrl::parse).toList()

/** Merges read and write lists into entries, keeping first-seen order. */
internal fun relayEntries(
    read: List<RelayUrl>,
    write: List<RelayUrl>,
): List<RelayEntry> = (read + write).distinct().map { RelayEntry(it, read = it in read, write = it in write) }
