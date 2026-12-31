package dev.quiet.launcher

import android.text.format.DateFormat
import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---- Layout (dp on a 960 x 540 dp screen) -------------------------------------------------------

private const val COLUMNS = 7
private val SIDE = 56.dp
/** Each app's slot; the icon ([ICON_DP]) sits in the middle with room to lift. */
private val TILE = 96.dp
private val IconShape = RoundedCornerShape(percent = (ICON_RADIUS * 100).roundToInt())
private val COL_GAP = 28.dp
/**
 * Rows are further apart than columns: with the focused row resting at [PIVOT], the row above
 * then ends just inside the fade and disappears, instead of leaving half-tiles under the headline.
 */
private val ROW_GAP = 44.dp
/** Where the scrolling area starts; the date, time and headline sit above it, fixed. */
private val GRID_TOP = 188.dp
private val SECTION_H = 40.dp
/** The focused row always comes to rest this far below the top of the scrolling area. */
private val PIVOT = 48.dp
/** Rows fade out over this distance as they scroll up under the headline. */
private val FADE = 30.dp
private val MENU_ROW = 48.dp

/** How tiles slide to new places (moving an app, sorting, favourites changing). */
private val Slide = spring(dampingRatio = 1f, stiffness = 500f, visibilityThreshold = IntOffset.VisibilityThreshold)

/** One easing for everything that eases: quick to start, long gentle settle. */
private val Calm = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** The remote's OK button (and Enter on a keyboard). */
private fun isOk(code: Int) = code == NativeKeyEvent.KEYCODE_DPAD_CENTER ||
    code == NativeKeyEvent.KEYCODE_ENTER ||
    code == NativeKeyEvent.KEYCODE_NUMPAD_ENTER

interface HomeActions {
    fun launch(app: LauncherApp, from: Rect?)
    fun toggleFavourite(app: LauncherApp)
    /** Saves a new order for one section ([keys] in their new order). */
    fun reorder(favouritesRow: Boolean, keys: List<String>)
    /** Back to A–Z for All apps. */
    fun sortAz()
    fun appInfo(app: LauncherApp)
    fun uninstall(app: LauncherApp)
    /** Stops showing [app] anywhere, until [unhide]. */
    fun hide(app: LauncherApp)
    fun unhide(app: LauncherApp)
    fun menuOpened()
    /** The first-run offer to set up the Home button is on screen: don't make it again. */
    fun homeSwitchOffered()
    /** Opens the TV settings page where the Home switch is turned on and off. */
    fun openHomeSwitchSettings()
    fun tick()
}

