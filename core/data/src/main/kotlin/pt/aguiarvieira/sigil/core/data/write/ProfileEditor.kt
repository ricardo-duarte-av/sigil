package pt.aguiarvieira.sigil.core.data.write

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor.Companion.KIND_METADATA
import pt.aguiarvieira.sigil.core.data.sync.NostrSync
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.nostr.DefaultRelays
import pt.aguiarvieira.sigil.core.nostr.RelayUrl
import javax.inject.Inject
import javax.inject.Singleton

/** The profile fields Sigil edits (NIP-01 / NIP-24 kind-0 metadata). Blank means "not set". */
data class ProfileFields(
    val displayName: String = "",
    val name: String = "",
    val about: String = "",
    val picture: String = "",
    val banner: String = "",
    val website: String = "",
    val nip05: String = "",
    val lud16: String = "",
)

/** The account's current profile as the relays have it, ready to edit. */
data class ProfileDraft(
    val fields: ProfileFields,
    /** The whole metadata object, so fields other clients set survive the edit. */
    val raw: JsonObject,
    /** Whether any relay had a profile at all (false: the edit starts from nothing). */
    val found: Boolean,
)

/**
 * Edits the account's kind-0 profile. A kind-0 event replaces the whole profile, so an edit starts
 * from the newest one the relays have, not the cache (which keeps only the fields Sigil shows),
 * and keeps every field it doesn't manage.
 */
@Singleton
class ProfileEditor
    @Inject
    constructor(
        private val accounts: AccountStore,
        private val signers: SignerProvider,
        private val sync: NostrSync,
        private val dao: NostrDao,
        private val publisher: Publisher,
    ) {
        /** Fetches the newest profile from the account's write relays and the indexers. */
        suspend fun load(): ProfileDraft {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val me = account.key.hex
            val write =
                dao
                    .relayLists(listOf(me))
                    .firstOrNull()
                    ?.write
                    .toRelays()
            var newest: Event? = null
            sync.fetch(
                (write + DefaultRelays.indexers).distinct(),
                listOf(Filter(authors = listOf(me), kinds = listOf(KIND_METADATA))),
            ) { event ->
                if (event.pubKey == me && event.kind == KIND_METADATA) {
                    newest = listOfNotNull(newest, event).maxBy { it.createdAt }
                }
            }
            val raw = newest?.let { parse(it.content) } ?: JsonObject(emptyMap())
            return ProfileDraft(fieldsOf(raw), raw, found = newest != null)
        }

        /** Signs and publishes [fields] over [draft]'s metadata (none: a profile from scratch). */
        suspend fun save(
            draft: ProfileDraft?,
            fields: ProfileFields,
        ): PublishOutcome {
            val account = accounts.account.first() ?: throw ReadOnlyAccountException()
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val event =
                signer.sign<Event>(
                    createdAt = System.currentTimeMillis() / MILLIS,
                    kind = KIND_METADATA,
                    tags = emptyArray(),
                    content = merge(draft?.raw ?: JsonObject(emptyMap()), fields).toString(),
                )
            return publisher.publish(event)
        }

        companion object {
            private const val MILLIS = 1000L

            /** Keys Sigil writes, plus the deprecated spellings it replaces (NIP-24). */
            private val MANAGED =
                setOf(
                    "display_name",
                    "displayName",
                    "name",
                    "username",
                    "about",
                    "picture",
                    "image",
                    "banner",
                    "website",
                    "nip05",
                    "lud16",
                )

            internal fun parse(content: String): JsonObject? =
                runCatching { Json.parseToJsonElement(content).jsonObject }.getOrNull()

            internal fun fieldsOf(raw: JsonObject): ProfileFields {
                fun field(vararg names: String): String =
                    names
                        .firstNotNullOfOrNull { name ->
                            (raw[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                        }.orEmpty()
                return ProfileFields(
                    displayName = field("display_name", "displayName"),
                    name = field("name", "username"),
                    about = field("about"),
                    picture = field("picture", "image"),
                    banner = field("banner"),
                    website = field("website"),
                    nip05 = field("nip05"),
                    lud16 = field("lud16"),
                )
            }

            /** [raw] with Sigil's fields replaced by [fields]: blanks are removed, everything else kept. */
            internal fun merge(
                raw: JsonObject,
                fields: ProfileFields,
            ): JsonObject =
                buildJsonObject {
                    raw.forEach { (key, value) -> if (key !in MANAGED) put(key, value) }
                    listOf(
                        "name" to fields.name,
                        "display_name" to fields.displayName,
                        "about" to fields.about,
                        "picture" to fields.picture,
                        "banner" to fields.banner,
                        "website" to fields.website,
                        "nip05" to fields.nip05,
                        "lud16" to fields.lud16,
                    ).forEach { (key, value) ->
                        // About keeps its inner line breaks; the rest are single values.
                        val text = if (key == "about") value.trim() else value.trim().replace('\n', ' ')
                        if (text.isNotEmpty()) put(key, JsonPrimitive(text))
                    }
                }
        }
    }

private fun String?.toRelays(): List<RelayUrl> =
    this
        ?.lineSequence()
        ?.mapNotNull(RelayUrl::parse)
        ?.toList()
        .orEmpty()
