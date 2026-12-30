package dev.jbrio.lightcar

import dev.jbrio.lightcar.car.ProjectionLayout
import com.thelightphone.sdk.car.LightCarProtocol

/**
 * Built-in app surfaces for the phone-side Drive screen and hardware-key
 * helpers. The projected launcher lists installed Light Car protocol apps as
 * [ProjectedApp] entries instead.
 */
enum class DriveApp(val title: String, val shortTitle: String) {
    Home("HOME", "HOME"),
    Navigation("NAVIGATION", "NAV"),
    Media("MEDIA", "MEDIA"),
    Phone("PHONE", "PHONE"),
    ;

    fun next(delta: Int): DriveApp {
        val values = entries
        return values[(ordinal + delta + values.size) % values.size]
    }
}

enum class ProjectedAppKind(val label: String) {
    MEDIA("MEDIA"),
    NAVIGATION("NAVIGATION"),
    OTHER("TOOL"),
}

data class ProjectedItem(
    val id: String,
    val title: String,
    val subtitle: String = "",
)

/**
 * Snapshot of one installed app that speaks the Light Car app protocol.
 * Produced by [dev.jbrio.lightcar.apps.CarAppRegistry] from a service reply and
 * consumed by both the Compose phone screen and the projected canvas.
 */
data class ProjectedApp(
    val packageName: String,
    val label: String,
    val kind: ProjectedAppKind = ProjectedAppKind.OTHER,
    /** Optional launcher icon override from the app's `icon` state ("music", "podcast", "audiobook", "map", "app"); blank follows [kind]. */
    val icon: String = "",
    val ready: Boolean = false,
    val status: String = "",
    val title: String = "",
    val subtitle: String = "",
    val album: String = "",
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val hasQueue: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val error: String = "",
    val items: List<ProjectedItem> = emptyList(),
    val activeItem: Int = -1,
    val shuffle: Boolean = false,
    /** Latest JPEG frame of the app's own map, reused by reference while [mapRevision] is unchanged. */
    val mapImage: ByteArray? = null,
    val mapRevision: Int = 0,
    val mapMime: String = "",
    /** Structured turn direction for navigation guidance, e.g. "left", "slight_right". */
    val maneuver: String = "",
    /** Current GPS speed and road speed limit in m/s (limit < 0 when unknown). */
    val speedMps: Float = 0f,
    val speedLimitMps: Float = -1f,
    /** Preferred distance/speed unit from the app: "km" or "mi"; blank follows locale. */
    val distanceUnit: String = "",
) {
    val displayTitle: String get() = title.ifBlank { label }

    /** Secondary facts drawn as separate lines under the title, without joined separators. */
    val metaLines: List<String>
        get() {
            val primary = subtitle.trim()
            val secondary = album.trim()
            return when {
                primary.isEmpty() && secondary.isEmpty() -> emptyList()
                primary.isEmpty() -> listOf(secondary)
                secondary.isEmpty() || secondary == primary -> listOf(primary)
                else -> listOf(primary, secondary)
            }
        }

    val statusLine: String
        get() = when {
            error.isNotBlank() -> error
            buffering -> "Buffering..."
            status.isNotBlank() -> status
            !ready -> "Starting..."
            playing -> "Playing"
            title.isNotBlank() -> "Paused"
            else -> "Nothing playing"
        }

    /** One-line summary under the app name on the launcher. */
    val launcherDetail: String
        get() = when (kind) {
            ProjectedAppKind.MEDIA -> when {
                !ready -> statusLine.ifBlank { "Starting..." }
                title.isNotBlank() -> when {
                    statusLine.equals("Playing", ignoreCase = true) -> "Playing $title"
                    statusLine.equals("Paused", ignoreCase = true) -> "Paused on $title"
                    else -> "$statusLine: $title"
                }
                else -> statusLine
            }
            ProjectedAppKind.NAVIGATION -> {
                val summary = statusLine.ifBlank { kind.label }
                when {
                    !ready -> summary
                    title.isNotBlank() && !title.equals(label, ignoreCase = true) -> "$summary: $title"
                    else -> summary
                }
            }
            else -> statusLine.ifBlank { kind.label }
        }

    /** Label for the centre button on a navigation app's projected control bar. */
    val navigationActionLabel: String
        get() = if (playing) "STOP" else "START"
}

/** Pages inside a projected navigation app. */
enum class NavPage { Map, Search, Results }

/**
 * Everything the projected screen needs to draw one frame. The Compose screen
 * and the in-car canvas renderer both read this same model, so what the driver
 * sees on the phone matches what is sent to the head unit.
 */
