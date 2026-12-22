package pt.aguiarvieira.sigil.feature.feed

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.communities.Community
import pt.aguiarvieira.sigil.core.data.communities.CommunityPost
import pt.aguiarvieira.sigil.core.data.communities.CommunityRef
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.NoteContent
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import pt.aguiarvieira.sigil.core.ui.relativeTime

/** The account's NIP-72 communities, recent ones to discover, and opening one by address. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CommunitiesRoute(
    onBack: () -> Unit,
    onOpen: (CommunityRef) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CommunitiesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.communities_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.communities_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 24.dp)
        ) {
            item(key = "address") {
                AddressField(viewModel.address, state.invalidAddress) { viewModel.parsedAddress()?.let(onOpen) }
            }
            if (state.loading) {
                item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        SigilLoadingIndicator(Modifier.size(48.dp))
                    }
                }
            }
            if (state.joined.isNotEmpty()) {
                item(key = "joined") { Header(stringResource(R.string.communities_joined)) }
                items(state.joined, key = { "j:" + it.ref.address }) { CommunityRow(it, onOpen) }
            }
            if (state.discover.isNotEmpty()) {
                item(key = "discover") { Header(stringResource(R.string.communities_discover)) }
                items(state.discover, key = { "d:" + it.ref.address }) { CommunityRow(it, onOpen) }
            }
        }
    }
}

@Composable
private fun AddressField(
    address: TextFieldState,
    invalid: Boolean,
    onGo: () -> Unit,
) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            state = address,
            label = { Text(stringResource(R.string.communities_address)) },
            isError = invalid,
            supportingText = if (invalid) ({ Text(stringResource(R.string.communities_address_invalid)) }) else null,
            lineLimits = TextFieldLineLimits.SingleLine,
            onKeyboardAction = { onGo() },
            modifier = Modifier.weight(1f),
        )
        FilledTonalButton(onClick = onGo, enabled = address.text.isNotBlank()) {
            Text(stringResource(R.string.communities_go))
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun CommunityRow(
    community: Community,
    onOpen: (CommunityRef) -> Unit,
) {
    ListItem(
        onClick = { onOpen(community.ref) },
        leadingContent = {
            AsyncImage(
                community.image,
                contentDescription = null,
                modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.medium),
            )
        },
        supportingContent = {
            community.description?.let { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        },
    ) {
        Text(community.name)
    }
}

/** One community: description, join, posts (approved first), and a field to post. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CommunityRoute(
    owner: String,
    d: String,
    onBack: () -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CommunityViewModel =
        hiltViewModel<CommunityViewModel, CommunityViewModel.Factory>(key = "$owner:$d") { it.create(owner, d) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val failed = stringResource(R.string.communities_failed)
    LaunchedEffect(state.problem) {
        if (state.problem != null && state.problem != WriteMessage.Queued) snackbar.showSnackbar(failed)
    }
    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(state.community?.name ?: d, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.communities_back))
                    }
                },
                actions = {
                    if (state.canSign && state.community != null) {
                        OutlinedButton(
                            onClick = viewModel::toggleJoined,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.padding(end = 8.dp),
                        ) {
                            Text(
                                stringResource(
                                    if (state.joined) R.string.communities_leave else R.string.communities_join
                                )
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (state.canSign && state.community != null) PostField(viewModel.input, state.posting, viewModel::post)
        },
    ) { padding ->
        CommunityPosts(
            state = state,
            padding = padding,
            onToggleShowAll = viewModel::toggleShowAll,
            onOpenProfile = onOpenProfile,
            onOpenNote = onOpenNote,
        )
    }
}

@Composable
private fun CommunityPosts(
    state: CommunityState,
    padding: PaddingValues,
    onToggleShowAll: () -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding =
            PaddingValues(
                12.dp,
                padding.calculateTopPadding() + 8.dp,
                12.dp,
                padding.calculateBottomPadding() + 8.dp
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.community?.description?.let {
            item(
                key = "about"
            ) { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
        if (state.loading) {
            item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    SigilLoadingIndicator(Modifier.size(48.dp))
                }
            }
        } else if (state.posts.isEmpty()) {
            item(key = "empty") {
                Text(stringResource(R.string.communities_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(state.shown, key = { it.id }) { post ->
            PostCard(post, state.profiles[post.author.hex], onOpenProfile, onOpenNote)
        }
        if (state.hidden > 0 || state.showAll) {
            item(key = "toggle") {
                TextButton(onClick = onToggleShowAll) {
                    Text(
                        if (state.showAll) {
                            stringResource(R.string.communities_only_approved)
                        } else {
                            pluralStringResource(R.plurals.communities_show_unapproved, state.hidden, state.hidden)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PostCard(
    post: CommunityPost,
    profile: Profile?,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.clickable { onOpenProfile(post.author) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SigilAvatar(post.author, name = profile?.name, picture = profile?.picture, size = 32.dp)
                Text(profile?.name ?: post.author.shortNpub, style = MaterialTheme.typography.titleSmall)
                Text(
                    relativeTime(post.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!post.approved) {
                    Text(
                        stringResource(R.string.communities_unapproved),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            NoteContent(content = post.content, onOpenProfile = onOpenProfile, onOpenNote = onOpenNote)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PostField(
    input: TextFieldState,
    posting: Boolean,
    onPost: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                state = input,
                placeholder = { Text(stringResource(R.string.communities_post_placeholder)) },
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.weight(1f),
            )
            FilledIconButton(
                onClick = onPost,
                enabled = !posting && input.text.isNotBlank(),
                shapes = IconButtonDefaults.shapes()
            ) {
                if (posting) {
                    SigilLoadingIndicator(Modifier.size(24.dp))
                } else {
                    Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.communities_post))
                }
            }
        }
    }
}
