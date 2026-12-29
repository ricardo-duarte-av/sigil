package pt.aguiarvieira.sigil.feature.profile

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.GppBad
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwitchAccount
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import pt.aguiarvieira.sigil.core.data.Note
import pt.aguiarvieira.sigil.core.data.badges.Badge
import pt.aguiarvieira.sigil.core.data.identity.Nip05
import pt.aguiarvieira.sigil.core.data.identity.Nip05Status
import pt.aguiarvieira.sigil.core.data.status.UserStatus
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.AccountsSheet
import pt.aguiarvieira.sigil.core.ui.LocalOpenHashtag
import pt.aguiarvieira.sigil.core.ui.LocalOpenZap
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.NoteCard
import pt.aguiarvieira.sigil.core.ui.NoteContent
import pt.aguiarvieira.sigil.core.ui.NoteInteractions
import pt.aguiarvieira.sigil.core.ui.ReportSheet
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import pt.aguiarvieira.sigil.core.ui.ZapTarget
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
    onOpenFollows: (PublicKey, Boolean) -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLists: () -> Unit,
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
            WriteMessage.Followed to "",
            WriteMessage.Deleted to "",
        )
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(messages.getValue(it)) } }
    var addingToList by rememberSaveable { mutableStateOf(false) }
    if (addingToList) AddToListSheet(member = key.hex, onDismiss = { addingToList = false })
    ProfileScreen(
        state = state,
        interactions = interactions,
        onBack = onBack,
        onOpenNote = onOpenNote,
        onOpenProfile = onOpenProfile,
        onOpenKey = onOpenKey,
        onMessage = onMessage,
        onEditProfile = onEditProfile,
        onOpenMuteList = onOpenMuteList,
        onOpenFollows = onOpenFollows,
        onOpenBookmarks = onOpenBookmarks,
        onOpenSettings = onOpenSettings,
        onOpenLists = onOpenLists,
        onAddToList = { addingToList = true },
        onToggleFollow = viewModel::toggleFollow,
        onToggleMute = viewModel::toggleMute,
        onSetStatus = viewModel::setStatus,
        onSignOut = viewModel::signOut,
        modifier = modifier,
    )
}

