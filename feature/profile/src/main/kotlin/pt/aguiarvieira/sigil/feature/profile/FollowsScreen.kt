package pt.aguiarvieira.sigil.feature.profile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.aguiarvieira.sigil.core.data.identity.Nip05
import pt.aguiarvieira.sigil.core.designsystem.component.SigilAvatar
import pt.aguiarvieira.sigil.core.designsystem.component.SigilLoadingIndicator
import pt.aguiarvieira.sigil.core.nostr.PublicKey

/** A profile's following list, or its followers. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FollowsRoute(
    key: PublicKey,
    followers: Boolean,
    onBack: () -> Unit,
    onOpenProfile: (PublicKey) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FollowsViewModel =
        hiltViewModel<FollowsViewModel, FollowsViewModel.Factory>(key = "${key.hex}:$followers") {
            it.create(key.hex, followers)
        },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    val count = state.people.size
                    val title =
                        when {
                            !followers -> pluralStringResource(R.plurals.follows_following_title, count, count)
                            state.capped -> stringResource(R.string.follows_followers_many, count)
                            else -> pluralStringResource(R.plurals.follows_followers_title, count, count)
                        }
                    Text(title)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 24.dp)
        ) {
            if (state.people.isEmpty()) {
                item(key = "empty") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        if (state.loading) {
                            SigilLoadingIndicator(Modifier.size(56.dp))
                        } else {
                            Text(
                                stringResource(if (followers) R.string.follows_no_followers else R.string.follows_none),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
            items(state.people, key = { it.key.hex }) { person ->
                val profile = person.profile
                ListItem(
                    onClick = { onOpenProfile(person.key) },
                    leadingContent = { SigilAvatar(person.key, name = profile?.name, picture = profile?.picture) },
                    supportingContent =
                        profile?.nip05?.takeIf { it.isNotBlank() }?.let { nip05 ->
                            { Text(Nip05.display(nip05), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        },
                ) {
                    Text(profile?.name ?: person.key.shortNpub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
