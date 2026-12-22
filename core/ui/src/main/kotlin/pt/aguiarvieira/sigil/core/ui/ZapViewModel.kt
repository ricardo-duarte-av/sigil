package pt.aguiarvieira.sigil.core.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRefresh
import pt.aguiarvieira.sigil.core.data.settings.Settings
import pt.aguiarvieira.sigil.core.data.settings.SettingsValues
import pt.aguiarvieira.sigil.core.data.zap.LnurlException
import pt.aguiarvieira.sigil.core.data.zap.Wallet
import pt.aguiarvieira.sigil.core.data.zap.WalletException
import pt.aguiarvieira.sigil.core.data.zap.ZapException
import pt.aguiarvieira.sigil.core.data.zap.ZapOutcome
import pt.aguiarvieira.sigil.core.data.zap.Zapper
import javax.inject.Inject

data class ZapState(
    val loading: Boolean = true,
    /** The recipient's lightning address; null: they can't be zapped. */
    val address: String? = null,
    val walletConnected: Boolean = false,
    val sats: Long = SettingsValues.DEFAULT_ZAP_SATS,
    val busy: Boolean = false,
    /** What went wrong, as the service or wallet said it; empty when it said nothing usable. */
    val error: String? = null,
)

/** How a zap from the sheet ended, for the screen to act on. */
sealed interface ZapResult {
    data class Paid(
        val sats: Long,
    ) : ZapResult

    /** No wallet connected: the invoice goes to a wallet app. */
    data class PayElsewhere(
        val invoice: String,
    ) : ZapResult
}

@HiltViewModel
class ZapViewModel
    @Inject
    constructor(
        private val zapper: Zapper,
        private val wallet: Wallet,
        private val refresh: NostrRefresh,
        private val settings: Settings,
    ) : ViewModel() {
        private val _state = MutableStateFlow(ZapState())
        val state: StateFlow<ZapState> = _state.asStateFlow()

        private val _outcomes = Channel<ZapResult>(Channel.BUFFERED)
        val outcomes: Flow<ZapResult> = _outcomes.receiveAsFlow()

        fun load(target: ZapTarget) {
            viewModelScope.launch {
                val sats = settings.values.first().defaultZapSats
                // The profile may not be cached yet (a stranger's note): fetch it before giving up.
                val address =
                    zapper.address(target.recipient) ?: run {
                        refresh.syncMissingProfiles(listOf(target.recipient.hex))
                        zapper.address(target.recipient)
                    }
                _state.update {
                    it.copy(
                        loading = false,
                        address = address,
                        walletConnected = wallet.info.first() != null,
                        sats = sats
                    )
                }
            }
        }

        fun choose(sats: Long) = _state.update { it.copy(sats = sats, error = null) }

        @Suppress("TooGenericExceptionCaught") // The signer app can fail in any way; all mean "not signed".
        suspend fun zap(
            target: ZapTarget,
            sats: Long,
            comment: String,
        ) {
            if (_state.value.busy) return
            _state.update { it.copy(busy = true, error = null) }
            try {
                when (
                    val outcome =
                        zapper.zap(
                            target.recipient,
                            target.noteId,
                            sats,
                            comment.trim(),
                            target.eventAddress
                        )
                ) {
                    ZapOutcome.Paid -> _outcomes.send(ZapResult.Paid(sats))
                    is ZapOutcome.Invoice -> _outcomes.send(ZapResult.PayElsewhere(outcome.invoice))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: LnurlException) {
                fail(e.message)
            } catch (e: WalletException) {
                fail(e.message)
            } catch (e: ZapException) {
                fail(e.message)
            } catch (_: Exception) {
                fail(null)
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }

        /** An empty message stands for the generic failure the sheet words itself. */
        private fun fail(message: String?) = _state.update { it.copy(error = message.orEmpty()) }
    }