/**
 * The home screen. From the top: date and time; the focused app's name set large as the page's
 * headline, with one line about it; then the apps on uniform tiles in two sections, Favourites
 * and All apps. The headline and everything above it stay put; only the tiles scroll, and the
 * focused row always rests at the same height, so the eye never has to hunt for focus.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QuietHome(
    apps: List<LauncherApp>,
    /** Apps the user has hidden, to choose from when bringing one back. */
    hidden: List<LauncherApp>,
    favourites: List<String>,
    opened: Map<String, Long>,
    background: ImageBitmap?,
    homeSignal: Int,
    /** Show "Hold OK for options" under apps with nothing else to say, until the menu is found. */
    hint: Boolean,
    /** All apps are in the user's own order (offer "Sort A–Z"). */
    customOrder: Boolean,
    /** Whether the Home button opens Quiet; null on TVs where the switch isn't needed. */
    homeSwitch: Boolean?,
    /** First run: offer to set up the Home button, once. */
    offerHomeSwitch: Boolean,
    /** The current time; read only where it is shown, so a new minute redraws just that. */
    now: () -> Long,
    actions: HomeActions,
) {
    val byKey = remember(apps) { apps.associateBy { it.key } }
    /**
     * Each tile's place in the layout, so apps open out of their tile (even from the menu). Only
     * the reference is kept while scrolling; the position on screen is worked out on opening.
     */
    val places = remember { HashMap<String, LayoutCoordinates>() }
    fun boundsOf(cell: String?): Rect? = cell?.let { places[it] }?.takeIf { it.isAttached }?.boundsInWindow()
    // Arrive gently: the page fades in (and settles up a touch) once the apps are ready, and the
    // lit background fades in over the plain colour once it has been baked.
    val shown by animateFloatAsState(if (apps.isNotEmpty()) 1f else 0f, tween(700, easing = Calm), label = "shown")
    val bgShown by animateFloatAsState(if (background != null) 1f else 0f, tween(500, easing = Calm), label = "bg")
    val savedFavApps = remember(favourites, byKey) { favourites.mapNotNull { byKey[it] } }
    /**
     * Move mode: the cell being moved, and its section's order as it is being rearranged. The
     * arrows move the app through its section; OK places it (saved), Back puts it back.
     */
    var moving by remember { mutableStateOf<String?>(null) }
    var moveOrder by remember { mutableStateOf<List<String>>(emptyList()) }
    val movingFav = moving?.startsWith("fav:") == true
    val favApps = if (moving != null && movingFav) moveOrder.mapNotNull { byKey[it] } else savedFavApps
    val allApps = if (moving != null && !movingFav) moveOrder.mapNotNull { byKey[it] } else apps
    var focusedCell by remember { mutableStateOf<String?>(null) }
    val focusedApp = focusedCell?.let { byKey[it.substringAfter(':')] }
    var menuFor by remember { mutableStateOf<LauncherApp?>(null) }
    var homePanel by remember { mutableStateOf(false) }
    var hiddenPanel by remember { mutableStateOf(false) }
    var refocus by remember { mutableStateOf<String?>(null) }
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requester(cell: String) = requesters.getOrPut(cell) { FocusRequester() }

    val grid = rememberLazyGridState()
    val density = LocalDensity.current
    val pivot = remember(density) { PivotSpec(with(density) { PIVOT.toPx() }) }
    // The band of background that tiles dissolve into as they scroll up under the headline.
    val gridTopPx = with(density) { GRID_TOP.roundToPx() }
    val fadePx = with(density) { FADE.roundToPx() }
    val strip by produceState<ImageBitmap?>(null, background, gridTopPx, fadePx) {
        val bg = background
        if (bg == null) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            runCatching { fadeStrip(bg.asAndroidBitmap(), gridTopPx, fadePx)?.asImageBitmap() }.getOrNull()
        }
    }

    val firstCell = favApps.firstOrNull()?.let { "fav:" + it.key } ?: allApps.firstOrNull()?.let { "all:" + it.key }

    /** Position of a cell in the grid's item list (section labels count as items). */
    fun indexOf(cell: String): Int {
        val key = cell.substringAfter(':')
        val favBlock = if (favApps.isEmpty()) 0 else 1 + favApps.size
        return if (cell.startsWith("fav:")) {
            1 + favApps.indexOfFirst { it.key == key }
        } else {
            favBlock + 1 + allApps.indexOfFirst { it.key == key }
        }
    }

    /**
     * Scrolls so [cell]'s row rests at the pivot, as focus moves do. For when a tile moves under
     * focus (move mode, sorting) rather than focus moving to it. Uses the grid's own idea of
     * where the item goes, not where its slide animation has got to.
     */
    suspend fun followToPivot(cell: String) {
        withFrameNanos { }
        val info = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == cell }
        if (info == null) {
            val i = indexOf(cell)
            if (i >= 0) grid.scrollToItem(i)
            return
        }
        // Item offsets here start after the top content padding; the pivot is measured from
        // the top of the scrolling area itself.
        val delta = info.offset.y + grid.layoutInfo.beforeContentPadding - pivot.pivotPx
        if (abs(delta) > 1f) grid.animateScrollBy(delta, pivot.scrollAnimationSpec)
    }

    fun startMove(cell: String) {
        moveOrder = (if (cell.startsWith("fav:")) savedFavApps else apps).map { it.key }
        moving = cell
    }

    /** Moves the app being moved [by] places in its section (±1 sideways, ±a row up/down). */
    fun moveBy(by: Int) {
        val cell = moving ?: return
        val list = moveOrder.toMutableList()
        val from = list.indexOf(cell.substringAfter(':'))
        if (from < 0) return
        var to = from + by
        if (to < 0) return
        // Down from the row above a short last row: to the end.
        if (to > list.lastIndex) {
            if (by == COLUMNS && from / COLUMNS < list.lastIndex / COLUMNS) to = list.lastIndex else return
        }
        if (to == from) return
        list.add(to, list.removeAt(from))
        moveOrder = list
        actions.tick()
    }

    /** Ends move mode: OK keeps the new place, Back puts the app back where it was. */
    fun place(keep: Boolean) {
        val cell = moving ?: return
        if (keep) actions.reorder(cell.startsWith("fav:"), moveOrder)
        moving = null
        refocus = cell
    }

    // Keep the app being moved at the pivot as it changes rows.
    LaunchedEffect(moveOrder, moving) {
        moving?.let { followToPivot(it) }
    }

    // First focus, once the apps have loaded.
    LaunchedEffect(firstCell != null) {
        if (firstCell != null && focusedCell == null) {
            withFrameNanos { }
            runCatching { requester(firstCell).requestFocus() }
        }
    }
    // Once there is a home screen behind it to come back to.
    LaunchedEffect(offerHomeSwitch, focusedCell != null) {
        if (offerHomeSwitch && focusedCell != null) {
            homePanel = true
            actions.homeSwitchOffered()
        }
    }
    // The focused app went away (uninstalled, disabled): put focus on the first tile, or the
    // remote would have nothing to move.
    LaunchedEffect(apps, savedFavApps) {
        // Forget tiles that no longer exist.
        val cells = HashSet<String>(apps.size + savedFavApps.size)
        apps.forEach { cells += "all:" + it.key }
        savedFavApps.forEach { cells += "fav:" + it.key }
        places.keys.retainAll(cells)
        requesters.keys.retainAll(cells)
        // The app being moved was uninstalled under it: stop moving.
        if (moving != null && moving !in cells) moving = null
        val cell = focusedCell ?: return@LaunchedEffect
        val key = cell.substringAfter(':')
        val gone = if (cell.startsWith("fav:")) savedFavApps.none { it.key == key } else apps.none { it.key == key }
        if (gone && menuFor == null) {
            val target = if (cell.startsWith("fav:") && apps.any { it.key == key }) "all:$key" else firstCell
            focusedCell = null
            // Unless it is already on its way to a better place (the next tile, after hiding).
            if (target != null && refocus == null) refocus = target
        }
    }
    // Home (or Back) while already home: glide back to the first tile.
    LaunchedEffect(homeSignal) {
        if (homeSignal > 0 && firstCell != null) {
            menuFor = null
            homePanel = false
            hiddenPanel = false
            // Home mid-move: keep where the app was put.
            if (moving != null) {
                actions.reorder(movingFav, moveOrder)
                moving = null
            }
            grid.animateScrollToItem(0)
            runCatching { requester(firstCell).requestFocus() }
        }
    }
    // After the menu: keep focus where it was, or on the same app in All apps if its
    // Favourites tile has just been removed.
    LaunchedEffect(refocus) {
        val cell = refocus ?: return@LaunchedEffect
        try {
            val key = cell.substringAfter(':')
            val exists = if (cell.startsWith("fav:")) favApps.any { it.key == key } else apps.any { it.key == key }
            val target = when {
                exists -> cell
                apps.any { it.key == key } -> "all:$key"
                // Uninstalled while its menu was open.
                else -> firstCell
            } ?: return@LaunchedEffect
            withFrameNanos { }
            if (grid.layoutInfo.visibleItemsInfo.none { it.key == target }) {
                grid.scrollToItem(indexOf(target).coerceAtLeast(0))
                withFrameNanos { }
            }
            runCatching { requester(target).requestFocus() }
            // The tile may have moved under focus (sorted, placed): bring its row back to the pivot.
            followToPivot(target)
        } finally {
            // Only now: clearing it restarts this effect, which would cancel the work above.
            if (refocus == cell) refocus = null
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val bg = background
                if (bg == null || bgShown < 1f) drawRect(Palette.Bg)
                if (bg != null) {
                    drawImage(
                        bg,
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                        alpha = bgShown,
                        filterQuality = FilterQuality.Low,
                    )
                }
            },
    ) {
        Header(now, Modifier.fillMaxWidth().padding(start = SIDE, end = SIDE, top = 34.dp))
        Hero(
            focusedApp,
            opened,
            hint,
            moving != null,
            now,
            Modifier
                .fillMaxWidth()
                .padding(start = SIDE, end = SIDE, top = 70.dp)
                .graphicsLayer {
                    alpha = shown
                    translationY = (1f - shown) * 10.dp.toPx()
                },
        )

        CompositionLocalProvider(LocalBringIntoViewSpec provides pivot) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(COLUMNS),
                state = grid,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = GRID_TOP)
                    .fadeTop(fadePx.toFloat(), { strip }, { bgShown })
                    .graphicsLayer {
                        // Arrive: fade in and settle up a touch. (A layer only while this runs.)
                        alpha = shown
                        translationY = (1f - shown) * 16.dp.toPx()
                    },
                contentPadding = PaddingValues(start = SIDE, end = SIDE, top = 8.dp, bottom = 220.dp),
                horizontalArrangement = Arrangement.spacedBy(COL_GAP),
            ) {
                fun cell(prefix: String, app: LauncherApp) {
                    val key = prefix + app.key
                    item(key = key) {
                        Box(
                            Modifier
                                .animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = Slide)
                                // The app being moved passes over the others, not under them.
                                .zIndex(if (moving == key) 1f else 0f)
                                .fillMaxWidth()
                                .padding(bottom = ROW_GAP),
                            contentAlignment = Alignment.Center,
                        ) {
                            Tile(
                                app = app,
                                requester = requester(key),
                                moving = moving == key,
                                dimmed = moving != null && moving != key,
                                onMove = ::moveBy,
                                onPlace = ::place,
                                onFocused = {
                                    if (focusedCell != key) {
                                        if (focusedCell != null) actions.tick()
                                        focusedCell = key
                                    }
                                },
                                onPlaced = { places[key] = it },
                                onOpen = { actions.launch(app, boundsOf(key)) },
                                onMenu = {
                                    actions.menuOpened()
                                    menuFor = app
                                },
                            )
                        }
                    }
                }
                if (favApps.isNotEmpty()) {
                    item(key = "h:fav", span = { GridItemSpan(maxLineSpan) }) { SectionLabel("Favourites") }
                    favApps.forEach { cell("fav:", it) }
                }
                // Not before the apps have loaded: the grid holds its place by its first item, so
                // Favourites arriving above this label would start off scrolled out of sight.
                if (allApps.isNotEmpty()) {
                    item(key = "h:all", span = { GridItemSpan(maxLineSpan) }) { SectionLabel("All apps", allApps.size) }
                    allApps.forEach { cell("all:", it) }
                }
            }
        }
    }

    menuFor?.let { app ->
        val isFav = app.key in favourites
        val options = buildList {
            val cell = focusedCell
            val inFav = cell?.startsWith("fav:") == true
            add(MenuOption("Open") { actions.launch(app, boundsOf(cell)) })
            add(MenuOption(if (isFav) "Remove from Favourites" else "Add to Favourites") { actions.toggleFavourite(app) })
            if (cell != null && (if (inFav) savedFavApps.size else apps.size) > 1) {
                add(MenuOption("Move") { startMove(cell) })
            }
            if (!inFav && customOrder) add(MenuOption("Sort all apps A–Z") { actions.sortAz() })
            if (app.isSettings && homeSwitch != null) add(MenuOption("Home button") { homePanel = true })
            if (app.isSettings && hidden.isNotEmpty()) add(MenuOption("Hidden apps") { hiddenPanel = true })
            if (!app.isSettings) {
                add(MenuOption("Hide") {
                    // On to the next tile, so several can be hidden in a row.
                    val row = if (inFav) savedFavApps else apps
                    val i = row.indexOfFirst { it.key == app.key }
                    val next = row.getOrNull(i + 1) ?: row.getOrNull(i - 1)
                    if (next != null) refocus = (if (inFav) "fav:" else "all:") + next.key
                    actions.hide(app)
                })
            }
            if (!app.isSettings && !app.isInput) add(MenuOption("App info") { actions.appInfo(app) })
            if (!app.isSystem && !app.isSettings) add(MenuOption("Uninstall") { actions.uninstall(app) })
        }
        AppMenu(
            app = app,
            meta = metaLine(app, opened[app.key], now(), hint = false),
            options = options,
            onDismiss = {
                menuFor = null
                refocus = focusedCell
            },
            onTick = actions::tick,
        )
    }

    if (hiddenPanel) {
        val options = hidden.map { app ->
            MenuOption(app.label) {
                refocus = "all:" + app.key
                actions.unhide(app)
            }
        } + MenuOption("Close") {}
        Panel(
            400.dp,
            options,
            onDismiss = {
                hiddenPanel = false
                refocus = focusedCell
            },
            onTick = actions::tick,
        ) {
            Column(Modifier.padding(horizontal = 14.dp)) {
                Text("Hidden apps", style = QuietType.MenuTitle, color = Palette.Ink)
                Spacer(Modifier.height(10.dp))
                Text("Choose an app to show it again.", style = QuietType.Body, color = Palette.Ink2)
            }
        }
    }

    if (homePanel && homeSwitch != null) {
        HomeSwitchPanel(
            on = homeSwitch,
            onOpenSettings = actions::openHomeSwitchSettings,
            onDismiss = {
                homePanel = false
                refocus = focusedCell
            },
            onTick = actions::tick,
        )
    }
}

