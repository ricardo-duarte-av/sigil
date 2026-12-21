package pt.aguiarvieira.sigil.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarDefaults.floatingToolbarVerticalNestedScroll
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pt.aguiarvieira.sigil.R
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import java.security.MessageDigest

private enum class Feed(
    val label: Int,
) {
    Following(R.string.feed_following),
    Global(R.string.feed_global),
    Lists(R.string.feed_lists),
}

/**
 * M0's Home: the real chrome (flexible top bar, feed switcher, floating toolbar with the compose
 * FAB) around a gallery of sample sigils. The feed itself arrives in M1.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(modifier: Modifier = Modifier) {
    val topBarScroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var toolbarExpanded by rememberSaveable { mutableStateOf(true) }
    var feed by rememberSaveable { mutableStateOf(Feed.Following) }
    val samples = remember { sampleKeys() }

    Scaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                subtitle = { Text(stringResource(feed.label)) },
                scrollBehavior = topBarScroll,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .floatingToolbarVerticalNestedScroll(
                            expanded = toolbarExpanded,
                            onExpand = { toolbarExpanded = true },
                            onCollapse = { toolbarExpanded = false },
                        ),
                contentPadding =
                    PaddingValues(
                        top = padding.calculateTopPadding(),
                        bottom = padding.calculateBottomPadding() + TOOLBAR_CLEARANCE,
                        start = 16.dp,
                        end = 16.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { FeedSwitcher(selected = feed, onSelect = { feed = it }) }
                item { Intro() }
                items(samples.chunked(AVATARS_PER_ROW), key = { row -> row.first().hex }) { row ->
                    SigilRow(row)
                }
            }

            HorizontalFloatingToolbar(
                expanded = toolbarExpanded,
                floatingActionButton = {
                    FloatingToolbarDefaults.VibrantFloatingActionButton(onClick = {}) {
                        Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.action_compose))
                    }
                },
                colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = padding.calculateBottomPadding())
                        .offset(y = -FloatingToolbarDefaults.ScreenOffset),
            ) {
                IconButton(onClick = {}) {
                    Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.action_search))
                }
                IconButton(onClick = {}) {
                    Icon(Icons.Outlined.Hub, contentDescription = stringResource(R.string.action_relays))
                }
            }
        }
    }
}

/** Following / Global / Lists as a connected button group: the checked one takes the round shape. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FeedSwitcher(
    selected: Feed,
    onSelect: (Feed) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        Feed.entries.forEachIndexed { index, option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { onSelect(option) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes =
                    when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        Feed.entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
            ) {
                Text(stringResource(option.label))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Intro(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.home_preview_title),
                style = MaterialTheme.typography.headlineSmallEmphasized,
            )
            Text(stringResource(R.string.home_preview_body), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SigilRow(
    keys: List<PublicKey>,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        keys.forEach { key ->
            val interaction = remember { MutableInteractionSource() }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.clickable(interactionSource = interaction, indication = null) {},
            ) {
                SigilAvatar(key = key, size = 64.dp, interactionSource = interaction)
                Text(
                    key.npub.substring(NPUB_PREFIX, NPUB_PREFIX + 6),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Deterministic sample keys (SHA-256 of an index), so the gallery is the same on every launch. */
private fun sampleKeys(): List<PublicKey> {
    val sha = MessageDigest.getInstance("SHA-256")
    return (0 until SAMPLE_COUNT).mapNotNull { i ->
        val hex = sha.digest("sigil-sample-$i".toByteArray()).joinToString("") { "%02x".format(it) }
        PublicKey.parse(hex)
    }
}

private const val SAMPLE_COUNT = 24
private const val AVATARS_PER_ROW = 4
private const val NPUB_PREFIX = 5
private val TOOLBAR_CLEARANCE = 96.dp