data class DriveUiState(
    val app: DriveApp = DriveApp.Home,
    val connection: String = "Disconnected",
    val detail: String = "",
    val location: String = "Location unavailable",
    val heading: String = "",
    val media: String = "Nothing playing",
    val mediaPlaying: Boolean = false,
    val call: String = "No call",
    val carAudioBytes: Long = 0,
    val videoError: String = "",
    val apps: List<ProjectedApp> = emptyList(),
    /** Package name of the app open on the projected screen, or null for the app launcher. */
    val selectedApp: String? = null,
    /** A media app's library list is showing instead of the now-playing page. */
    val showLibrary: Boolean = false,
    /** Sub-page of an open navigation app (map, address keyboard, search results). */
    val navPage: NavPage = NavPage.Map,
    /** Query typed on the projected address keyboard. */
    val navQuery: String = "",
    /** Page of the launcher or library list when it is longer than the screen; wraps around. */
    val listPage: Int = 0,
) {
    val openedApp: ProjectedApp?
        get() = selectedApp?.let { id -> apps.firstOrNull { it.packageName == id } }

    fun bodyLines(): List<String> = when (app) {
        DriveApp.Home -> listOf(connection)
        DriveApp.Navigation -> listOf(location)
        DriveApp.Media -> listOf(media)
        DriveApp.Phone -> listOf(call)
    }

    fun footerHint(): String = when (app) {
        DriveApp.Home -> "NAV   MEDIA   PHONE"
        DriveApp.Navigation -> "HOME   MEDIA   PHONE"
        DriveApp.Media -> "HOME   NAV   PHONE"
        DriveApp.Phone -> "HOME   NAV   MEDIA"
    }
}

/** Geometry shared by the canvas renderer and touch hit-testing. */
data class ProjectedMetrics(
    val contentLeft: Float,
    val contentTop: Float,
    val contentWidth: Float,
    val contentHeight: Float,
    val unit: Float,
    val padding: Float,
    val left: Float,
    val right: Float,
    val top: Float,
    val bottom: Float,
    val launcherTop: Float,
    val launcherRowHeight: Float,
    val libraryTop: Float,
    val libraryRowHeight: Float,
    val tabTop: Float,
    val tabBottom: Float,
    val tabWidth: Float,
) {
    val usableWidth: Float get() = (right - left).coerceAtLeast(1f)
    val launcherRows: Int
        get() = (((bottom - launcherTop) / launcherRowHeight).toInt()).coerceAtLeast(1)
    val libraryRows: Int
        get() = (((tabTop - libraryTop) / libraryRowHeight).toInt()).coerceAtLeast(1)
}

fun projectionMetrics(layout: ProjectionLayout): ProjectedMetrics {
    val contentLeft = layout.contentLeft.toFloat()
    val contentTop = layout.contentTop.toFloat()
    val contentWidth = layout.contentWidth.toFloat()
    val contentHeight = layout.contentHeight.toFloat()
    val unit = minOf(contentWidth, contentHeight)
    val padding = unit * 0.055f
    val left = contentLeft + padding
    val right = contentLeft + contentWidth - padding
    val top = contentTop + padding
    val bottom = contentTop + contentHeight - padding
    val tabHeight = unit * 0.135f
    return ProjectedMetrics(
        contentLeft = contentLeft,
        contentTop = contentTop,
        contentWidth = contentWidth,
        contentHeight = contentHeight,
        unit = unit,
        padding = padding,
        left = left,
        right = right,
        top = top,
        bottom = bottom,
        launcherTop = contentTop + contentHeight * 0.30f,
        launcherRowHeight = unit * 0.155f,
        libraryTop = contentTop + contentHeight * 0.30f,
        libraryRowHeight = unit * 0.100f,
        tabTop = bottom - tabHeight,
        tabBottom = bottom,
        tabWidth = ((right - left).coerceAtLeast(1f)) / 5f,
    )
}

sealed interface CarUiAction {
    data class OpenApp(val packageName: String) : CarUiAction
    data object BackToApps : CarUiAction
    data class Command(val command: String, val itemIndex: Int = -1) : CarUiAction
    data object ToggleLibrary : CarUiAction
    data object ToggleShuffle : CarUiAction
    data object NextListPage : CarUiAction

    // Projected navigation app pages.
    data object NavOpenSearch : CarUiAction
    data class NavTypeKey(val char: Char) : CarUiAction
    data object NavBackspace : CarUiAction
    data object NavSearchCancel : CarUiAction
    data object NavSubmitSearch : CarUiAction
    data object NavResultsEdit : CarUiAction
    data class NavSelectResult(val index: Int) : CarUiAction
    data class NavMapZoom(val zoom: MapZoom) : CarUiAction
    data object NavLocate : CarUiAction
}

