package pt.aguiarvieira.sigil.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.zap.Wallet
import pt.aguiarvieira.sigil.core.data.zap.WalletTransaction
import javax.inject.Inject

data class WalletState(
    val balanceSats: Long? = null,
    val transactions: List<WalletTransaction> = emptyList(),
    val loading: Boolean = true,
    /** What the wallet said when it refused (it may not allow reading its balance or history). */
    val balanceError: String? = null,
    val historyError: String? = null,
)

/** The connected NIP-47 wallet's balance and latest payments, asked for on open and on refresh. */
@HiltViewModel
class WalletViewModel
    @Inject
    constructor(
        private val wallet: Wallet,
    ) : ViewModel() {
        private val _state = MutableStateFlow(WalletState())
        val state: StateFlow<WalletState> = _state.asStateFlow()

        init {
            refresh()
        }

        fun refresh() {
            _state.update { it.copy(loading = true) }
            viewModelScope.launch {
                val balance = async { attempt { wallet.balanceSats() } }
                val history = async { attempt { wallet.transactions() } }
                val (sats, balanceError) = balance.await()
                val (transactions, historyError) = history.await()
                _state.value =
                    WalletState(
                        balanceSats = sats,
                        transactions = transactions.orEmpty(),
                        loading = false,
                        balanceError = balanceError,
                        historyError = historyError,
                    )
            }
        }

        private suspend fun <T> attempt(block: suspend () -> T): Pair<T?, String?> =
            try {
                block() to null
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                null to (e.message ?: e.javaClass.simpleName)
            }
    }
