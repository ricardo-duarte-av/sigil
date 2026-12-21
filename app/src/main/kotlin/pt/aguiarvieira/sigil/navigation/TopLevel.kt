package pt.aguiarvieira.sigil.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import pt.aguiarvieira.sigil.R

@Serializable data object HomeKey : NavKey

@Serializable data object ExploreKey : NavKey

@Serializable data object MessagesKey : NavKey

@Serializable data object NotificationsKey : NavKey

@Serializable data object ProfileKey : NavKey

/** The destinations in the navigation bar (phones) or rail (foldables, tablets). */
enum class TopLevel(
    val key: NavKey,
    @param:StringRes val label: Int,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    Home(HomeKey, R.string.nav_home, Icons.Outlined.Home, Icons.Filled.Home),
    Explore(ExploreKey, R.string.nav_explore, Icons.Outlined.Explore, Icons.Filled.Explore),
    Messages(MessagesKey, R.string.nav_messages, Icons.Outlined.Mail, Icons.Filled.Mail),
    Notifications(
        NotificationsKey,
        R.string.nav_notifications,
        Icons.Outlined.Notifications,
        Icons.Filled.Notifications,
    ),
    Profile(ProfileKey, R.string.nav_profile, Icons.Outlined.Person, Icons.Filled.Person),
}
