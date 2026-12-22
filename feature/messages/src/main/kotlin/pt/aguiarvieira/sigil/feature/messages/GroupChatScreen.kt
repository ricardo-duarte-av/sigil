package pt.aguiarvieira.sigil.feature.messages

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.aguiarvieira.sigil.core.data.Profile
import pt.aguiarvieira.sigil.core.data.groups.GroupMessage
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.core.ui.LocalSnackbar
import pt.aguiarvieira.sigil.core.ui.NoteContent
import pt.aguiarvieira.sigil.core.ui.WriteMessage
import pt.aguiarvieira.sigil.core.ui.relativeTime

/** A NIP-29 group's chat: everyone's messages with their names, newest at the bottom. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupChatRoute(
    relay: String,
    id: String,
    onBack: () -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: GroupChatViewModel =
        hiltViewModel<GroupChatViewModel, GroupChatViewModel.Factory>(key = "$relay'$id") { it.create(relay, id) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val failed = stringResource(R.string.groups_send_failed)
    val queued = stringResource(R.string.chat_queued)
    LaunchedEffect(state.problem) {
        when (state.problem) {
            null -> {}

            WriteMessage.Queued -> {
                snackbar.showSnackbar(queued)
            }

            else -> {
                snackbar.showSnackbar(failed)
            }
        }
    }
    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(state.info?.name ?: id) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        bottomBar = { if (state.canSign) Composer(viewModel.input, state.sending, onSend = viewModel::send) },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                reverseLayout = true,
                contentPadding =
                    PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = padding.calculateTopPadding() + 8.dp,
                        bottom = padding.calculateBottomPadding() + 8.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(state.messages, key = { _, message -> message.id }) { index, message ->
                    val older = state.messages.getOrNull(index + 1)
                    GroupBubble(
                        message = message,
                        profile = state.profiles[message.author.hex],
                        mine = message.author.hex == state.me,
                        showAuthor = older?.author != message.author,
                        onOpenProfile = onOpenProfile,
                        onOpenNote = onOpenNote,
                        modifier = Modifier.animateItem(),
                    )
                }
            }
            if (state.loading && state.messages.isEmpty()) {
                SigilLoadingIndicator(Modifier.size(56.dp).align(Alignment.Center))
            }
        }
    }
}

@Composable
private fun GroupBubble(
    message: GroupMessage,
    profile: Profile?,
    mine: Boolean,
    showAuthor: Boolean,
    onOpenProfile: (PublicKey) -> Unit,
    onOpenNote: (String, PublicKey?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().padding(top = if (showAuthor) 8.dp else 0.dp),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!mine) {
            Box(Modifier.size(32.dp)) {
                if (showAuthor) {
                    SigilAvatar(
                        message.author,
                        name = profile?.name,
                        picture = profile?.picture,
                        size = 32.dp,
                        modifier = Modifier.clickable { onOpenProfile(message.author) },
                    )
                }
            }
        }
        Surface(
            color = if (mine) colors.primaryContainer else colors.surfaceContainerHigh,
            contentColor = if (mine) colors.onPrimaryContainer else colors.onSurface,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.padding(start = 8.dp).widthIn(max = 300.dp),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (showAuthor && !mine) {
                    Text(
                        profile?.name ?: message.author.shortNpub,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                    )
                }
                NoteContent(content = message.content, onOpenProfile = onOpenProfile, onOpenNote = onOpenNote)
                Text(
                    relativeTime(message.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}
