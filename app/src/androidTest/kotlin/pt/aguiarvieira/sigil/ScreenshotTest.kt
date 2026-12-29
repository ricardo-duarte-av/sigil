package pt.aguiarvieira.sigil

import android.content.Intent
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Drives the real app on an emulator and saves a full-screen PNG of the home feed, a thread, a
 * search, notifications and the profile, in the light and then the dark theme. Run by
 * `.github/workflows/screenshots.yml`, which pulls the PNGs into `screenshots/` and commits them.
 *
 * It signs in read-only with the npub passed as the `npub` instrumentation argument and reads the
 * public relays, so the shots show live content: the account should follow plenty of people.
 * UiAutomator drives it rather than a Compose test rule: the morphing sigils animate forever, and
 * Compose would never report idle.
 *
 * Every screen is captured on its own: one that fails to load is logged and skipped, so the run
 * still keeps the others.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext
    private val npub: String
        get() = checkNotNull(InstrumentationRegistry.getArguments().getString("npub")) { "Pass -e npub npub1…" }

    private val outputDir: File by lazy {
        // Internal storage: the workflow copies it out with `run-as`.
        File(context.filesDir, "screenshots").apply {
            deleteRecursively()
            mkdirs()
        }
    }

    @Test
    fun captureScreens() {
        device.executeShellCommand("cmd uimode night no")
        launch()

        waitForText(READ_ONLY)
        settle(SHORT_SETTLE_MS)
        capture("light", "01-onboarding") {}
        signIn()

        tour("light")
        device.executeShellCommand("cmd uimode night yes")
        settle(SHORT_SETTLE_MS)
        tour("dark")
        device.executeShellCommand("cmd uimode night no")
    }

    private fun launch() {
        val intent =
            requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        device.wait(Until.hasObject(By.pkg(context.packageName).depth(0)), LAUNCH_TIMEOUT_MS)
    }

    private fun signIn() {
        device.findObject(By.text(READ_ONLY)).click()
        // Set through accessibility: no keyboard opens to cover the button.
        find(By.clazz(EDIT_TEXT)).text = npub
        settle(SHORT_SETTLE_MS)
        // Read-only is the last way in, so its button sits below the fold: UiAutomator sees only what's on screen.
        device.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 1f)
        val button = device.wait(Until.findObject(By.text(CONTINUE)), UI_TIMEOUT_MS)
        if (button != null) {
            button.click()
        } else {
            // The field's Go action signs in too.
            find(By.clazz(EDIT_TEXT)).click()
            device.pressEnter()
        }
        if (!device.wait(Until.hasObject(By.text(HOME)), LOAD_TIMEOUT_MS)) {
            capture("light", "00-sign-in-failed") {}
            error("Sign-in didn't reach Home; see screenshots/light/00-sign-in-failed.png")
        }
    }

    /** Each shot is given time to fetch from the relays and load images. */
    private fun tour(theme: String) {
        capture(theme, "02-home") {
            navItem(HOME).click()
            // The empty state shows until the first notes arrive.
            device.wait(Until.gone(By.textStartsWith(FEED_EMPTY)), LOAD_TIMEOUT_MS)
            // The light pass scrolled the feed looking for a note to open.
            repeat(MAX_SCROLLS) { feed().scroll(Direction.UP, 1f) }
            settle(LOAD_SETTLE_MS)
            // Live streams head the feed with their thumbnails, whatever they show: start below them.
            repeat(MAX_SCROLLS) {
                // Contains, not equals: a card's texts may be merged into one label ("LIVE, Nostr24").
                if (!device.hasObject(By.textContains(LIVE_BADGE)) && !device.hasObject(By.descContains(LIVE_BADGE))) {
                    return@repeat
                }
                feed().scroll(Direction.DOWN, SCROLL_STEP)
                settle(SHORT_SETTLE_MS)
            }
        }
        capture(theme, "03-thread") {
            openPlainNote()
            settle(LOAD_SETTLE_MS)
        }
        backToNavigation()
        capture(theme, "04-search") {
            navItem(EXPLORE).click()
            settle(SHORT_SETTLE_MS)
            // The dark pass finds the light pass's search still showing.
            if (!device.hasObject(By.clazz(EDIT_TEXT).text(SEARCH_QUERY))) {
                find(By.text(SEARCH_HINT)).click()
                // The collapsed bar and the expanded one each have a field: type into the one with focus.
                find(By.clazz(EDIT_TEXT).focused(true)).text = SEARCH_QUERY
                // The field's Search action runs the search and collapses the bar onto the results.
                device.pressEnter()
            }
            settle(LOAD_SETTLE_MS)
        }
        backToNavigation()
        capture(theme, "05-notifications") {
            navItem(NOTIFICATIONS).click()
            settle(LOAD_SETTLE_MS)
        }
        capture(theme, "06-profile") {
            navItem(PROFILE).click()
            settle(LOAD_SETTLE_MS)
        }
    }

    /**
     * Opens the topmost note that isn't a live stream, as a thread. A stream opens its player, which
     * the emulator can't play. Scrolls on when no card on screen will do.
     */
    private fun openPlainNote() {
        // Cards are looked up again after every try: going back leaves the old ones stale.
        var skip = 0
        repeat(MAX_NOTE_TRIES) {
            val card = noteCards().filterNot(::isLive).getOrNull(skip)
            if (card == null) {
                feed().scroll(Direction.DOWN, SCROLL_PAGE)
                skip = 0
            } else {
                // Its top corner: the middle may be an image or video, which opens the media viewer.
                val bounds = card.visibleBounds
                device.click(bounds.right - CARD_TAP_INSET_PX, bounds.top + CARD_TAP_INSET_PX)
                if (device.wait(Until.hasObject(By.text(THREAD_TITLE)), UI_TIMEOUT_MS)) return
                // Only goes back if something opened, so a tap that missed can't leave the app.
                backToNavigation()
                skip++
            }
            settle(SHORT_SETTLE_MS)
        }
        error("No plain note in the feed")
    }

    /** The tallest scrolling list on screen: the feed, not a row of chips or tabs. */
    private fun feed(): UiObject2 = device.findObjects(By.scrollable(true)).maxBy { it.visibleBounds.height() }

    /** The note cards fully inside the feed, top first. */
    private fun noteCards(): List<UiObject2> {
        val feed = feed()
        return feed
            .findObjects(By.clickable(true))
            .filter { it.visibleBounds.height() > NOTE_MIN_HEIGHT_PX && it.visibleBounds.top >= feed.visibleBounds.top }
            .sortedBy { it.visibleBounds.top }
    }

    /** A stream: a feed card says "Live stream", and one in the streams row at the top has a LIVE badge. */
    private fun isLive(card: UiObject2): Boolean =
        card.text.orEmpty().contains(LIVE_LABEL) ||
            card.hasObject(By.textContains(LIVE_LABEL)) ||
            card.text.orEmpty().contains(LIVE_BADGE) ||
            card.contentDescription.orEmpty().contains(LIVE_BADGE) ||
            card.hasObject(By.textContains(LIVE_BADGE)) ||
            card.hasObject(By.descContains(LIVE_BADGE))

    /** Back until the navigation bar shows with no Back button, bounded so it can't leave the app. */
    private fun backToNavigation() {
        repeat(MAX_BACKS) {
            if (device.hasObject(By.text(NOTIFICATIONS)) && !device.hasObject(By.desc(BACK))) return
            device.pressBack()
            settle(SHORT_SETTLE_MS)
        }
    }

    /** The navigation item with [label]: the lowest match on screen, since a title may share it. */
    private fun navItem(label: String): UiObject2 {
        waitForText(label)
        return device.findObjects(By.text(label)).maxBy { it.visibleBounds.bottom }
    }

    private fun capture(
        theme: String,
        name: String,
        block: () -> Unit,
    ) {
        runCatching {
            block()
            device.waitForIdle()
            val file = File(File(outputDir, theme).apply { mkdirs() }, "$name.png")
            check(device.takeScreenshot(file)) { "takeScreenshot failed" }
            Log.i(TAG, "Captured $theme/$name.png")
        }.onFailure { Log.w(TAG, "Skipped $theme/$name: ${it.message}") }
    }

    private fun find(selector: BySelector): UiObject2 =
        checkNotNull(device.wait(Until.findObject(selector), UI_TIMEOUT_MS)) { "Not on screen: $selector" }

    private fun waitForText(
        text: String,
        timeoutMs: Long = UI_TIMEOUT_MS,
    ) {
        check(device.wait(Until.hasObject(By.text(text)), timeoutMs)) { "'$text' didn't appear" }
    }

    private fun settle(ms: Long) = Thread.sleep(ms)

    private companion object {
        const val TAG = "ScreenshotTest"
        const val EDIT_TEXT = "android.widget.EditText"
        const val READ_ONLY = "Browse with a public key"
        const val CONTINUE = "Continue"
        const val HOME = "Home"
        const val EXPLORE = "Explore"
        const val NOTIFICATIONS = "Notifications"
        const val PROFILE = "Profile"
        const val BACK = "Back"
        const val FEED_EMPTY = "Nothing here yet"
        const val SEARCH_HINT = "Search people and notes"
        const val SEARCH_QUERY = "nostr"
        const val NOTE_MIN_HEIGHT_PX = 200
        const val LIVE_LABEL = "Live stream"
        const val LIVE_BADGE = "LIVE"
        const val THREAD_TITLE = "Thread"
        const val CARD_TAP_INSET_PX = 48
        const val SCROLL_STEP = 0.4f
        const val MAX_SCROLLS = 3
        const val MAX_NOTE_TRIES = 6
        const val SCROLL_PAGE = 0.8f
        const val MAX_BACKS = 4
        const val LAUNCH_TIMEOUT_MS = 20_000L
        const val UI_TIMEOUT_MS = 15_000L
        const val LOAD_TIMEOUT_MS = 60_000L
        const val SHORT_SETTLE_MS = 2_000L
        const val LOAD_SETTLE_MS = 12_000L
    }
}
