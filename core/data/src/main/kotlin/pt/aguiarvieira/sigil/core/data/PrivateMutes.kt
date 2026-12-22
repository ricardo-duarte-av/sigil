package pt.aguiarvieira.sigil.core.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import pt.aguiarvieira.sigil.core.data.account.Account
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import pt.aguiarvieira.sigil.core.database.NostrDao
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

private val Context.privateMutesStore by preferencesDataStore(name = "private_mutes")

/**
 * The private half of a NIP-51 mute list: tags encrypted to oneself in the list's content (NIP-44,
 * or NIP-04 from older clients). Opening them takes the signer, so it happens while Sigil is on
 * screen ([open]); what was opened is kept, by the content it came from, until that changes.
 */
@Singleton
class PrivateMutes
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val dao: NostrDao,
        private val signers: SignerProvider,
    ) {
        /** [me]'s private mute tags, as last opened (empty until then). */
        fun tags(me: String): Flow<List<List<String>>> =
            context.privateMutesStore.data
                .map { prefs -> prefs[tagsKey(me)]?.let(EventIngestor::tagsFromJson).orEmpty() }
                .distinctUntilChanged()

        /** Opens the private mutes each time the account's list changes, while collected (on screen). */
        suspend fun watch(account: Account) {
            dao
                .muteList(account.key.hex)
                .map { it?.content }
                .distinctUntilChanged()
                .collect { open(account) }
        }

        /** Opens the account's current mute-list content, unless it's already open (or empty). */
        suspend fun open(account: Account) {
            val me = account.key.hex
            val content = dao.muteListNow(me)?.content.orEmpty()
            if (content.isBlank() || context.privateMutesStore.data.first()[hashKey(me)] == hash(content)) return
            val signer = signers.signerFor(account) ?: return
            // A signer that refuses (or isn't reachable) leaves the private mutes as they were.
            val tags = runCatching { decrypt(signer, me, content) }.getOrNull() ?: return
            store(me, content, tags)
        }

        /**
         * The content for a mute list without the private tags [drop] matches: [content] itself when
         * none does (or it can't be opened), else the rest encrypted again (NIP-44).
         */
        suspend fun without(
            account: Account,
            content: String,
            drop: (List<String>) -> Boolean,
        ): String {
            val me = account.key.hex
            if (content.isBlank()) return content
            val signer = signers.signerFor(account) ?: return content
            val tags = runCatching { decrypt(signer, me, content) }.getOrNull() ?: return content
            val kept = tags.filterNot(drop)
            if (kept.size == tags.size) return content
            val sealed = signer.nip44Encrypt(toJson(kept), me)
            store(me, sealed, kept)
            return sealed
        }

        /**
         * The content for a mute list with [tag] added to its private part, encrypted (NIP-44). A
         * private part that can't be opened is never overwritten: that would lose what's in it.
         */
        suspend fun with(
            account: Account,
            content: String,
            tag: List<String>,
        ): String {
            val me = account.key.hex
            val signer = signers.signerFor(account) ?: throw ReadOnlyAccountException()
            val tags = if (content.isBlank()) emptyList() else decrypt(signer, me, content)
            val all = (tags.filterNot { it == tag } + listOf(tag))
            val sealed = signer.nip44Encrypt(toJson(all), me)
            store(me, sealed, all)
            return sealed
        }

        suspend fun clear() {
            context.privateMutesStore.edit { it.clear() }
        }

        private suspend fun decrypt(
            signer: NostrSigner,
            me: String,
            content: String,
        ): List<List<String>> {
            val json =
                if (content.contains(
                        "?iv="
                    )
                ) {
                    signer.nip04Decrypt(content, me)
                } else {
                    signer.nip44Decrypt(content, me)
                }
            return EventIngestor.tagsFromJson(json)
        }

        private suspend fun store(
            me: String,
            content: String,
            tags: List<List<String>>,
        ) {
            context.privateMutesStore.edit {
                it[hashKey(me)] = hash(content)
                it[tagsKey(me)] = toJson(tags)
            }
        }

        private fun toJson(tags: List<List<String>>) =
            EventIngestor.tagsToJson(tags.map { it.toTypedArray() }.toTypedArray())

        private fun hash(content: String): String =
            MessageDigest.getInstance("SHA-256").digest(content.toByteArray()).joinToString("") { "%02x".format(it) }

        private fun hashKey(me: String) = stringPreferencesKey("hash_$me")

        private fun tagsKey(me: String) = stringPreferencesKey("tags_$me")
    }
