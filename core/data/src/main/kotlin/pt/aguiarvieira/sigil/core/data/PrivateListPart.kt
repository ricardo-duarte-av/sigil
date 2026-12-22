package pt.aguiarvieira.sigil.core.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import pt.aguiarvieira.sigil.core.data.account.Account
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.data.sync.EventIngestor
import pt.aguiarvieira.sigil.core.data.write.ReadOnlyAccountException
import java.security.MessageDigest

/** Opened private list parts, per account; the file keeps its first name, from when it held only mutes. */
private val Context.privateListsStore by preferencesDataStore(name = "private_mutes")

/** Wipes every opened private list part (mutes, bookmarks), as on sign-out. */
internal suspend fun Context.clearPrivateLists() {
    privateListsStore.edit { it.clear() }
}

/**
 * The private half of a NIP-51 list: tags encrypted to oneself in the list's content (NIP-44, or
 * NIP-04 from older clients). Opening them takes the signer, so it happens while Sigil is on
 * screen ([open]); what was opened is kept, by the content it came from, until that changes.
 * [prefix] keeps each list's copy apart.
 */
internal class PrivateListPart(
    private val context: Context,
    private val signers: SignerProvider,
    private val prefix: String,
) {
    /** [me]'s private tags, as last opened (empty until then). */
    fun tags(me: String): Flow<List<List<String>>> =
        context.privateListsStore.data
            .map { prefs -> prefs[tagsKey(me)]?.let(EventIngestor::tagsFromJson).orEmpty() }
            .distinctUntilChanged()

    /** Opens [content], the list's current content, unless it's already open (or empty). */
    suspend fun open(
        account: Account,
        content: String,
    ) {
        val me = account.key.hex
        if (content.isBlank() || context.privateListsStore.data.first()[hashKey(me)] == hash(content)) return
        val signer = signers.signerFor(account) ?: return
        // A signer that refuses (or isn't reachable) leaves the private part as it was.
        val tags = runCatching { decrypt(signer, me, content) }.getOrNull() ?: return
        store(me, content, tags)
    }

    /**
     * The content for the list without the private tags [drop] matches: [content] itself when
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
     * The content for the list with [tag] added to its private part, encrypted (NIP-44). A private
     * part that can't be opened is never overwritten: that would lose what's in it.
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

    private suspend fun decrypt(
        signer: NostrSigner,
        me: String,
        content: String,
    ): List<List<String>> {
        val json = if (content.contains("?iv=")) signer.nip04Decrypt(content, me) else signer.nip44Decrypt(content, me)
        return EventIngestor.tagsFromJson(json)
    }

    private suspend fun store(
        me: String,
        content: String,
        tags: List<List<String>>,
    ) {
        context.privateListsStore.edit {
            it[hashKey(me)] = hash(content)
            it[tagsKey(me)] = toJson(tags)
        }
    }

    private fun toJson(tags: List<List<String>>) =
        EventIngestor.tagsToJson(tags.map { it.toTypedArray() }.toTypedArray())

    private fun hash(content: String): String =
        MessageDigest.getInstance("SHA-256").digest(content.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun hashKey(me: String) = stringPreferencesKey("${prefix}hash_$me")

    private fun tagsKey(me: String) = stringPreferencesKey("${prefix}tags_$me")
}
