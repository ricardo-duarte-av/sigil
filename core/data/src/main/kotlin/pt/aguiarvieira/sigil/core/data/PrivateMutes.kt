package pt.aguiarvieira.sigil.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import pt.aguiarvieira.sigil.core.data.account.Account
import pt.aguiarvieira.sigil.core.data.account.SignerProvider
import pt.aguiarvieira.sigil.core.database.NostrDao
import javax.inject.Inject
import javax.inject.Singleton

/** The private half of the account's NIP-51 mute list (kind 10000); see [PrivateListPart]. */
@Singleton
class PrivateMutes
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val dao: NostrDao,
        signers: SignerProvider,
    ) {
        private val part = PrivateListPart(context, signers, prefix = "")

        /** [me]'s private mute tags, as last opened (empty until then). */
        fun tags(me: String): Flow<List<List<String>>> = part.tags(me)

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
            part.open(account, dao.muteListNow(account.key.hex)?.content.orEmpty())
        }

        suspend fun without(
            account: Account,
            content: String,
            drop: (List<String>) -> Boolean,
        ): String = part.without(account, content, drop)

        suspend fun with(
            account: Account,
            content: String,
            tag: List<String>,
        ): String = part.with(account, content, tag)

        /** Wipes every opened private part, mutes and bookmarks alike (sign-out). */
        suspend fun clear() {
            context.clearPrivateLists()
        }
    }
