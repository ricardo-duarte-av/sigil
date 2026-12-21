package pt.aguiarvieira.sigil.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import pt.aguiarvieira.sigil.R
import pt.aguiarvieira.sigil.core.nostr.PublicKey
import pt.aguiarvieira.sigil.feature.feed.HomeRoute
import pt.aguiarvieira.sigil.feature.profile.ProfileRoute
import pt.aguiarvieira.sigil.feature.thread.ThreadRoute
import pt.aguiarvieira.sigil.home.PlaceholderScreen

/**
 * The signed-in app: a short navigation bar on phones and a navigation rail on wider windows (the
 * scaffold picks from the window size class), around one Navigation 3 back stack.
 *
 * Choosing a destination makes it the stack's root, so Back from a top-level destination leaves the
 * app, as the platform expects. Notes and profiles open on top of it.
 */
@Composable
fun SigilApp(
    account: PublicKey,
    modifier: Modifier = Modifier,
) {
    val backStack = rememberNavBackStack(HomeKey)
    val current = TopLevel.entries.firstOrNull { it.key == backStack.firstOrNull() } ?: TopLevel.Home
    val openNote: (String, PublicKey?) -> Unit = { id, author -> backStack.add(NoteKey(id, author?.hex)) }
    val openProfile: (PublicKey) -> Unit = { key ->
        val onOwnProfileTab = key == account && current == TopLevel.Profile && backStack.size == 1
        if (!onOwnProfileTab) backStack.add(UserKey(key.hex))
    }
    val back: () -> Unit = { backStack.pop() }

    NavigationSuiteScaffold(
        modifier = modifier,
        navigationItems = {
            TopLevel.entries.forEach { destination ->
                val selected = destination == current
                NavigationSuiteItem(
                    selected = selected,
                    onClick = {
                        if (!selected || backStack.size > 1) {
                            backStack.clear()
                            backStack.add(destination.key)
                        }
                    },
                    icon = {
                        Icon(
                            imageVector = if (selected) destination.selectedIcon else destination.icon,
                            contentDescription = null,
                        )
                    },
                    label = { Text(stringResource(destination.label)) },
                )
            }
        },
    ) {
        NavDisplay(
            backStack = backStack,
            onBack = back,
            entryDecorators =
                listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
            entryProvider =
                entryProvider {
                    entry<HomeKey> {
                        HomeRoute(
                            onOpenNote = openNote,
                            onOpenProfile = openProfile,
                            onOpenRelays = { backStack.add(RelaysKey) },
                        )
                    }
                    entry<ExploreKey> { PlaceholderScreen(TopLevel.Explore) }
                    entry<MessagesKey> { PlaceholderScreen(TopLevel.Messages) }
                    entry<NotificationsKey> { PlaceholderScreen(TopLevel.Notifications) }
                    entry<ProfileKey> {
                        ProfileRoute(key = account, onBack = null, onOpenNote = openNote, onOpenProfile = openProfile)
                    }
                    entry<NoteKey> { key ->
                        ThreadRoute(
                            noteId = key.id,
                            author = key.author,
                            onBack = back,
                            onOpenNote = openNote,
                            onOpenProfile = openProfile,
                        )
                    }
                    entry<UserKey> { key ->
                        PublicKey.parse(key.pubkey)?.let {
                            ProfileRoute(key = it, onBack = back, onOpenNote = openNote, onOpenProfile = openProfile)
                        }
                    }
                    entry<RelaysKey> { PlaceholderScreen(Icons.Outlined.Hub, R.string.relays_title) }
                },
        )
    }
}

private fun NavBackStack<NavKey>.pop() {
    if (size > 1) removeAt(lastIndex)
}