/** The profile as [state] has it: no view model, so previews and screenshot tests can draw it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProfileScreen(
    state: ProfileState,
    interactions: NoteInteractions?,
    onBack: (() -> Unit)?,
    onOpenNote: (String, PublicKey?) -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenKey: () -> Unit,
    onMessage: (PublicKey) -> Unit,
    onEditProfile: () -> Unit,
    onOpenMuteList: () -> Unit,
    onOpenFollows: (PublicKey, Boolean) -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLists: () -> Unit,
    onAddToList: () -> Unit,
    onToggleFollow: () -> Unit,
    onToggleMute: () -> Unit,
    onSetStatus: (String) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
                    if (state.isOwn) {
                        OwnActions(
                            localKey = state.localKey,
                            onOpenBookmarks = onOpenBookmarks,
                            onOpenSettings = onOpenSettings,
                            onOpenMuteList = onOpenMuteList,
                            onOpenLists = onOpenLists,
                            onOpenKey = onOpenKey,
                            onSignOut = onSignOut,
                        )
                    } else {
                        OtherActions(
                            state,
                            onMessage = onMessage,
                            onToggleMute = onToggleMute,
                            onAddToList = onAddToList,
                        )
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
            item(key = "header") {
                Header(state, onOpenProfile, onOpenNote, onToggleFollow, onEditProfile, onOpenFollows)
            }
            item(key = "status") {
                Statuses(state.statuses, canSet = state.isOwn && !state.readOnly, onSet = onSetStatus)
            }
            if (state.badges.isNotEmpty()) {
                item(key = "badges") { BadgeRow(state.badges) }
            }
            if (state.hashtags.isNotEmpty()) {
                item(key = "hashtags") { FollowedHashtags(state.hashtags) }
            }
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

/** Add to a list, zap, message, mute and report someone else. */
@Composable
private fun OtherActions(
    state: ProfileState,
    onMessage: (PublicKey) -> Unit,
    onToggleMute: () -> Unit,
    onAddToList: () -> Unit,
) {
    var reporting by rememberSaveable { mutableStateOf(false) }
    if (reporting) {
        ReportSheet(
            person = state.key.hex,
            name = state.profile?.name ?: state.key.shortNpub,
            noteId = null,
            onDismiss = { reporting = false },
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        FilledTonalIconButton(onClick = onAddToList) {
            Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, stringResource(R.string.lists_add))
        }
        if (!state.profile?.lud16.isNullOrBlank()) {
            val openZap = LocalOpenZap.current
            FilledTonalIconButton(onClick = { openZap(ZapTarget(state.key)) }) {
                Icon(Icons.Outlined.Bolt, stringResource(R.string.zap_button))
            }
        }
        FilledTonalIconButton(onClick = { onMessage(state.key) }) {
            Icon(Icons.Outlined.Mail, stringResource(R.string.message_button))
        }
        FilledTonalIconToggleButton(checked = state.muted, onCheckedChange = { onToggleMute() }) {
            Icon(
                if (state.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Outlined.VolumeOff,
                stringResource(if (state.muted) R.string.unmute else R.string.mute),
            )
        }
        FilledTonalIconButton(onClick = { reporting = true }) {
            Icon(Icons.Outlined.Flag, stringResource(R.string.profile_report))
        }
    }
}

/** Bookmarks and settings at hand; the mute list, the key and signing out in a menu. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OwnActions(
    localKey: Boolean,
    onOpenBookmarks: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMuteList: () -> Unit,
    onOpenLists: () -> Unit,
    onOpenKey: () -> Unit,
    onSignOut: () -> Unit,
) {
    var menu by rememberSaveable { mutableStateOf(false) }
    var switching by rememberSaveable { mutableStateOf(false) }
    if (switching) AccountsSheet(onDismiss = { switching = false })
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        FilledTonalIconButton(onClick = onOpenBookmarks) {
            Icon(Icons.Outlined.BookmarkBorder, stringResource(R.string.bookmarks_title))
        }
        FilledTonalIconButton(onClick = onOpenSettings) {
            Icon(Icons.Outlined.Settings, stringResource(R.string.settings))
        }
        Box {
            FilledTonalIconButton(onClick = { menu = true }) {
                Icon(Icons.Outlined.MoreVert, stringResource(R.string.more))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.lists_title)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.List, null) },
                    shape = MenuDefaults.leadingItemShape,
                    onClick = {
                        menu = false
                        onOpenLists()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.muted_title)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.VolumeOff, null) },
                    shape = MenuDefaults.middleItemShape,
                    onClick = {
                        menu = false
                        onOpenMuteList()
                    },
                )
                if (localKey) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.key_button)) },
                        leadingIcon = { Icon(Icons.Outlined.Key, null) },
                        shape = MenuDefaults.middleItemShape,
                        onClick = {
                            menu = false
                            onOpenKey()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.profile_switch_account)) },
                    leadingIcon = { Icon(Icons.Outlined.SwitchAccount, null) },
                    shape = MenuDefaults.middleItemShape,
                    onClick = {
                        menu = false
                        switching = true
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.sign_out)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Logout, null) },
                    shape = MenuDefaults.trailingItemShape,
                    onClick = {
                        menu = false
                        // Signing out deletes a built-in key, so for one it goes through the key screen's warnings.
                        if (localKey) onOpenKey() else onSignOut()
                    },
                )
            }
        }
    }
}

/**
 * The profile's NIP-05 address. Only an address its domain confirms gets the verified mark; one
 * the domain gives to another key is flagged, since anyone can type any address into a profile.
 */
@Composable
private fun Nip05Chip(
    address: String,
    status: Nip05Status?,
    modifier: Modifier = Modifier,
) {
    val (icon, tint, description) =
        when (status) {
            Nip05Status.Verified -> {
                Triple(Icons.Filled.Verified, MaterialTheme.colorScheme.primary, R.string.nip05_verified)
            }

            Nip05Status.Mismatch -> {
                Triple(Icons.Outlined.GppBad, MaterialTheme.colorScheme.error, R.string.nip05_mismatch)
            }

            else -> {
                Triple(
                    Icons.Outlined.AlternateEmail,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    R.string.nip05_unchecked
                )
            }
        }
    val text = stringResource(description)
    AssistChip(
        onClick = {},
        label = {
            Text(
                Nip05.display(address),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (status == Nip05Status.Mismatch) TextDecoration.LineThrough else null,
            )
        },
        leadingIcon = { Icon(icon, text, Modifier.size(18.dp), tint = tint) },
        modifier = modifier.semantics { stateDescription = text },
    )
}

/** The hashtags the account follows; each opens its feed, where it can be unfollowed. */
@Composable
private fun FollowedHashtags(
    hashtags: List<String>,
    modifier: Modifier = Modifier,
) {
    val openHashtag = LocalOpenHashtag.current
    Column(modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.profile_followed_hashtags),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            hashtags.forEach { tag ->
                AssistChip(onClick = { openHashtag(tag) }, label = { Text("#$tag") })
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
    onOpenFollows: (PublicKey, Boolean) -> Unit,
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
                profile?.nip05?.takeIf { it.isNotBlank() }?.let { nip05 -> Nip05Chip(nip05, state.nip05) }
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
                TextButton(onClick = { onOpenFollows(state.key, false) }) {
                    Text(
                        stringResource(R.string.following_count, state.following),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                // No weight here: sharing the row's spare width with the spacer squeezed the label into a column.
                TextButton(onClick = { onOpenFollows(state.key, true) }) {
                    Text(stringResource(R.string.followers), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
                Spacer(Modifier.weight(1f))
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

/** Their NIP-38 statuses; on the own profile, a chip to set (or change) the general one. */
@Composable
private fun Statuses(
    statuses: List<UserStatus>,
    canSet: Boolean,
    onSet: (String) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val general = statuses.firstOrNull { it.type == UserStatus.GENERAL }
    if (editing) StatusDialog(general?.content.orEmpty(), onSave = onSet, onDismiss = { editing = false })
    if (statuses.isEmpty() && !canSet) return
    val uri = LocalUriHandler.current
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        statuses.forEach { status ->
            val music = status.type == UserStatus.MUSIC
            val own = canSet && status.type == UserStatus.GENERAL
            val url = status.url
            AssistChip(
                onClick = {
                    when {
                        own -> editing = true
                        url != null -> runCatching { uri.openUri(url) }
                    }
                },
                label = { Text(status.content, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                leadingIcon = {
                    Icon(
                        if (music) Icons.Outlined.MusicNote else Icons.Outlined.ChatBubbleOutline,
                        contentDescription =
                            stringResource(
                                if (music) R.string.status_music else R.string.status_general
                            ),
                        modifier = Modifier.size(AssistChipDefaults.IconSize),
                    )
                },
            )
        }
        if (canSet && general == null) {
            AssistChip(
                onClick = { editing = true },
                label = { Text(stringResource(R.string.status_set)) },
                leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(AssistChipDefaults.IconSize)) },
            )
        }
    }
}

@Composable
private fun StatusDialog(
    initial: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val input = rememberTextFieldState(initial)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.status_set)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.status_public), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    state = input,
                    placeholder = { Text(stringResource(R.string.status_hint)) },
                    inputTransformation = InputTransformation.maxLengthTrim(STATUS_MAX),
                    lineLimits = TextFieldLineLimits.SingleLine,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(input.text.toString())
                onDismiss()
            }) { Text(stringResource(R.string.status_save)) }
        },
        dismissButton = {
            if (initial.isNotEmpty()) {
                TextButton(onClick = {
                    onSave("")
                    onDismiss()
                }) { Text(stringResource(R.string.status_clear)) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.status_cancel)) }
            }
        },
    )
}

private const val STATUS_MAX = 140

/** The badges they show; a tap tells what one is and who gave it. */
@Composable
private fun BadgeRow(badges: List<Badge>) {
    var open by remember { mutableStateOf<Badge?>(null) }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(badges, key = { "${it.issuer.hex}:${it.d}" }) { badge ->
            AsyncImage(
                model = badge.thumb ?: badge.image,
                contentDescription = badge.name,
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier
                        .size(BADGE_SIZE)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .clickable { open = badge },
            )
        }
    }
    open?.let { badge ->
        AlertDialog(
            onDismissRequest = { open = null },
            icon = {
                AsyncImage(
                    model = badge.image ?: badge.thumb,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(BADGE_LARGE).clip(CircleShape),
                )
            },
            title = { Text(badge.name) },
            text = { badge.description?.let { Text(it) } },
            confirmButton = { TextButton(onClick = { open = null }) { Text(stringResource(R.string.badge_close)) } },
        )
    }
}

private val BADGE_SIZE = 40.dp
private val BADGE_LARGE = 96.dp