// ---- Header and headline ---------------------------------------------------------------------

@Composable
private fun Header(now: () -> Long, modifier: Modifier) {
    val ctx = LocalContext.current
    val t = now()
    // Weekday, day and month, in the order and words of the TV's language.
    val date = remember(t) {
        val locale = Locale.getDefault()
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(Date(t)).uppercase(locale)
    }
    val time = remember(t) { DateFormat.getTimeFormat(ctx).format(Date(t)) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(date, style = QuietType.Eyebrow, color = Palette.Ink3)
        Spacer(Modifier.weight(1f))
        Text(time, style = QuietType.Clock, color = Palette.Ink2)
    }
}

/** The focused app's name, large, with one quiet line under it. Changes slide up softly. */
@Composable
private fun Hero(
    app: LauncherApp?,
    opened: Map<String, Long>,
    hint: Boolean,
    moving: Boolean,
    now: () -> Long,
    modifier: Modifier,
) {
    AnimatedContent(
        targetState = app,
        transitionSpec = {
            (fadeIn(tween(260, delayMillis = 50, easing = Calm)) +
                slideInVertically(tween(380, easing = Calm)) { it / 6 }) togetherWith
                (fadeOut(tween(140, easing = Calm)) + slideOutVertically(tween(240, easing = Calm)) { -it / 10 }) using
                SizeTransform(clip = false)
        },
        contentKey = { it?.key },
        contentAlignment = Alignment.TopStart,
        modifier = modifier,
        label = "hero",
    ) { a ->
        Column {
            Text(
                a?.label ?: "",
                style = QuietType.Display,
                color = Palette.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                if (moving) "Move with the arrows   ·   OK to place   ·   Back to cancel"
                else a?.let { metaLine(it, opened[it.key], now(), hint) } ?: "",
                style = QuietType.Meta,
                color = Palette.Ink2,
                maxLines = 1,
            )
        }
    }
}

