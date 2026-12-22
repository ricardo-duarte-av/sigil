package pt.aguiarvieira.sigil.feature.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.follow.FollowPack
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.WriteMessage

/** Follow packs to discover: people others recommend following together. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowPacksRoute(
    onBack: () -> Unit,
    onOpen: (FollowPack) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FollowPacksViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.packs_title)) },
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
            contentPadding =
                PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = padding.calculateTopPadding(),
                    bottom = 24.dp
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "intro") {
                Text(
                    stringResource(R.string.packs_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            when {
                state.loading -> {
                    item(key = "loading") { Loading() }
                }

                state.packs.isEmpty() -> {
                    item(
                        key = "none"
                    ) { Text(stringResource(R.string.packs_none), Modifier.padding(12.dp)) }
                }

                else -> {
                    items(
                        state.packs,
                        key = { "${it.author.hex}:${it.d}" }
                    ) { PackCard(it, state.profiles, onOpen) }
                }
            }
        }
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
        SigilLoadingIndicator(Modifier.size(56.dp))
    }
}

@Composable
private fun PackCard(
    pack: FollowPack,
    profiles: Map<String, Profile>,
    onOpen: (FollowPack) -> Unit,
) {
    ElevatedCard(onClick = { onOpen(pack) }, modifier = Modifier.fillMaxWidth()) {
        pack.image?.let {
            AsyncImage(
                it,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(BANNER_RATIO).background(Color.Black),
            )
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                pack.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            pack.description?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                pack.members.take(FACES).forEachIndexed { index, key ->
                    val profile = profiles[key.hex]
                    SigilAvatar(
                        key,
                        name = profile?.name,
                        picture = profile?.picture,
                        size = 28.dp,
                        modifier = Modifier.offset(x = -FACE_OVERLAP * index),
                    )
                }
                Text(
                    pluralStringResource(R.plurals.packs_people, pack.members.size, pack.members.size),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(start = 8.dp).offset(x = -FACE_OVERLAP * (FACES - 1)),
                )
            }
            val author = profiles[pack.author.hex]?.name ?: pack.author.shortNpub
            Text(
                stringResource(R.string.packs_by, author),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** One follow pack: everyone in it, with Follow all and a follow toggle per person. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FollowPackRoute(
    author: String,
    d: String,
    onBack: () -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FollowPackViewModel =
        hiltViewModel<FollowPackViewModel, FollowPackViewModel.Factory>(key = "$author:$d") { it.create(author, d) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val problem by viewModel.problem.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val readOnly = stringResource(R.string.packs_read_only)
    val failed = stringResource(R.string.calendar_failed)
    LaunchedEffect(problem) {
        when (problem) {
            WriteMessage.ReadOnly -> {
                snackbar.showSnackbar(readOnly)
            }

            WriteMessage.Failed -> {
                snackbar.showSnackbar(failed)
            }

            else -> {}
        }
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.pack?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.communities_back))
                    }
                },
            )
        },
    ) { padding ->
        val pack = state.pack
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 24.dp),
        ) {
            when {
                state.loading -> {
                    item(key = "loading") { Loading() }
                }

                pack == null -> {
                    item(key = "none") { Text(stringResource(R.string.packs_not_found), Modifier.padding(24.dp)) }
                }

                else -> {
                    item(key = "header") {
                        PackHeader(pack, allFollowed = pack.members.all { it.hex in state.followed }, state.busy) {
                            viewModel.followAll()
                        }
                    }
                    items(pack.members, key = { it.hex }) { key ->
                        Member(
                            key,
                            state.profiles[key.hex],
                            followed = key.hex in state.followed,
                            enabled = !state.busy,
                            onOpen = { onOpenProfile(key) },
                            onToggle = { viewModel.toggle(key) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PackHeader(
    pack: FollowPack,
    allFollowed: Boolean,
    busy: Boolean,
    onFollowAll: () -> Unit,
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        pack.description?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        Button(
            onClick = onFollowAll,
            enabled = !allFollowed && !busy,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                if (allFollowed) {
                    stringResource(R.string.packs_all_followed)
                } else {
                    pluralStringResource(R.plurals.packs_follow_all, pack.members.size, pack.members.size)
                },
            )
        }
    }
}

@Composable
private fun Member(
    key: PublicKey,
    profile: Profile?,
    followed: Boolean,
    enabled: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SigilAvatar(
            key,
            name = profile?.name,
            picture = profile?.picture,
            size = 44.dp,
            modifier = Modifier.clip(CircleShape)
        )
        Column(Modifier.weight(1f)) {
            Text(profile?.name ?: key.shortNpub, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            profile?.about?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        FilledTonalIconToggleButton(checked = followed, onCheckedChange = { onToggle() }, enabled = enabled) {
            Icon(
                if (followed) Icons.Filled.Check else Icons.Filled.PersonAdd,
                contentDescription = stringResource(if (followed) R.string.packs_unfollow else R.string.packs_follow),
            )
        }
    }
}

private const val FACES = 5
private const val BANNER_RATIO = 3f
private val FACE_OVERLAP = 8.dp
