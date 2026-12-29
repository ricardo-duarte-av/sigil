package pt.aguiarvieira.sigil.screenshots

import android.app.Application
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import pt.aguiarvieira.sigil.core.designsystem.theme.SigilTheme
import pt.aguiarvieira.sigil.feature.feed.HomeScreen
import pt.aguiarvieira.sigil.feature.notifications.NotificationsScreen
import pt.aguiarvieira.sigil.feature.profile.ProfileScreen
import pt.aguiarvieira.sigil.feature.thread.ThreadScreen
import pt.aguiarvieira.sigil.navigation.TopLevel

/**
 * The README's screenshots: the main screens drawn on the JVM from [SampleData], light and dark,
 * into the repository's `screenshots/` folder. No relay, no account, no network: the pictures show
 * only the sample data.
 *
 * Recorded on request by the Screenshots workflow (`-Psigil.readmeScreenshots=true` with
 * `-Proborazzi.test.record=true`); otherwise skipped, so UI changes don't fail CI on stale pictures.
 * The plain [Application] keeps Hilt (and with it the app's data layer) out of the test.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class ReadmeScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun onlyWhenAsked() {
        assumeTrue(
            "README screenshots are drawn only when asked (-Psigil.readmeScreenshots=true)",
            System.getProperty(PROPERTY).toBoolean(),
        )
    }

    @Test
    fun homeLight() = home(dark = false)

    @Test
    fun homeDark() = home(dark = true)

    @Test
    fun threadLight() = thread(dark = false)

    @Test
    fun threadDark() = thread(dark = true)

    @Test
    fun notificationsLight() = notifications(dark = false)

    @Test
    fun notificationsDark() = notifications(dark = true)

    @Test
    fun profileLight() = profile(dark = false)

    @Test
    fun profileDark() = profile(dark = true)

    private fun home(dark: Boolean) =
        capture("home", dark, TopLevel.Home) {
            HomeScreen(
                state = SampleData.home,
                interactions = SampleData.interactions,
                liveStrip = {},
                onSelect = {},
                onRefresh = {},
                onLoadMore = {},
                onOpenNote = { _, _ -> },
                onOpenProfile = {},
                onOpenRelays = {},
                onOpenSearch = {},
                onOpenCommunities = {},
                onFindPeople = {},
                onCompose = {},
                onWriteArticle = {},
            )
        }

    private fun thread(dark: Boolean) =
        capture("thread", dark, TopLevel.Home) {
            ThreadScreen(
                state = SampleData.thread,
                interactions = SampleData.interactions,
                onBack = {},
                onOpenNote = { _, _ -> },
                onOpenProfile = {},
            )
        }

    private fun notifications(dark: Boolean) =
        capture("notifications", dark, TopLevel.Notifications) {
            NotificationsScreen(
                state = SampleData.notifications,
                onRefresh = {},
                onOpenNote = { _, _ -> },
                onOpenProfile = {},
                onTestBackground = {},
            )
        }

    private fun profile(dark: Boolean) =
        capture("profile", dark, TopLevel.Profile) {
            ProfileScreen(
                state = SampleData.profile,
                interactions = SampleData.interactions,
                onBack = null,
                onOpenNote = { _, _ -> },
                onOpenProfile = {},
                onOpenKey = {},
                onMessage = {},
                onEditProfile = {},
                onOpenMuteList = {},
                onOpenFollows = { _, _ -> },
                onOpenBookmarks = {},
                onOpenSettings = {},
                onOpenLists = {},
                onAddToList = {},
                onToggleFollow = {},
                onToggleMute = {},
                onSetStatus = {},
                onSignOut = {},
            )
        }

    /** [screen] inside the app's navigation bar, with [tab] selected, saved as `screenshots/<theme>/<name>.png`. */
    private fun capture(
        name: String,
        dark: Boolean,
        tab: TopLevel,
        screen: @Composable () -> Unit,
    ) {
        compose.setContent {
            // Inspection mode: note content skips its relay lookups (mentions, quotes, reactions).
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SigilTheme(darkTheme = dark, dynamicColor = false) {
                    NavigationSuiteScaffold(
                        navigationItems = {
                            TopLevel.entries.forEach { destination ->
                                val selected = destination == tab
                                NavigationSuiteItem(
                                    selected = selected,
                                    onClick = {},
                                    icon = {
                                        Icon(
                                            if (selected) destination.selectedIcon else destination.icon,
                                            contentDescription = null,
                                        )
                                    },
                                    label = { Text(stringResource(destination.label)) },
                                )
                            }
                        },
                    ) {
                        screen()
                    }
                }
            }
        }
        val theme = if (dark) "dark" else "light"
        // Relative to the app module: the repository's own screenshots folder, which the README shows.
        compose.onRoot().captureRoboImage("../screenshots/$theme/$name.png")
    }

    private companion object {
        const val PROPERTY = "sigil.readmeScreenshots"
    }
}
