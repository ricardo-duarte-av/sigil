package pt.aguiarvieira.sigil.navigation

import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import pt.aguiarvieira.sigil.home.HomeScreen
import pt.aguiarvieira.sigil.home.PlaceholderScreen

/**
 * The app shell: a short navigation bar on phones and a navigation rail on wider windows (the
 * scaffold picks from the window size class), around a Navigation 3 back stack.
 *
 * Choosing a destination makes it the stack's root, so Back from a top-level destination leaves the
 * app, as the platform expects. Per-tab stacks arrive with the first nested screens (M1).
 */
@Composable
fun SigilApp(modifier: Modifier = Modifier) {
    val backStack = rememberNavBackStack(HomeKey)
    val current = TopLevel.entries.firstOrNull { it.key == backStack.firstOrNull() } ?: TopLevel.Home

    NavigationSuiteScaffold(
        modifier = modifier,
        navigationItems = {
            TopLevel.entries.forEach { destination ->
                val selected = destination == current
                NavigationSuiteItem(
                    selected = selected,
                    onClick = {
                        if (!selected) {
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
            onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
            entryDecorators =
                listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
            entryProvider =
                entryProvider {
                    entry<HomeKey> { HomeScreen() }
                    entry<ExploreKey> { PlaceholderScreen(TopLevel.Explore) }
                    entry<MessagesKey> { PlaceholderScreen(TopLevel.Messages) }
                    entry<NotificationsKey> { PlaceholderScreen(TopLevel.Notifications) }
                    entry<ProfileKey> { PlaceholderScreen(TopLevel.Profile) }
                },
        )
    }
}
