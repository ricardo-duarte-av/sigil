package pt.aguiarvieira.sigil.feature.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.aguiarvieira.sigil.core.data.zap.WalletTransaction
import pt.aguiarvieira.sigil.core.ui.relativeTime
import java.text.NumberFormat

/** The connected wallet: its balance, and its latest payments in and out. Pull to ask again. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WalletRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WalletViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.wallet_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.loading,
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp),
            ) {
                item(key = "balance") { Balance(state) }
                state.historyError?.let { error ->
                    item(key = "history-error") { Problem(stringResource(R.string.wallet_history_failed, error)) }
                }
                if (!state.loading && state.historyError == null && state.transactions.isEmpty()) {
                    item(key = "empty") { Problem(stringResource(R.string.wallet_history_empty)) }
                }
                items(state.transactions, key = { "${it.createdAt}:${it.sats}:${it.description}" }) {
                    TransactionRow(it)
                }
            }
        }
    }
}

@Composable
private fun Balance(
    state: WalletState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val sats = state.balanceSats
        Text(
            if (sats != null) NumberFormat.getIntegerInstance().format(sats) else "—",
            style = MaterialTheme.typography.displayMedium,
        )
        Text(
            stringResource(R.string.wallet_sats),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.balanceError?.let {
            Text(
                stringResource(R.string.wallet_balance_failed, it),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun TransactionRow(
    transaction: WalletTransaction,
    modifier: Modifier = Modifier,
) {
    val sign = if (transaction.incoming) "+" else "−"
    ListItem(
        modifier = modifier,
        leadingContent = {
            Icon(
                if (transaction.incoming) Icons.Outlined.ArrowDownward else Icons.Outlined.ArrowUpward,
                contentDescription = null,
                tint =
                    if (transaction.incoming) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
            )
        },
        headlineContent = {
            Text(
                transaction.description
                    ?: stringResource(if (transaction.incoming) R.string.wallet_received else R.string.wallet_sent),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            val pending = if (transaction.settled) "" else " · " + stringResource(R.string.wallet_pending)
            Text(relativeTime(transaction.createdAt) + pending)
        },
        trailingContent = {
            Text(
                sign + pluralStringResource(R.plurals.wallet_amount, transaction.sats.toInt(), transaction.sats),
                style = MaterialTheme.typography.labelLarge,
            )
        },
    )
}

@Composable
private fun Problem(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