/**
 * The line under the headline: only things worth saying (the app's declared kind, when it was
 * last opened from here). Nothing rather than filler; until the options menu has been found,
 * apps with nothing to say point to it instead.
 */
private fun metaLine(app: LauncherApp, openedAt: Long?, now: Long, hint: Boolean): String {
    val kind = if (app.isSettings) "System" else app.category
    val last = openedAt?.let { "Opened " + ago(it, now) }
    val line = listOfNotNull(kind, last).joinToString("   ·   ")
    return if (line.isEmpty() && hint) "Hold OK for options" else line
}

internal fun ago(t: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val min = (now - t).coerceAtLeast(0L) / 60_000L
    if (min < 1) return "just now"
    if (min < 60) return "$min min ago"
    if (min < 24 * 60) return "${min / 60} h ago"
    // Days by the calendar: 47 hours ago is often the day before yesterday.
    fun day(at: Long) = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(day(t), day(now))
    return if (days <= 1) "yesterday" else "$days days ago"
}

@Composable
private fun SectionLabel(text: String, count: Int? = null) {
    Box(Modifier.fillMaxWidth().height(SECTION_H), contentAlignment = Alignment.BottomStart) {
        Row(Modifier.padding(bottom = 14.dp)) {
            Text(text.uppercase(), style = QuietType.Eyebrow, color = Palette.Ink3)
            if (count != null) {
                Spacer(Modifier.width(10.dp))
                Text("$count", style = QuietType.Eyebrow, color = Palette.Ink3.copy(alpha = 0.55f))
            }
        }
    }
}

