package pt.aguiarvieira.sigil.feature.profile

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.NoteCard
import pt.aguiarvieira.sigil.core.ui.NoteContent
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import pt.aguiarvieira.sigil.core.ui.rememberNoteInteractions

/**
 * A profile: banner, the sigil-shaped avatar (it rounds into a circle while pressed), name,
 * NIP-05, about, and the account's notes. [onBack] is null for the top-level Profile tab.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProfileRoute(
    key: PublicKey,
    onBack: (() -> Unit)?,
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onReply: (Note) -> Unit,
    onQuote: (Note) -> Unit,
    onOpenKey: () -> Unit,
    onMessage: (PublicKey) -> Unit,
    onEditProfile: () -> Unit,
    onOpenMuteList: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ProfileViewModel =
        hiltViewModel<ProfileViewModel, ProfileViewModel.Factory>(key = key.hex) { it.create(key.hex) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val interactions = rememberNoteInteractions(onReply = onReply, onQuote = onQuote)
    val snackbar = LocalSnackbar.current
    val messages =
        mapOf(
            WriteMessage.ReadOnly to stringResource(R.string.follow_read_only),
            WriteMessage.Queued to stringResource(R.string.follow_queued),
            WriteMessage.Failed to stringResource(R.string.follow_failed),
            WriteMessage.Reposted to "",
            WriteMessage.Muted to stringResource(R.string.muted_done),
        )
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(messages.getValue(it)) } }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    if (onBack != null) {
                        FilledTonalIconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                        }
                    }
                },
                actions = {
                    if (!state.isOwn) {
                        FilledTonalIconButton(onClick = { onMessage(state.key) }) {
                            Icon(Icons.Outlined.Mail, stringResource(R.string.message_button))
                        }
                        FilledTonalIconToggleButton(
                            checked = state.muted,
                            onCheckedChange = { viewModel.toggleMute() }
                        ) {
                            Icon(
                                if (state.muted) {
                                    Icons.AutoMirrored.Filled.VolumeOff
                                } else {
                                    Icons.AutoMirrored.Outlined.VolumeOff
                                },
                                stringResource(if (state.muted) R.string.unmute else R.string.mute),
                            )
                        }
                    }
                    if (state.isOwn) {
                        FilledTonalIconButton(onClick = onOpenMuteList) {
                            Icon(Icons.AutoMirrored.Outlined.VolumeOff, stringResource(R.string.muted_title))
                        }
                    }
                    if (state.localKey) {
                        FilledTonalIconButton(onClick = onOpenKey) {
                            Icon(Icons.Outlined.Key, stringResource(R.string.key_button))
                        }
                    }
                    if (state.isOwn) {
                        // Signing out deletes a built-in key, so for one it goes through the key screen's warnings.
                        FilledTonalIconButton(onClick = if (state.localKey) onOpenKey else viewModel::signOut) {
                            Icon(Icons.AutoMirrored.Outlined.Logout, stringResource(R.string.sign_out))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "header") { Header(state, onOpenProfile, onOpenNote, viewModel::toggleFollow, onEditProfile) }
            items(state.notes, key = { it.id }) { note ->
                NoteCard(
                    note = note,
                    onOpenNote = onOpenNote,
                    onOpenProfile = { if (it != state.key) onOpenProfile(it) },
                    interactions = interactions,
                    modifier = Modifier.padding(horizontal = 12.dp).animateItem(),
                )
            }
            if (state.notes.isEmpty()) {
                item(key = "empty") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        if (state.loading) {
                            SigilLoadingIndicator(Modifier.size(56.dp))
                        } else {
                            Text(
                                stringResource(R.string.profile_no_notes),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Header(
    state: ProfileState,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    onToggleFollow: () -> Unit,
    onEditProfile: () -> Unit,
) {
    val profile = state.profile
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val avatarPress = remember { MutableInteractionSource() }
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .height(BANNER_HEIGHT)
                .background(MaterialTheme.colorScheme.secondaryContainer),
        ) {
            if (profile?.banner != null) {
                AsyncImage(
                    model = profile.banner,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
        Column(
            Modifier.padding(horizontal = 20.dp).offset(y = -AVATAR_OVERLAP),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .clip(MaterialTheme.shapes.extraLarge)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(4.dp),
            ) {
                SigilAvatar(
                    key = state.key,
                    name = profile?.name,
                    picture = profile?.picture,
                    size = AVATAR_SIZE,
                    interactionSource = avatarPress,
                    modifier = Modifier.clickable(interactionSource = avatarPress, indication = null) {},
                )
            }
            if (!state.isOwn) FollowButton(state, onToggleFollow)
            if (state.isOwn && !state.readOnly) {
                OutlinedButton(onClick = onEditProfile) {
                    Icon(Icons.Outlined.Edit, null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.edit_profile))
                }
            }
            Text(
                profile?.name ?: state.key.shortNpub,
                style = MaterialTheme.typography.headlineMediumEmphasized,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            profile?.handle?.let {
                Text(
                    "@$it",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                profile?.nip05?.let { nip05 ->
                    AssistChip(
                        onClick = {},
                        label = { Text(nip05.removePrefix("_@"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Outlined.Verified, null, Modifier.size(18.dp)) },
                    )
                }
                if (state.readOnly) AssistChip(onClick = {}, label = { Text(stringResource(R.string.read_only_badge)) })
            }
            profile?.about?.takeIf { it.isNotBlank() }?.let { about ->
                NoteContent(
                    content = about,
                    onOpenProfile = onOpenProfile,
                    onOpenNote = onOpenNote,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.following_count, state.following),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    state.key.shortNpub,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = {
                    scope.launch {
                        clipboard.setClipEntry(
                            ClipData
                                .newPlainText("npub", state.key.npub)
                                .toClipEntry(),
                        )
                    }
                }) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(R.string.copy_npub))
                }
            }
        }
    }
}

/** Follow / Following: a toggle button, so its shape morphs between the two states. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FollowButton(
    state: ProfileState,
    onToggle: () -> Unit,
) {
    ToggleButton(
        checked = state.followed,
        onCheckedChange = { onToggle() },
        enabled = !state.followBusy,
        icon = {
            Icon(
                if (state.followed) Icons.Filled.Check else Icons.Filled.PersonAdd,
                contentDescription = null,
                modifier = Modifier.size(ToggleButtonDefaults.IconSize),
            )
        },
    ) {
        Text(stringResource(if (state.followed) R.string.following else R.string.follow))
    }
}

private val BANNER_HEIGHT = 168.dp
private val AVATAR_SIZE = 96.dp
private val AVATAR_OVERLAP = 48.dp
