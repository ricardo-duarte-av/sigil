package pt.aguiarvieira.sigil.core.data.account

import kotlinx.coroutines.flow.first
import pt.aguiarvieira.sigil.core.data.dm.MessageFiles
import pt.aguiarvieira.sigil.core.database.NostrDao
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import javax.inject.Inject
import javax.inject.Singleton

/**
 * More than one account on a device. One is signed in; the others wait in [AccountStore.saved].
 * A waiting account's sealed keys (the built-in key, a bunker's client key) are parked under
 * slots of their own, so each account keeps its keys and none can sign while it waits. Opened
 * messages belong to the signed-in account and are cleared on every switch; the wallet stays.
 */
@Singleton
class AccountSwitcher
    @Inject
    constructor(
        private val accounts: AccountStore,
        private val keys: LocalKeyStore,
        private val dao: NostrDao,
        private val messageFiles: MessageFiles,
    ) {
        /** Signs [target] (a saved account) in; the signed-in one, if any, waits in its place. */
        suspend fun switchTo(target: Account) {
            setAside()
            move(target, parking = false)
            accounts.unsave(target.key)
            accounts.signIn(target)
        }

        /** Puts the signed-in account aside, to sign in another: onboarding takes it from here. */
        suspend fun addAnother() {
            setAside()
            accounts.signOut()
        }

        /** Takes a waiting account off this device, with its parked keys. */
        suspend fun remove(key: PublicKey) {
            keys.delete(KeySlot.parked(KeySlot.Account, key.hex))
            keys.delete(KeySlot.parked(KeySlot.BunkerClient, key.hex))
            accounts.unsave(key)
        }

        private suspend fun setAside() {
            val current = accounts.account.first() ?: return
            move(current, parking = true)
            accounts.save(current)
            dao.clearMessages()
            dao.clearGiftWraps()
            messageFiles.clear()
        }

        /** Moves [account]'s key into its parking slot, or back out to the active one. */
        private suspend fun move(
            account: Account,
            parking: Boolean,
        ) {
            val slot =
                when (account.signer) {
                    Signer.Local -> KeySlot.Account
                    is Signer.Bunker -> KeySlot.BunkerClient
                    else -> return
                }
            val parked = KeySlot.parked(slot, account.key.hex)
            if (parking) keys.move(slot, parked) else keys.move(parked, slot)
        }
    }