// ---- Tiles -----------------------------------------------------------------------------------

/**
 * An app: its icon, nothing around it (the icon is the object). Focus brings it well forward
 * ([FOCUS_SCALE], deep soft shadow), no outline; OK held presses it in. One draw at rest, so a
 * full screen of them is cheap for the TV.
 */
@Composable
private fun Tile(
    app: LauncherApp,
    requester: FocusRequester,
    onFocused: () -> Unit,
    onPlaced: (LayoutCoordinates) -> Unit,
    onOpen: () -> Unit,
    onMenu: () -> Unit,
    /** This app is being moved: picked up, the arrows move it, OK/Back put it down. */
    moving: Boolean,
    /** Another app is being moved: step back so it stands out. */
    dimmed: Boolean,
    onMove: (Int) -> Unit,
    onPlace: (keep: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    val longFired = remember { booleanArrayOf(false) }
    /** In move mode, OK/Back act on release only if they were pressed in move mode. */
    val armed = remember { booleanArrayOf(false) }
    /** Tiles run right to left in right-to-left languages, so the arrows' steps swap too. */
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // For everything but the remote's keys: a screen reader's click, an air mouse, touch.
    val click by rememberUpdatedState<() -> Unit> {
        if (moving) {
            onPlace(true)
        } else if (!dimmed) {
            runCatching { requester.requestFocus() }
            onOpen()
        }
    }
    val longClick by rememberUpdatedState<() -> Unit> {
        if (!moving && !dimmed) {
            // The menu acts on the focused tile, so that has to be this one.
            runCatching { requester.requestFocus() }
            onMenu()
        }
    }
    val f by animateFloatAsState(if (focused) 1f else 0f, spring(dampingRatio = 1f, stiffness = 420f), label = "focus")
    val p by animateFloatAsState(if (pressed) 1f else 0f, spring(dampingRatio = 1f, stiffness = 1100f), label = "press")
    val m by animateFloatAsState(if (moving) 1f else 0f, spring(dampingRatio = 1f, stiffness = 420f), label = "moving")
    val d by animateFloatAsState(if (dimmed) 1f else 0f, tween(220, easing = Calm), label = "dim")
    // Picked up: a slow, slight float, so it reads as held rather than just focused.
    val float = if (moving) {
        rememberInfiniteTransition(label = "float").animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "float",
        )
    } else null

    Box(
        Modifier
            .size(TILE)
            .onPlaced(onPlaced)
            .focusRequester(requester)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused() else pressed = false
            }
            .onPreviewKeyEvent { ev ->
                val code = ev.nativeKeyEvent.keyCode
                if (moving) {
                    val step = when (code) {
                        NativeKeyEvent.KEYCODE_DPAD_LEFT -> if (rtl) 1 else -1
                        NativeKeyEvent.KEYCODE_DPAD_RIGHT -> if (rtl) -1 else 1
                        NativeKeyEvent.KEYCODE_DPAD_UP -> -COLUMNS
                        NativeKeyEvent.KEYCODE_DPAD_DOWN -> COLUMNS
                        else -> 0
                    }
                    if (step != 0) {
                        if (ev.type == KeyEventType.KeyDown) onMove(step)
                        return@onPreviewKeyEvent true
                    }
                    val ok = isOk(code)
                    if (ok || code == NativeKeyEvent.KEYCODE_BACK) {
                        when (ev.type) {
                            KeyEventType.KeyDown -> if (ev.nativeKeyEvent.repeatCount == 0) armed[0] = true
                            KeyEventType.KeyUp -> if (armed[0] && !ev.nativeKeyEvent.isCanceled) {
                                armed[0] = false
                                onPlace(ok)
                            }
                        }
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }
                armed[0] = false
                if (!isOk(code)) return@onPreviewKeyEvent false
                when (ev.type) {
                    KeyEventType.KeyDown -> {
                        if (ev.nativeKeyEvent.repeatCount == 0) {
                            pressed = true
                            longFired[0] = false
                        } else if (pressed && !longFired[0]) {
                            // Held: options instead of opening.
                            longFired[0] = true
                            pressed = false
                            onMenu()
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        val click = pressed && !longFired[0] && !ev.nativeKeyEvent.isCanceled
                        pressed = false
                        if (click) onOpen()
                        true
                    }
                    else -> false
                }
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick(label = "Open") { click(); true }
                onLongClick(label = "Options") { longClick(); true }
            }
            .pointerInput(Unit) { detectTapGestures(onLongPress = { longClick() }, onTap = { click() }) }
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            app.art,
            contentDescription = app.label,
            filterQuality = FilterQuality.Low,
            modifier = Modifier
                .size(ICON_DP.dp)
                .graphicsLayer {
                    // Focus brings the icon well forward (35 % bigger), so the selected
                    // app is obvious from the sofa.
                    val s = 1f + (FOCUS_SCALE - 1f) * f + 0.05f * m - 0.06f * p
                    scaleX = s
                    scaleY = s
                    translationY = (float?.value ?: 0f) * 2.dp.toPx() * m
                    shadowElevation = (30.dp.toPx() * f + 12.dp.toPx() * m)
                    shape = IconShape
                    clip = false
                    alpha = 1f - 0.62f * d
                }
                // The selected icon catches the light: a soft glint over its upper part.
                .drawWithCache {
                    val r = size.width * ICON_RADIUS
                    val shape = Path().apply {
                        addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r, r)))
                    }
                    val center = Offset(size.width * 0.70f, -size.height * 0.20f)
                    val radius = size.width * 0.95f
                    onDrawWithContent {
                        drawContent()
                        if (f > 0.01f) {
                            clipPath(shape) {
                                drawRect(
                                    Brush.radialGradient(
                                        listOf(Color.White.copy(alpha = 0.24f * f), Color.Transparent),
                                        center = center,
                                        radius = radius,
                                    ),
                                )
                            }
                        }
                    }
                },
        )
    }
}

