package pt.aguiarvieira.sigil.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.NostrRepository
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.account.Account
import pt.aguiarvieira.sigil.core.data.account.AccountStore
import pt.aguiarvieira.sigil.core.data.account.AccountSwitcher
import pt.aguiarvieira.sigil.core.data.account.Signer
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import javax.inject.Inject

data class AccountsState(
    val current: Account? = null,
    val saved: List<Account> = emptyList(),
    val profiles: Map<String, Profile> = emptyMap(),
)

/** The signed-in account and the others on this device, to switch between. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AccountsViewModel
    @Inject
    constructor(
        accounts: AccountStore,
        repository: NostrRepository,
        private val switcher: AccountSwitcher,
    ) : ViewModel() {
        val state: StateFlow<AccountsState> =
            combine(accounts.account, accounts.saved) { current, saved -> current to saved }
                .flatMapLatest { (current, saved) ->
                    val keys = (listOfNotNull(current) + saved).map { it.key.hex }
                    repository.profiles(keys).map { found -> AccountsState(current, saved, found) }
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AccountsState())

        fun switchTo(account: Account) {
            viewModelScope.launch { switcher.switchTo(account) }
        }

        fun addAnother() {
            viewModelScope.launch { switcher.addAnother() }
        }

        fun remove(account: Account) {
            viewModelScope.launch { switcher.remove(account.key) }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }

/** The accounts waiting on this device, for the welcome screen: tap one to go back to it. */
@Composable
fun SavedAccounts(
    modifier: Modifier = Modifier,
    viewModel: AccountsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.saved.isEmpty()) return
    Column(modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.accounts_saved),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        state.saved.forEach { account ->
            AccountRow(account, state.profiles[account.key.hex], onClick = { viewModel.switchTo(account) })
        }
    }
}

/** Switch to another account on this device, add one, or take a waiting one off the device. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AccountsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.accounts_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            state.current?.let { current ->
                AccountRow(current, state.profiles[current.key.hex], onClick = onDismiss, trailing = {
                    Icon(Icons.Outlined.Check, stringResource(R.string.accounts_current))
                })
            }
            state.saved.forEach { account ->
                AccountRow(
                    account,
                    state.profiles[account.key.hex],
                    onClick = {
                        onDismiss()
                        viewModel.switchTo(account)
                    },
                    trailing = {
                        IconButton(onClick = { viewModel.remove(account) }) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.accounts_remove))
                        }
                    },
                )
            }
            ListItem(
                onClick = {
                    onDismiss()
                    viewModel.addAnother()
                },
                leadingContent = { Icon(Icons.Outlined.PersonAdd, null) },
                supportingContent = { Text(stringResource(R.string.accounts_add_hint)) },
            ) {
                Text(stringResource(R.string.accounts_add))
            }
        }
    }
}

@Composable
private fun AccountRow(
    account: Account,
    profile: Profile?,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        onClick = onClick,
        leadingContent = { SigilAvatar(account.key, name = profile?.name, picture = profile?.picture, size = 40.dp) },
        supportingContent = { Text(signerLabel(account.signer)) },
        trailingContent = trailing,
    ) {
        Text(profile?.name ?: account.key.shortNpub)
    }
}

@Composable
private fun signerLabel(signer: Signer): String =
    stringResource(
        when (signer) {
            Signer.ReadOnly -> R.string.accounts_read_only
            Signer.Local -> R.string.accounts_local
            is Signer.External -> R.string.accounts_external
            is Signer.Bunker -> R.string.accounts_bunker
        },
    )
