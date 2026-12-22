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

/**
 * The private half of the account's NIP-51 bookmark list (kind 10003): bookmarks only the account
 * can see. Wiped with the private mutes on sign-out ([PrivateMutes.clear]).
 */
@Singleton
class PrivateBookmarks
    @Inject
    constructor(
        @param:ApplicationContext context: Context,
        private val dao: NostrDao,
        signers: SignerProvider,
    ) {
        private val part = PrivateListPart(context, signers, prefix = "bookmarks_")

        fun tags(me: String): Flow<List<List<String>>> = part.tags(me)

        /** Opens the private bookmarks each time the account's list changes, while collected (on screen). */
        suspend fun watch(account: Account) {
            dao
                .bookmarkList(account.key.hex)
                .map { it?.content.orEmpty() }
                .distinctUntilChanged()
                .collect { part.open(account, it) }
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
    }