@Composable
private fun AppArt(app: LauncherApp, size: Dp) {
    Image(
        app.art,
        contentDescription = app.label,
        modifier = Modifier.size(size),
        filterQuality = FilterQuality.Medium,
    )
}

// ---- Options menu ----------------------------------------------------------------------------

private class MenuOption(val label: String, val action: () -> Unit)

/** Hold OK on a tile: a small panel with the app at the top and a short list of actions. */
@Composable
private fun AppMenu(
    app: LauncherApp,
    meta: String,
    options: List<MenuOption>,
    onDismiss: () -> Unit,
    onTick: () -> Unit,
) {
    Panel(400.dp, options, onDismiss, onTick) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppArt(app, 52.dp)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(app.label, style = QuietType.MenuTitle, color = Palette.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (meta.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(meta, style = QuietType.Meta, color = Palette.Ink3, maxLines = 1)
                }
            }
        }
    }
}

/**
 * How to make the Home button open Quiet, or stop it. Only the TV's own settings can turn the
 * switch on, and Android puts an alarming warning in front of it, so say what to look for and
 * what the warning is about before going there.
 */
@Composable
private fun HomeSwitchPanel(on: Boolean, onOpenSettings: () -> Unit, onDismiss: () -> Unit, onTick: () -> Unit) {
    val name = stringResource(R.string.home_switch_label)
    val lines = if (on) {
        listOf("To go back to Google's home screen, turn off “$name” under Services in the TV's Accessibility settings.")
    } else {
        listOf(
            "The Home button opens Google's home screen. To open Quiet instead, turn on “$name” " +
                "under Services in the TV's Accessibility settings.",
            "Android will warn that it can collect the text you type. Quiet doesn't: it only " +
                "notices when Google's home screen opens.",
            "To find this again, hold OK on Settings.",
        )
    }
    val options = listOf(
        MenuOption("Open Accessibility settings", onOpenSettings),
        MenuOption(if (on) "Close" else "Not now") {},
    )
    Panel(480.dp, options, onDismiss, onTick) {
        Column(Modifier.padding(horizontal = 14.dp)) {
            Text(if (on) "Home opens Quiet" else "Make Home open Quiet", style = QuietType.MenuTitle, color = Palette.Ink)
            lines.forEach {
                Spacer(Modifier.height(10.dp))
                Text(it, style = QuietType.Body, color = Palette.Ink2)
            }
        }
    }
}

