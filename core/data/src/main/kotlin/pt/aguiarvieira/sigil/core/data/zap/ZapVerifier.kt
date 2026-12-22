package pt.aguiarvieira.sigil.core.data.zap

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.database.NostrDao
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Counts a zap receipt only once it's signed by the recipient's own lightning service: the
 * `nostrPubkey` their LNURL endpoint publishes (NIP-57 appendix F). Anyone can sign a kind-9735
 * event, so without this a stranger could hand out fake zaps. Receipts wait unchecked (and
 * uncounted) until the recipient's service has answered; ones signed by someone else are dropped.
 */
@Singleton
class ZapVerifier
    @Inject
    constructor(
        private val dao: NostrDao,
        private val lnurl: Lnurl,
        private val refresh: NostrRefresh,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Each recipient's receipt signer, once known; "" means their service signs none. */
        private val signers = mutableMapOf<String, String>()

        /** When each recipient was last looked up and didn't answer, to not ask again at once. */
        private val tried = mutableMapOf<String, Long>()

        private var started = false

        /** Starts checking receipts as they arrive; for the app's lifetime. */
        @Synchronized
        fun start() {
            if (started) return
            started = true
            scope.launch {
                dao.unverifiedZapRecipients(BATCH).collect { recipients ->
                    recipients.forEach { runCatching { check(it) } }
                }
            }
        }

        private suspend fun check(recipient: String) {
            signers[recipient]?.let { return dao.settleZaps(recipient, it) }
            val now = System.currentTimeMillis()
            if (now - (tried[recipient] ?: 0) < RETRY_MS) return
            tried[recipient] = now
            var address = address(recipient)
            if (address == null) {
                refresh.syncMissingProfiles(listOf(recipient))
                address = address(recipient)
            }
            val signer =
                when {
                    address == null -> {
                        if (dao.knownProfiles(listOf(recipient)).isEmpty()) return
                        ""
                    }

                    // A lookup that fails says nothing about the receipts: try again later.
                    else -> {
                        lnurl
                            .resolve(address)
                            .nostrPubkey
                            ?.lowercase()
                            .orEmpty()
                    }
                }
            signers[recipient] = signer
            tried.remove(recipient)
            dao.settleZaps(recipient, signer)
        }

        private suspend fun address(recipient: String) =
            dao
                .profile(recipient)
                .first()
                ?.lud16
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

        private companion object {
            const val BATCH = 50
            const val RETRY_MS = 10 * 60 * 1000L
        }
    }
