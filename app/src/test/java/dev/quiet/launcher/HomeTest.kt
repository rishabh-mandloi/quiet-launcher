package dev.quiet.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class HomeTest {

    @get:Rule
    val rule = createComposeRule()

    private fun app(name: String) =
        LauncherApp(name, name, Intent(), ImageBitmap(8, 8), category = null, isSystem = false, isSettings = false)

    private var apps by mutableStateOf(listOf("Alpha", "Bravo", "Charlie").map(::app))
    private var favourites by mutableStateOf(listOf("Alpha", "Bravo"))
    private var time by mutableStateOf(1_000_000L)
    private var opened by mutableStateOf<Map<String, Long>>(emptyMap())
    private val launched = mutableListOf<String>()
    private var homeSwitch by mutableStateOf<Boolean?>(null)
    private var offer by mutableStateOf(false)
    private var settingsOpened = 0
    private var hidden by mutableStateOf<List<LauncherApp>>(emptyList())

    private val actions = object : HomeActions {
        override fun launch(app: LauncherApp, from: Rect?) { launched += app.key }
        override fun toggleFavourite(app: LauncherApp) {
            favourites = if (app.key in favourites) favourites - app.key else favourites + app.key
        }
        override fun reorder(favouritesRow: Boolean, keys: List<String>) {
            if (favouritesRow) favourites = keys else apps = keys.map { k -> apps.first { it.key == k } }
        }
        override fun sortAz() = Unit
        override fun appInfo(app: LauncherApp) = Unit
        override fun uninstall(app: LauncherApp) = Unit
        override fun hide(app: LauncherApp) { apps = apps - app; hidden = hidden + app }
        override fun unhide(app: LauncherApp) { hidden = hidden - app; apps = apps + app }
        override fun menuOpened() = Unit
        override fun homeSwitchOffered() { offer = false }
        override fun openHomeSwitchSettings() { settingsOpened++ }
        override fun tick() = Unit
    }

    private fun show(direction: LayoutDirection = LayoutDirection.Ltr) {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                QuietHome(
                    apps, hidden, favourites, opened, null, 0, hint = false, customOrder = false,
                    homeSwitch = homeSwitch, offerHomeSwitch = offer, now = { time }, actions = actions,
                )
            }
        }
        rule.waitForIdle()
    }

    /** As on a TV: with a remote, not touch (where menu rows can't be focused). */
    @Before
    fun useTheRemote() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)

    /** Tiles of [name] in screen order: Favourites (if it is one), then All apps. */
    private fun tile(name: String, index: Int) = rule.onAllNodesWithContentDescription(name)[index]

    private fun openMenu(name: String, index: Int) {
        tile(name, index).performSemanticsAction(SemanticsActions.OnLongClick)
        rule.waitForIdle()
    }

    private fun press(key: Key, inPanel: Boolean = false) {
        val window = hasAnyAncestor(isDialog())
        rule.onNode(isFocused() and (if (inPanel) window else window.not())).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    /** Hidden, a favourite is missing from the row; shown again, it is back where it was. */
    @Test
    fun aHiddenAppKeepsItsPlaceForItsReturn() {
        val ctx = RuntimeEnvironment.getApplication()
        val all = listOf("a", "b", "c").map(::app)
        Apps.saveFavourites(ctx, listOf("a", "b", "c"), setOf("a", "b", "c"))
        Apps.saveOrder(ctx, listOf("c", "b", "a"), setOf("a", "b", "c"))
        val here = all.filter { it.key != "b" }
        assertEquals(listOf("a", "c"), Apps.favourites(ctx, here, save = true))
        // Other changes made while it is away.
        Apps.saveFavourites(ctx, listOf("a", "c"), setOf("a", "c"))
        Apps.saveOrder(ctx, listOf("c", "a"), setOf("a", "c"))
        assertEquals(listOf("a", "b", "c"), Apps.favourites(ctx, all, save = true))
        assertEquals(listOf("c", "b", "a"), Apps.arrange(ctx, all).map { it.key })
        Apps.saveHidden(ctx, setOf("b", "input:tv/.Hdmi/HW1"))
        assertEquals(setOf("b", "input:tv/.Hdmi/HW1"), Apps.hidden(ctx))
        Apps.saveHidden(ctx, emptySet())
        assertEquals(emptySet<String>(), Apps.hidden(ctx))
    }

    @Test
    fun firstTileHasFocusAndOkOpensIt() {
        show()
        tile("Alpha", 0).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(listOf("Alpha"), launched)
    }

    /** As at power-on: the page is up before the apps are. More than one row of favourites. */
    @Test
    fun opensAtFavouritesWhenTheAppsLoadLate() {
        apps = emptyList()
        favourites = emptyList()
        show()
        favourites = listOf("Alpha") + (1..9).map { "Favourite $it" }
        apps = (favourites + (1..60).map { "Other $it" }).map(::app)
        rule.waitForIdle()
        rule.onNodeWithText("FAVOURITES").assertIsDisplayed()
        tile("Alpha", 0).assertIsFocused()
    }

    @Test
    fun removingAFavouriteKeepsFocusOnTheAppInAllApps() {
        show()
        openMenu("Bravo", 0)
        rule.onNodeWithText("Remove from Favourites").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Alpha"), favourites)
        tile("Bravo", 0).assertIsFocused()
    }

    @Test
    fun focusIsNotLostWhenAnAppGoesAwayUnderItsMenu() {
        show()
        openMenu("Charlie", 0)
        apps = apps.filter { it.key != "Charlie" }
        rule.waitForIdle()
        rule.onNodeWithText("Open").performClick()
        rule.waitForIdle()
        tile("Alpha", 0).assertIsFocused()
    }

    @Test
    fun moveFollowsTheArrows() {
        show()
        openMenu("Alpha", 1)
        rule.onNodeWithText("Move").performClick()
        rule.waitForIdle()
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        assertEquals(listOf("Bravo", "Alpha", "Charlie"), apps.map { it.key })
    }

    @Test
    fun moveFollowsTheArrowsRightToLeft() {
        show(LayoutDirection.Rtl)
        openMenu("Alpha", 1)
        rule.onNodeWithText("Move").performClick()
        rule.waitForIdle()
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        assertEquals(listOf("Bravo", "Alpha", "Charlie"), apps.map { it.key })
    }

    @Test
    fun firstRunOffersTheHomeButtonAndNotNowGoesBackToTheApps() {
        homeSwitch = false
        offer = true
        show()
        rule.onNodeWithText("Make Home open Quiet").assertExists()
        assertEquals("the offer is made once", false, offer)
        rule.onNodeWithText("Not now").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Make Home open Quiet").assertDoesNotExist()
        tile("Alpha", 0).assertIsFocused()
        assertEquals(0, settingsOpened)
    }

    @Test
    fun theHomeButtonIsUnderTheOptionsOfSettings() {
        apps = apps + app("Settings").copy(isSettings = true)
        homeSwitch = true
        show()
        openMenu("Settings", 0)
        rule.onNodeWithText("Home button").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Home opens Quiet").assertExists()
        rule.onNodeWithText("Open Accessibility settings").performClick()
        rule.waitForIdle()
        assertEquals(1, settingsOpened)
        tile("Settings", 0).assertIsFocused()
    }

    @Test
    fun hidingMovesOnToTheNextAppAndSettingsBringsItBack() {
        apps = apps + app("Settings").copy(isSettings = true)
        show()
        openMenu("Bravo", 1)
        rule.onNodeWithText("Hide").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription("Bravo").assertCountEquals(0)
        tile("Charlie", 0).assertIsFocused()
        openMenu("Settings", 0)
        rule.onNodeWithText("Hide").assertDoesNotExist()
        rule.onNodeWithText("Hidden apps").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Bravo").performClick()
        rule.waitForIdle()
        // Back in Favourites as well, which lists it still; focus goes to the one in All apps.
        tile("Bravo", 1).assertIsFocused()
    }

    @Test
    fun hidingTheLastFavouriteDoesNotLoseFocus() {
        favourites = listOf("Alpha")
        show()
        openMenu("Alpha", 0)
        rule.onNodeWithText("Hide").performClick()
        rule.waitForIdle()
        tile("Bravo", 0).assertIsFocused()
    }

    @Test
    fun aLongListOfHiddenAppsScrollsWithTheRemote() {
        hidden = (1..20).map { app("Hidden $it") }
        apps = apps + app("Settings").copy(isSettings = true)
        show()
        openMenu("Settings", 0)
        rule.onNodeWithText("Hidden apps").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Hidden 20").assertIsNotDisplayed()
        repeat(19) { press(Key.DirectionDown, inPanel = true) }
        rule.onNodeWithText("Hidden 20").assertIsDisplayed()
        press(Key.DirectionCenter, inPanel = true)
        tile("Hidden 20", 0).assertIsFocused()
    }

    @Test
    fun withoutGoogleTvThereIsNoHomeButtonOption() {
        apps = apps + app("Settings").copy(isSettings = true)
        show()
        openMenu("Settings", 0)
        rule.onNodeWithText("Open").assertExists()
        rule.onNodeWithText("Home button").assertDoesNotExist()
    }

    @Test
    fun lastOpenedStaysCurrent() {
        opened = mapOf("Alpha" to time)
        show()
        rule.onNodeWithText("Opened just now").assertExists()
        time += 2 * 3_600_000L
        rule.waitForIdle()
        rule.onNodeWithText("Opened 2 h ago").assertExists()
    }

    @Test
    fun aBrokenIconDoesNotTakeTheOthersDown() {
        val ctx: Context = RuntimeEnvironment.getApplication()
        val pm = shadowOf(ctx.packageManager)
        for (name in listOf("good", "broken")) {
            val component = ComponentName("test.$name", "test.$name.Main")
            val info = ApplicationInfo().apply {
                packageName = component.packageName
                this.name = name
                nonLocalizedLabel = name
                sourceDir = "/data/app/$name"
                icon = 1
                flags = ApplicationInfo.FLAG_INSTALLED
            }
            pm.installPackage(PackageInfo().apply { packageName = info.packageName; applicationInfo = info })
            pm.addOrUpdateActivity(ActivityInfo().apply {
                packageName = info.packageName
                this.name = component.className
                applicationInfo = info
                exported = true
            })
            pm.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
            pm.addDrawableResolution(info.packageName, info.icon, object : ColorDrawable(0xFF336699.toInt()) {
                override fun draw(canvas: Canvas) {
                    if (name == "broken") throw RuntimeException("Canvas: trying to draw too large bitmap")
                    super.draw(canvas)
                }
            })
        }
        assertEquals(listOf("test.broken", "test.good"), Apps.load(ctx).map { it.key }.filter { it.startsWith("test.") })
    }
}