/** A small panel over the dimmed page: a header, then a short list of actions. */
@Composable
private fun Panel(
    width: Dp,
    options: List<MenuOption>,
    onDismiss: () -> Unit,
    onTick: () -> Unit,
    header: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        SideEffect { (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0.62f) }
        val first = remember { FocusRequester() }
        var focusedRow by remember { mutableIntStateOf(-1) }
        // One highlight that slides between rows (rows fading their own highlights in and out
        // flash two half-lit pills mid-move, which reads as flicker).
        val rowPx = with(LocalDensity.current) { MENU_ROW.toPx() }
        val highlightY by animateFloatAsState(
            focusedRow.coerceAtLeast(0) * rowPx,
            spring(dampingRatio = 1f, stiffness = 700f),
            label = "highlight",
        )
        val shape = RoundedCornerShape(26.dp)
        Column(
            Modifier
                .width(width)
                .background(Palette.Panel, shape)
                .border(1.dp, Palette.Hairline, shape)
                .padding(horizontal = 18.dp, vertical = 22.dp),
        ) {
            header()
            Spacer(Modifier.height(18.dp))
            Column(
                // Hidden apps can be more than fit: the list scrolls with the focus.
                Modifier.heightIn(max = MENU_ROW * 7).verticalScroll(rememberScrollState()).drawBehind {
                    if (focusedRow >= 0) {
                        drawRoundRect(
                            Palette.Paper,
                            topLeft = Offset(0f, highlightY),
                            size = Size(size.width, rowPx),
                            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                        )
                    }
                },
            ) {
                options.forEachIndexed { i, o ->
                    MenuRow(
                        label = o.label,
                        lit = focusedRow == i,
                        requester = if (i == 0) first else null,
                        onFocused = {
                            if (focusedRow >= 0 && focusedRow != i) onTick()
                            focusedRow = i
                        },
                        onClick = {
                            onDismiss()
                            o.action()
                        },
                    )
                }
            }
        }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { first.requestFocus() }
        }
    }
}

