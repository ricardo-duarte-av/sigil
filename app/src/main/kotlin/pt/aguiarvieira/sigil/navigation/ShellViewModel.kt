package pt.aguiarvieira.sigil.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.dm.DirectMessages
import pt.aguiarvieira.sigil.core.data.notifications.Notifications
import javax.inject.Inject

/**
 * App-wide state around the destinations: the unread notifications and messages badges, kept
 * live while the app is open.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ShellViewModel
    @Inject
    constructor(
        accounts: AccountStore,
        notifications: Notifications,
        dms: DirectMessages,
    ) : ViewModel() {
        private val account = accounts.account.map { it?.key }.distinctUntilChanged()

        val unreadNotifications: StateFlow<Int> =
            account
                .flatMapLatest { key -> if (key == null) flowOf(0) else notifications.unread(key) }
                .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

        val unreadMessages: StateFlow<Int> =
            account
                .flatMapLatest { key -> if (key == null) flowOf(0) else dms.unread }
                .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

        init {
            viewModelScope.launch {
                account.filterNotNull().collectLatest { key ->
                    notifications.sync(key)
                    notifications.live(key).collect()
                }
            }
        }
    }
