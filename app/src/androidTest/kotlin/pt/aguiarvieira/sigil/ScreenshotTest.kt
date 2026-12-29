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
 * Drives the real app on an emulator and saves a full-screen PNG of each main screen, in the light
 * and then the dark theme. Run by `.github/workflows/screenshots.yml`, which pulls the PNGs into
 * `screenshots/` and commits them.
 *
 * It signs in read-only with the npub passed as the `npub` instrumentation argument and reads the
 * public relays, so the shots show live content. UiAutomator drives it rather than a Compose test
 * rule: the morphing sigils animate forever, and Compose would never report idle.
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

        tabs("light")
        device.executeShellCommand("cmd uimode night yes")
        settle(SHORT_SETTLE_MS)
        tabs("dark")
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

    /** Every top-level destination, each given time to fetch from the relays and load images. */
    private fun tabs(theme: String) {
        TABS.forEachIndexed { i, tab ->
            capture(theme, "%02d-%s".format(i + 2, tab.lowercase())) {
                navItem(tab).click()
                settle(LOAD_SETTLE_MS)
            }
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
        val TABS = listOf(HOME, "Explore", "Notifications", "Messages", "Profile")
        const val LAUNCH_TIMEOUT_MS = 20_000L
        const val UI_TIMEOUT_MS = 15_000L
        const val LOAD_TIMEOUT_MS = 60_000L
        const val SHORT_SETTLE_MS = 2_000L
        const val LOAD_SETTLE_MS = 12_000L
    }
}