@Composable
private fun MenuRow(label: String, lit: Boolean, requester: FocusRequester?, onFocused: () -> Unit, onClick: () -> Unit) {
    // The text darkens as the sliding highlight arrives under it.
    val f by animateFloatAsState(if (lit) 1f else 0f, tween(160, easing = Calm), label = "row")
    val source = remember { MutableInteractionSource() }
    // OK acts only when it was pressed here. The menu opens while OK is still held on a tile,
    // and a remote keeps repeating a held key: without this, those repeats would land on the
    // first row and letting go would open the app straight from the menu.
    val armed = remember { booleanArrayOf(false) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(MENU_ROW)
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .onFocusChanged {
                if (it.isFocused) onFocused() else armed[0] = false
            }
            .onPreviewKeyEvent { ev ->
                if (!isOk(ev.nativeKeyEvent.keyCode)) return@onPreviewKeyEvent false
                when (ev.type) {
                    KeyEventType.KeyDown -> {
                        if (ev.nativeKeyEvent.repeatCount == 0) armed[0] = true
                        true
                    }
                    KeyEventType.KeyUp -> {
                        if (armed[0] && !ev.nativeKeyEvent.isCanceled) {
                            armed[0] = false
                            onClick()
                        }
                        true
                    }
                    else -> false
                }
            }
            // Pointer clicks (a mouse, or touch on a phone) still work.
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            label,
            style = QuietType.MenuItem,
            color = lerp(Palette.Ink, Palette.InkOnPaper, f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---- Scrolling -------------------------------------------------------------------------------

/**
 * Brings the focused row to rest at a fixed height ([pivotPx] below the top of the scrolling
 * area) instead of the default "just scroll it into view", with one calm, critically damped
 * spring. The scroller clamps at the ends, so the first rows simply stay where they are.
 */
@OptIn(ExperimentalFoundationApi::class)
private class PivotSpec(val pivotPx: Float) : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> = spring(dampingRatio = 1f, stiffness = 240f)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - pivotPx
}

/**
 * Rows dissolve into the page over the top [fadePx] of this element. Rather than fading the
 * content itself (which means drawing the whole grid offscreen every frame), the matching band
 * of the page's background is laid over it, opaque at the top edge and clear at the bottom: one
 * small image. The page must start at the window's top left, as the background does. Until the
 * background is ready, the plain page colour does the same; [bgShown] crossfades between them
 * as the background itself fades in.
 */
private fun Modifier.fadeTop(fadePx: Float, strip: () -> ImageBitmap?, bgShown: () -> Float): Modifier =
    drawWithContent {
        drawContent()
        val s = strip()
        val a = if (s == null) 0f else bgShown()
        if (a < 1f) {
            drawRect(
                Brush.verticalGradient(0f to Palette.Bg, 1f to Palette.Bg.copy(alpha = 0f), startY = 0f, endY = fadePx),
                size = Size(size.width, fadePx),
                alpha = 1f - a,
            )
        }
        if (s != null && a > 0f) {
            drawImage(s, dstSize = IntSize(s.width, s.height), alpha = a, filterQuality = FilterQuality.None)
        }
    }