/** The slice of a list that fits on screen. When the list overflows, its last row becomes a MORE row. */
data class ListWindow(val first: Int, val count: Int, val more: Boolean)

fun listWindow(total: Int, rows: Int, page: Int): ListWindow {
    if (total <= rows) return ListWindow(first = 0, count = total, more = false)
    val size = (rows - 1).coerceAtLeast(1)
    val pages = (total + size - 1) / size
    val first = page.mod(pages) * size
    return ListWindow(first, minOf(size, total - first), more = true)
}

/**
 * Shared geometry for a projected navigation app's address keyboard and result
 * list, used by both the canvas renderer and touch hit-testing.
 */
sealed interface NavKey {
    data class Glyph(val char: Char) : NavKey
    data object Delete : NavKey
}

/** Buttons on the projected navigation map; factors match a normal pinch step. */
enum class MapZoom(val factor: Float) {
    Out(0.6666667f),
    In(1.5f),
}

data class MapZoomButton(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    fun contains(x: Float, y: Float): Boolean = x >= left && x <= right && y >= top && y <= bottom
}

/**
 * Shared geometry for the projected map's plus/minus controls. They sit in the
 * map's bottom-left corner, mirroring the speed-limit pill on the bottom-right.
 */
object MapZoomControls {
    private const val WIDTH_UNITS = 0.132f
    private const val HEIGHT_UNITS = 0.156f
    private const val GAP_UNITS = 0.018f
    private const val MARGIN_UNITS = 0.035f

    fun button(zoom: MapZoom, m: ProjectedMetrics): MapZoomButton {
        val width = m.unit * WIDTH_UNITS
        val height = m.unit * HEIGHT_UNITS
        val gap = m.unit * GAP_UNITS
        val margin = m.unit * MARGIN_UNITS
        val left = m.left + margin + if (zoom == MapZoom.In) width + gap else 0f
        val top = m.tabTop - margin - height
        return MapZoomButton(left, top, left + width, top + height)
    }

    /** Recenter button stacked above the zoom-out button, same size and left edge. */
    fun locate(m: ProjectedMetrics): MapZoomButton {
        val out = button(MapZoom.Out, m)
        val height = out.bottom - out.top
        val top = out.top - m.unit * GAP_UNITS - height
        return MapZoomButton(out.left, top, out.right, top + height)
    }

    fun hitLocate(x: Float, y: Float, m: ProjectedMetrics): Boolean = locate(m).contains(x, y)

    fun hit(x: Float, y: Float, m: ProjectedMetrics): MapZoom? =
        MapZoom.entries.firstOrNull { button(it, m).contains(x, y) }
}

/** One keycap positioned in key-width columns (0..[NavLayout.KEY_COLUMNS]) on the keyboard. */
data class NavKeyCell(
    val key: NavKey,
    val start: Float,
    val width: Float = 1f,
)

object NavLayout {
    /**
     * Projected QWERTY keyboard rows. The number row sits above the letters so
     * house numbers and postcodes need no mode switch; the home row is centred
     * half a key in and the bottom letter row is flanked by a hyphen and delete,
     * giving every row a full-width rhythm.
     */
    val KEY_ROWS: List<String> = listOf(
        "1234567890",
        "QWERTYUIOP",
        "ASDFGHJKL",
        "ZXCVBNM",
    )
    const val KEY_COLUMNS = 10
    const val MAX_QUERY_LENGTH = 48

    val ROWS: List<List<NavKeyCell>> = listOf(
        KEY_ROWS[0].mapIndexed { index, char -> NavKeyCell(NavKey.Glyph(char), index.toFloat()) },
        KEY_ROWS[1].mapIndexed { index, char -> NavKeyCell(NavKey.Glyph(char), index.toFloat()) },
        KEY_ROWS[2].mapIndexed { index, char -> NavKeyCell(NavKey.Glyph(char), 0.5f + index) },
        buildList {
            add(NavKeyCell(NavKey.Glyph('-'), 0f, 1.5f))
            KEY_ROWS[3].forEachIndexed { index, char ->
                add(NavKeyCell(NavKey.Glyph(char), 1.5f + index))
            }
            add(NavKeyCell(NavKey.Delete, 8.5f, 1.5f))
        },
    )

