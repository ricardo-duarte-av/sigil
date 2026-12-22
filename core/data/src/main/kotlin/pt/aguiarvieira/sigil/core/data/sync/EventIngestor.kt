package pt.aguiarvieira.sigil.core.data.sync

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import pt.aguiarvieira.sigil.core.data.dm.Nip04
import pt.aguiarvieira.sigil.core.data.dm.Nip17
import pt.aguiarvieira.sigil.core.data.lists.PeopleLists
import pt.aguiarvieira.sigil.core.data.poll.NoteKinds
import pt.aguiarvieira.sigil.core.data.reaction.NostrEmoji
import pt.aguiarvieira.sigil.core.data.zap.ZapReceipts
import pt.aguiarvieira.sigil.core.database.DeletionEntity
import pt.aguiarvieira.sigil.core.database.GiftWrapEntity
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.database.NoteEntity
import pt.aguiarvieira.sigil.core.database.ReactionEntity
import pt.aguiarvieira.sigil.core.nostr.MachinePayload
import pt.aguiarvieira.sigil.core.nostr.NostrContent
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Turns verified events into cache rows. Handles the kinds M1 reads: profiles (0), notes (1),
 * follow lists (3), reposts (6, 16) and relay lists (10002). Everything else is ignored for now.
 */
@Singleton
class EventIngestor
    @Inject
    constructor(
        private val dao: NostrDao,
    ) {
        suspend fun ingest(event: Event) {
            when (event.kind) {
                KIND_METADATA -> {
                    ingestProfile(event)
                }

                KIND_NOTE -> {
                    // Bots posting JSON or encrypted blobs as notes: nobody reads them, so they aren't kept.
                    if (!MachinePayload.matches(event.content) && !dao.isDeleted(event.id)) {
                        dao.insertNotes(listOf(note(event, repostedId = null)))
                    }
                }

                KIND_FOLLOWS -> {
                    dao.upsertFollowListIfNewer(
                        event.pubKey,
                        event.createdAt,
                        Nip10
                            .tagValues(event.tags, "p")
                            .filter(::isHexKey)
                            .distinct()
                            .joinToString("\n"),
                        tagsToJson(event.tags),
                        event.content,
                    )
                }

                KIND_REACTION -> {
                    ingestReaction(event)
                }

                KIND_MUTE_LIST, KIND_INTERESTS, KIND_BOOKMARKS -> {
                    ingestList(event)
                }

                KIND_REPOST, KIND_GENERIC_REPOST -> {
                    ingestRepost(event)
                }

                KIND_RELAY_LIST -> {
                    ingestRelayList(event)
                }

                else -> {
                    ingestOther(event)
                }
            }
        }

        /** Messaging, zaps and deletions. */
        private suspend fun ingestOther(event: Event) {
            when (event.kind) {
                Nip17.KIND_DM_RELAYS -> {
                    val relays = Nip10.tagValues(event.tags, "relay").mapNotNull(RelayUrl::parse).distinct()
                    dao.upsertDmRelaysIfNewer(event.pubKey, event.createdAt, relays.joinToString("\n") { it.value })
                }

                Nip17.KIND_GIFT_WRAP, Nip04.KIND_DM -> {
                    // Still sealed: opened later, by DirectMessages, with the account's signer.
                    // Kind 4s carry their real time: an old one (history, on the first fetch) isn't news.
                    val old = event.kind == Nip04.KIND_DM && event.createdAt < System.currentTimeMillis() / MILLIS - DAY
                    dao.insertGiftWrap(
                        GiftWrapEntity(
                            event.id,
                            event.toJson(),
                            event.createdAt,
                            GiftWrapEntity.PENDING,
                            announced = old
                        ),
                    )
                }

                ZapReceipts.KIND -> {
                    ZapReceipts
                        .parse(event.id, event.createdAt, event.tags.map { it.toList() }, signer = event.pubKey)
                        ?.let { dao.insertZap(it) }
                }

                NostrContent.KIND_ARTICLE -> {
                    ingestArticle(event)
                }

                PeopleLists.KIND_FOLLOW_SET -> {
                    ingestPeopleList(event)
                }

                NoteKinds.KIND_POLL, NoteKinds.KIND_HIGHLIGHT, NoteKinds.KIND_POLL_RESPONSE, NoteKinds.KIND_FILE,
                NoteKinds.KIND_PICTURE, NoteKinds.KIND_VIDEO, NoteKinds.KIND_SHORT_VIDEO,
                -> {
                    ingestPollOrHighlight(event)
                }

                KIND_DELETION -> {
                    ingestDeletion(event)
                }

                else -> {}
            }
        }

        /**
         * NIP-09: an author retracts their own events (`e`), or the versions of their people lists
         * up to the deletion (`a`). A deletion can't touch anyone else's.
         */
        private suspend fun ingestDeletion(event: Event) {
            Nip10.tagValues(event.tags, "a").forEach { address ->
                val parts = address.split(":", limit = ADDRESS_PARTS)
                val ownList =
                    parts.size == ADDRESS_PARTS && parts[0] == "${PeopleLists.KIND_FOLLOW_SET}" &&
                        parts[1] == event.pubKey
                if (ownList) {
                    dao.deletePeopleList(
                        PeopleLists.storedAddress(event.pubKey, parts[2]),
                        event.pubKey,
                        event.createdAt
                    )
                }
            }
            val ids = Nip10.tagValues(event.tags, "e").filter(::isHexKey).distinct()
            if (ids.isNotEmpty()) dao.deleteEvents(ids.map { DeletionEntity(it, event.pubKey) }, ids, event.pubKey)
        }

        /** NIP-88 polls and their responses, NIP-84 highlights. */
        private suspend fun ingestPollOrHighlight(event: Event) {
            if (event.kind == NoteKinds.KIND_POLL_RESPONSE) {
                val pollId = Nip10.tagValues(event.tags, "e").firstOrNull()?.takeIf(::isHexKey) ?: return
                val picked = Nip10.tagValues(event.tags, "response").distinct()
                if (picked.isNotEmpty()) {
                    dao.upsertPollVoteIfNewer(pollId, event.pubKey, event.createdAt, picked.joinToString("\n"))
                }
            } else if (!dao.isDeleted(event.id)) {
                // Shown in feeds like notes; a highlight's `e` names its source, not a parent.
                dao.insertNotes(listOf(note(event, repostedId = null).copy(rootId = null, replyToId = null)))
            }
        }

        /** NIP-51 follow sets; the old kind-30000 mute and pin lists aren't people lists. */
        private suspend fun ingestPeopleList(event: Event) {
            val d = Nip10.tagValues(event.tags, "d").firstOrNull()?.takeIf { it !in PeopleLists.LEGACY } ?: return
            val title =
                (Nip10.tagValues(event.tags, "title") + Nip10.tagValues(event.tags, "name"))
                    .firstOrNull { it.isNotBlank() } ?: d
            dao.upsertPeopleListIfNewer(
                address = PeopleLists.storedAddress(event.pubKey, d),
                pubkey = event.pubKey,
                d = d,
                createdAt = event.createdAt,
                title = title,
                members =
                    Nip10
                        .tagValues(event.tags, "p")
                        .filter(::isHexKey)
                        .distinct()
                        .joinToString("\n"),
                tags = tagsToJson(event.tags),
                content = event.content,
            )
        }

        /** NIP-23: the newest version per author and `d` tag. */
        private suspend fun ingestArticle(event: Event) {
            val tags = event.tags.filter { it.size > 1 }.groupBy({ it[0] }, { it[1] })
            val d = tags["d"]?.firstOrNull() ?: return
            dao.upsertArticleIfNewer(
                address = "${event.pubKey}:$d",
                id = event.id,
                pubkey = event.pubKey,
                d = d,
                createdAt = event.createdAt,
                publishedAt = tags["published_at"]?.firstOrNull()?.toLongOrNull() ?: event.createdAt,
                title = tags["title"]?.firstOrNull(),
                summary = tags["summary"]?.firstOrNull(),
                image = tags["image"]?.firstOrNull(),
                content = event.content,
                hashtags =
                    tags["t"]
                        .orEmpty()
                        .map { it.lowercase() }
                        .distinct()
                        .joinToString("\n"),
            )
        }

        private suspend fun ingestProfile(event: Event) {
            val json = runCatching { Json.parseToJsonElement(event.content).jsonObject }.getOrNull() ?: return

            fun field(vararg names: String): String? =
                names.firstNotNullOfOrNull { name ->
                    (json[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                }
            dao.upsertProfileIfNewer(
                pubkey = event.pubKey,
                createdAt = event.createdAt,
                name = field("name", "username"),
                displayName = field("display_name", "displayName"),
                picture = field("picture", "image"),
                banner = field("banner"),
                about = field("about"),
                nip05 = field("nip05"),
                // Older profiles carry a bech32 LNURL (LUD-06) instead; Lnurl resolves either.
                lud16 = field("lud16", "lud06"),
                website = field("website"),
            )
        }

        /** NIP-51 lists kept whole (tags and content), so an edit can keep what other clients put there. */
        private suspend fun ingestList(event: Event) {
            val tags = tagsToJson(event.tags)
            when (event.kind) {
                KIND_MUTE_LIST -> dao.upsertMuteListIfNewer(event.pubKey, event.createdAt, tags, event.content)
                KIND_INTERESTS -> dao.upsertInterestListIfNewer(event.pubKey, event.createdAt, tags, event.content)
                else -> dao.upsertBookmarkListIfNewer(event.pubKey, event.createdAt, tags, event.content)
            }
        }

        private suspend fun ingestRepost(event: Event) {
            val repostedId = Nip10.tagValues(event.tags, "e").lastOrNull()?.takeIf(::isHexKey)
            dao.insertNotes(listOf(note(event, repostedId)))
            // NIP-18: the content may carry the reposted note itself. It is only trusted once verified.
            val inner = event.content.takeIf { it.startsWith("{") }?.let { Event.fromJsonOrNull(it) } ?: return
            val isTheTarget = inner.id == repostedId && inner.kind == KIND_NOTE
            if (isTheTarget && inner.verify()) ingest(inner)
        }

        /** NIP-25: the reacted-to note is the last `e` tag. */
        private suspend fun ingestReaction(event: Event) {
            val noteId = Nip10.tagValues(event.tags, "e").lastOrNull()?.takeIf(::isHexKey) ?: return
            val noteAuthor = Nip10.tagValues(event.tags, "p").lastOrNull()?.takeIf(::isHexKey)
            val image = NostrEmoji.reactionImage(event.content, event.tags.map { it.toList() })
            dao.insertReaction(
                ReactionEntity(event.id, event.pubKey, noteId, event.content, event.createdAt, noteAuthor, image),
            )
        }

        private suspend fun ingestRelayList(event: Event) {
            val read = mutableListOf<String>()
            val write = mutableListOf<String>()
            event.tags.filter { it.size >= 2 && it[0] == "r" }.forEach { tag ->
                val url = RelayUrl.parse(tag[1])?.value ?: return@forEach
                when (tag.getOrNull(2)) {
                    "read" -> {
                        read += url
                    }

                    "write" -> {
                        write += url
                    }

                    else -> {
                        read += url
                        write += url
                    }
                }
            }
            dao.upsertRelayListIfNewer(
                event.pubKey,
                event.createdAt,
                read.distinct().joinToString("\n"),
                write.distinct().joinToString("\n"),
            )
        }

        private fun note(
            event: Event,
            repostedId: String?,
        ): NoteEntity {
            val thread = if (repostedId == null) Nip10.thread(event.tags) else Nip10.Thread(null, null)
            return NoteEntity(
                id = event.id,
                pubkey = event.pubKey,
                kind = event.kind,
                createdAt = event.createdAt,
                content = event.content,
                tags = tagsToJson(event.tags),
                sig = event.sig,
                rootId = thread.rootId,
                replyToId = thread.replyToId,
                repostedId = repostedId,
            )
        }

        companion object {
            const val KIND_METADATA = 0
            const val KIND_NOTE = 1
            const val KIND_FOLLOWS = 3
            const val KIND_REPOST = 6
            const val KIND_REACTION = 7
            const val KIND_GENERIC_REPOST = 16
            const val KIND_RELAY_LIST = 10002
            const val KIND_MUTE_LIST = 10000
            const val KIND_INTERESTS = 10015
            const val KIND_BOOKMARKS = 10003
            const val KIND_DELETION = 5
            private const val MILLIS = 1000L
            private const val DAY = 24 * 60 * 60L
            private const val ADDRESS_PARTS = 3

            private val HEX_KEY = Regex("^[0-9a-f]{64}$")

            fun isHexKey(value: String) = HEX_KEY.matches(value)

            fun tagsToJson(tags: Array<Array<String>>): String =
                JsonArray(tags.map { tag -> JsonArray(tag.map(::JsonPrimitive)) }).toString()

            fun tagsFromJson(json: String): List<List<String>> =
                runCatching {
                    (Json.parseToJsonElement(json) as JsonArray).map { tag ->
                        (tag as JsonArray).map { (it as JsonPrimitive).content }
                    }
                }.getOrDefault(emptyList())
        }
    }
