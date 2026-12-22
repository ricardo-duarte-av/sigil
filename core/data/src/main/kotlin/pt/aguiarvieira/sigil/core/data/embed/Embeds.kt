package pt.aguiarvieira.sigil.core.data.embed

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** What notes embed: the notes they quote, previews of the pages they link, and who they mention. */
@Singleton
class Embeds
    @Inject
    constructor(
        private val repository: NostrRepository,
        private val refresh: NostrRefresh,
        private val previews: LinkPreviews,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val asked = ConcurrentHashMap.newKeySet<String>()
        private val askedProfiles = ConcurrentHashMap.newKeySet<String>()

        /** The quoted note [id], fetched (once a session) from [author]'s relays when it isn't cached. */
        fun quote(
            id: String,
            author: PublicKey?,
        ): Flow<Note?> =
            repository.note(id).onStart {
                if (asked.add(id)) scope.launch { runCatching { refresh.syncNotes(listOf(id), author) } }
            }

        suspend fun preview(url: String): LinkPreview? = previews.preview(url)

        /**
         * The names of the people a note mentions ([keys], hex), as profiles give them; profiles the
         * cache lacks are fetched (once a session per key).
         */
        fun names(keys: List<String>): Flow<Map<String, String>> =
            repository
                .profiles(keys)
                .map { profiles ->
                    profiles
                        .mapNotNull { (key, profile) ->
                            (profile.name ?: profile.handle)?.let { key to it }
                        }.toMap()
                }.onStart {
                    val missing = keys.filter(askedProfiles::add)
                    if (missing.isNotEmpty()) scope.launch { runCatching { refresh.syncMissingProfiles(missing) } }
                }
    }