    fun keyboardTop(m: ProjectedMetrics): Float = m.contentTop + m.contentHeight * 0.36f
    fun keyboardBottom(m: ProjectedMetrics): Float = m.tabTop - m.unit * 0.035f
    fun keyRowHeight(m: ProjectedMetrics): Float =
        ((keyboardBottom(m) - keyboardTop(m)) / ROWS.size).coerceAtLeast(1f)
    fun keyWidth(m: ProjectedMetrics): Float = m.usableWidth / KEY_COLUMNS
    fun cellLeft(m: ProjectedMetrics, cell: NavKeyCell): Float = m.left + cell.start * keyWidth(m)
    fun cellWidth(m: ProjectedMetrics, cell: NavKeyCell): Float = cell.width * keyWidth(m)

    /** Hit-tests the full key cell (the drawn keycap is inset inside it, so taps are forgiving). */
    fun keyAt(x: Float, y: Float, m: ProjectedMetrics): NavKey? {
        val top = keyboardTop(m)
        val bottom = keyboardBottom(m)
        if (y < top || y >= bottom) return null
        val row = ((y - top) / keyRowHeight(m)).toInt()
        val cells = ROWS.getOrNull(row) ?: return null
        val column = (x - m.left) / keyWidth(m)
        return cells.firstOrNull { column >= it.start && column < it.start + it.width }?.key
    }

    fun resultsTop(m: ProjectedMetrics): Float = m.contentTop + m.contentHeight * 0.36f
    fun resultRowHeight(m: ProjectedMetrics): Float = m.unit * 0.105f
    fun resultRows(m: ProjectedMetrics): Int =
        (((m.tabTop - m.unit * 0.025f - resultsTop(m)) / resultRowHeight(m)).toInt()).coerceAtLeast(1)

    fun resultIndexAt(x: Float, y: Float, m: ProjectedMetrics, itemCount: Int): Int? {
        if (x < m.left || x > m.right) return null
        if (y < resultsTop(m) || y > m.tabTop) return null
        val index = ((y - resultsTop(m)) / resultRowHeight(m)).toInt()
        val visible = minOf(itemCount, resultRows(m))
        return if (index in 0 until visible) index else null
    }
}

/**
 * Maps head-unit input to the projected Light Car UI and the phone's built-in
 * Drive cards. Pure functions so touch zones and steering-wheel keys are unit
 * tested on the host.
 */
object DriveInput {

    /** Projected UI: launcher app rows and app-page transport bar. */
    fun actionForTouch(x: Int, y: Int, layout: ProjectionLayout, state: DriveUiState): CarUiAction? {
        if (layout.width <= 0 || layout.height <= 0) return null
        val fx = (x - layout.contentLeft).toFloat() / layout.contentWidth
        val fy = (y - layout.contentTop).toFloat() / layout.contentHeight
        if (fx < 0f || fx > 1f || fy < 0f || fy > 1f) return null
        val metrics = projectionMetrics(layout)
        val selected = state.openedApp
        val yf = y.toFloat()
        val xf = x.toFloat()
        if (selected == null) {
            if (yf < metrics.launcherTop || xf < metrics.left || xf > metrics.right) return null
            val row = ((yf - metrics.launcherTop) / metrics.launcherRowHeight).toInt()
            val window = listWindow(state.apps.size, metrics.launcherRows, state.listPage)
            return when {
                window.more && row == metrics.launcherRows - 1 -> CarUiAction.NextListPage
                row in 0 until window.count -> CarUiAction.OpenApp(state.apps[window.first + row].packageName)
                else -> null
            }
        }
        if (selected.kind == ProjectedAppKind.NAVIGATION) {
            return navActionForTouch(xf, yf, metrics, state, selected)
        }
        if (selected.kind != ProjectedAppKind.MEDIA) {
            if (yf < metrics.tabTop || yf > metrics.tabBottom) return null
            return CarUiAction.BackToApps
        }
        if (state.showLibrary && yf < metrics.tabTop) {
            if (yf < metrics.libraryTop) {
                // The library header's right side toggles shuffle.
                val rightHalf = xf > metrics.left + metrics.usableWidth / 2f
                return if (yf >= metrics.contentTop && rightHalf) CarUiAction.ToggleShuffle else null
            }
            if (xf < metrics.left || xf > metrics.right) return null
            val row = ((yf - metrics.libraryTop) / metrics.libraryRowHeight).toInt()
            val window = listWindow(selected.items.size, metrics.libraryRows, state.listPage)
            return when {
                window.more && row == metrics.libraryRows - 1 -> CarUiAction.NextListPage
                row in 0 until window.count -> CarUiAction.Command(LightCarProtocol.CMD_PLAY_ITEM, window.first + row)
                else -> null
            }
        }
        if (yf < metrics.tabTop || yf > metrics.tabBottom) return null
        val zone = ((x.toFloat() - metrics.left) / metrics.tabWidth).toInt()
        return when (zone) {
            0 -> CarUiAction.BackToApps
            1 -> CarUiAction.Command(LightCarProtocol.CMD_PREVIOUS)
            2 -> CarUiAction.Command(LightCarProtocol.CMD_TOGGLE)
            3 -> CarUiAction.Command(LightCarProtocol.CMD_NEXT)
            4 -> CarUiAction.ToggleLibrary
            else -> null
        }
    }

