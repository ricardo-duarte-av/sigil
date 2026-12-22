package pt.aguiarvieira.sigil.feature.feed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DynamicFeed
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AppBarWithSearch
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExpandedFullScreenSearchBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.search.SearchTarget
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.LocalOpenHashtag
import pt.aguiarvieira.sigil.core.ui.NoteCard
import pt.aguiarvieira.sigil.core.ui.rememberNoteInteractions

/** Explore: search people and notes, or jump to a pasted npub, note link or NIP-05 address. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExploreRoute(
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onReply: (Note) -> Unit,
    onQuote: (Note) -> Unit,
    onOpenFollowPacks: () -> Unit,
    onOpenFeeds: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val interactions = rememberNoteInteractions(onReply = onReply, onQuote = onQuote)
    val searchBar = rememberSearchBarState()
    val openNote by rememberUpdatedState(onOpenNote)
    val openProfile by rememberUpdatedState(onOpenProfile)
    val openHashtag by rememberUpdatedState(LocalOpenHashtag.current)
    LaunchedEffect(viewModel) {
        viewModel.targets.collect { target ->
            when (target) {
                is SearchTarget.Profile -> openProfile(target.key)
                is SearchTarget.Note -> openNote(target.id, target.author)
                is SearchTarget.Hashtag -> openHashtag(target.tag)
            }
        }
    }
    val scope = rememberCoroutineScope()
    // The collapsed bar hands focus to the expanded one, so both must exist or the field never focuses.
    val inputField = @Composable {
        SearchBarDefaults.InputField(
            textFieldState = viewModel.input,
            searchBarState = searchBar,
            onSearch = {
                viewModel.submit()
                scope.launch { searchBar.animateToCollapsed() }
            },
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        )
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            AppBarWithSearch(state = searchBar, inputField = inputField)
            ExpandedFullScreenSearchBar(state = searchBar, inputField = inputField) {
                Message(stringResource(R.string.search_intro))
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.query.isNotEmpty()) {
                item(key = "tabs") { Tabs(state.tab, viewModel::select) }
            }
            when {
                state.query.isEmpty() -> {
                    item(key = "intro") { Message(stringResource(R.string.search_intro)) }
                    item(key = "discover") { Discover(onOpenFollowPacks, onOpenFeeds) }
                }

                state.tab == SearchTab.People -> {
                    items(state.people, key = { "p" + it.key.hex }) { profile ->
                        Person(profile, onClick = { onOpenProfile(profile.key) })
                    }
                }

                else -> {
                    items(state.notes, key = { "n" + it.id }) { note ->
                        NoteCard(
                            note = note,
                            onOpenNote = onOpenNote,
                            onOpenProfile = onOpenProfile,
                            interactions = interactions,
                            modifier = Modifier.padding(horizontal = 12.dp).animateItem(),
                        )
                    }
                }
            }
            val empty = if (state.tab == SearchTab.People) state.people.isEmpty() else state.notes.isEmpty()
            if (state.query.isNotEmpty() && empty) {
                item(key = "status") {
                    if (state.searching) {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            SigilLoadingIndicator(Modifier.size(56.dp))
                        }
                    } else {
                        Message(stringResource(R.string.search_nothing, state.query))
                    }
                }
            }
        }
    }
}

/** People / Notes as a connected button group. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Tabs(
    selected: SearchTab,
    onSelect: (SearchTab) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        SearchTab.entries.forEachIndexed { index, tab ->
            ToggleButton(
                checked = tab == selected,
                onCheckedChange = { onSelect(tab) },
                shapes =
                    if (index == 0) {
                        ButtonGroupDefaults.connectedLeadingButtonShapes()
                    } else {
                        ButtonGroupDefaults.connectedTrailingButtonShapes()
                    },
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(if (tab == SearchTab.People) R.string.search_people else R.string.search_notes))
            }
        }
    }
}

@Composable
private fun Person(
    profile: Profile,
    onClick: () -> Unit,
) {
    ListItem(
        onClick = onClick,
        supportingContent = {
            Text(
                profile.nip05?.removePrefix("_@") ?: profile.about
                    ?.lines()
                    ?.firstOrNull()
                    .orEmpty(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingContent = { SigilAvatar(profile.key, name = profile.name, picture = profile.picture) },
    ) {
        Text(profile.name ?: profile.key.shortNpub, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
    )
}

/** Ways to find more than search does: follow packs and custom feeds. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Discover(
    onOpenFollowPacks: () -> Unit,
    onOpenFeeds: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalButton(onClick = onOpenFollowPacks, shapes = ButtonDefaults.shapes()) {
            Icon(Icons.Outlined.Groups, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
            Text(stringResource(R.string.explore_packs), Modifier.padding(start = 8.dp))
        }
        FilledTonalButton(onClick = onOpenFeeds, shapes = ButtonDefaults.shapes()) {
            Icon(Icons.Outlined.DynamicFeed, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
            Text(stringResource(R.string.explore_feeds), Modifier.padding(start = 8.dp))
        }
    }
}