    /**
     * Navigation app pages share the bottom bar:
     * - Map: BACK, SEARCH, START/STOP (toggle), RECENT
     * - Search: CANCEL, SPACE, SEARCH; letters, numbers, hyphen and delete on the key grid
     * - Results: any bottom tap returns to the keyboard; tapping a row selects it
     */
    private fun navActionForTouch(
        xf: Float,
        yf: Float,
        m: ProjectedMetrics,
        state: DriveUiState,
        selected: ProjectedApp,
    ): CarUiAction? {
        val inBar = yf >= m.tabTop && yf <= m.tabBottom && xf >= m.left && xf <= m.right
        val zoneWidth = m.usableWidth / 4f
        fun zone4(): Int = ((xf - m.left) / zoneWidth).toInt().coerceIn(0, 3)
        return when (state.navPage) {
            NavPage.Map -> {
                if (!inBar) {
                    if (MapZoomControls.hitLocate(xf, yf, m)) return CarUiAction.NavLocate
                    return MapZoomControls.hit(xf, yf, m)?.let { CarUiAction.NavMapZoom(it) }
                }
                when (zone4()) {
                    0 -> CarUiAction.BackToApps
                    1 -> CarUiAction.NavOpenSearch
                    2 -> CarUiAction.Command(LightCarProtocol.CMD_TOGGLE)
                    else -> CarUiAction.Command(LightCarProtocol.CMD_NEXT)
                }
            }

            NavPage.Search -> {
                if (inBar) {
                    val zoneWidth3 = m.usableWidth / 3f
                    when (((xf - m.left) / zoneWidth3).toInt().coerceIn(0, 2)) {
                        0 -> CarUiAction.NavSearchCancel
                        1 -> CarUiAction.NavTypeKey(' ')
                        else -> CarUiAction.NavSubmitSearch
                    }
                } else {
                    when (val key = NavLayout.keyAt(xf, yf, m)) {
                        is NavKey.Glyph -> CarUiAction.NavTypeKey(key.char)
                        NavKey.Delete -> CarUiAction.NavBackspace
                        null -> null
                    }
                }
            }

            NavPage.Results -> {
                if (inBar) {
                    CarUiAction.NavResultsEdit
                } else {
                    NavLayout.resultIndexAt(xf, yf, m, selected.items.size)
                        ?.let { CarUiAction.NavSelectResult(it) }
                }
            }
        }
    }

    /** Built-in phone Drive screen touch zones, relative to a full frame. */
    fun appForTouch(x: Int, y: Int, width: Int, height: Int): DriveApp? {
        if (width <= 0 || height <= 0) return null
        return appForNormalized(x.toFloat() / width, y.toFloat() / height)
    }

    /** Built-in phone Drive screen touch zones mapped inside a video content rectangle. */
    fun appForTouch(x: Int, y: Int, layout: ProjectionLayout): DriveApp? {
        if (layout.width <= 0 || layout.height <= 0) return null
        val fx = (x - layout.contentLeft).toFloat() / layout.contentWidth
        val fy = (y - layout.contentTop).toFloat() / layout.contentHeight
        if (fx < 0f || fx > 1f || fy < 0f || fy > 1f) return null
        return appForNormalized(fx, fy)
    }

    private fun appForNormalized(fx: Float, fy: Float): DriveApp? = when {
        // Bottom tab bar: four equal cards, matching CarCanvasRenderer.
        fy >= 0.78f -> when {
            fx < 0.25f -> DriveApp.Home
            fx < 0.50f -> DriveApp.Navigation
            fx < 0.75f -> DriveApp.Media
            else -> DriveApp.Phone
        }
        // Header/title area goes back to Home.
        fy < 0.25f -> DriveApp.Home
        // Main body: three wide zones.
        fx < 0.34f -> DriveApp.Navigation
        fx < 0.67f -> DriveApp.Media
        else -> DriveApp.Phone
    }

    fun appForButton(scanCode: Int?, pressed: Boolean, current: DriveApp): DriveApp? {
        if (!pressed) return null
        return when (scanCode) {
            0x03, 0x04 -> DriveApp.Home
            0x13, 0x15 -> current.next(-1)
            0x14, 0x16 -> current.next(1)
            else -> null
        }
    }
}
