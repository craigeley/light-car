package dev.jbrio.lightcar

import dev.jbrio.lightcar.video.speedFactorFor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DriveUiTest {

    @Test
    fun `apps cycle in both directions`() {
        assertEquals(DriveApp.Navigation, DriveApp.Home.next(1))
        assertEquals(DriveApp.Phone, DriveApp.Home.next(-1))
        assertEquals(DriveApp.Home, DriveApp.Phone.next(1))
    }

    @Test
    fun `each card has body copy and a footer`() {
        DriveApp.entries.forEach { app ->
            val state = DriveUiState(app = app)
            assertTrue(state.bodyLines().isNotEmpty(), "$app has no body")
            assertTrue(state.footerHint().isNotEmpty(), "$app has no footer")
        }
        assertNotEquals(
            DriveUiState(app = DriveApp.Home).bodyLines(),
            DriveUiState(app = DriveApp.Media).bodyLines(),
        )
    }

    @Test
    fun `defaults are disconnected and quiet`() {
        val state = DriveUiState()
        assertEquals("Disconnected", state.connection)
        assertEquals(false, state.mediaPlaying)
        assertEquals(DriveApp.Home, state.app)
    }

    @Test
    fun `touch zones map to cards`() {
        // 1080x600 head unit
        assertEquals(DriveApp.Home, DriveInput.appForTouch(500, 60, 1080, 600))
        assertEquals(DriveApp.Navigation, DriveInput.appForTouch(100, 300, 1080, 600))
        assertEquals(DriveApp.Media, DriveInput.appForTouch(540, 300, 1080, 600))
        assertEquals(DriveApp.Phone, DriveInput.appForTouch(1000, 300, 1080, 600))
        // The bottom tab bar has four equal zones.
        assertEquals(DriveApp.Home, DriveInput.appForTouch(100, 540, 1080, 600))
        assertEquals(DriveApp.Navigation, DriveInput.appForTouch(350, 540, 1080, 600))
        assertEquals(DriveApp.Media, DriveInput.appForTouch(620, 540, 1080, 600))
        assertEquals(DriveApp.Phone, DriveInput.appForTouch(900, 540, 1080, 600))
        assertEquals(null, DriveInput.appForTouch(10, 10, 0, 0))
    }

    @Test
    fun `touch zones follow the projection content rectangle`() {
        val layout = dev.jbrio.lightcar.car.ProjectionLayout(
            width = 1280, height = 720,
            marginLeft = 100, marginTop = 20, marginRight = 100, marginBottom = 20,
            insetLeft = 0, insetTop = 40, insetRight = 0, insetBottom = 0,
        )
        // Outside the content area: ignored.
        assertEquals(null, DriveInput.appForTouch(50, 300, layout))
        // Start of the first bottom tab inside the content area.
        assertEquals(DriveApp.Home, DriveInput.appForTouch(130, 660, layout))
        assertEquals(DriveApp.Navigation, DriveInput.appForTouch(430, 660, layout))
        assertEquals(DriveApp.Media, DriveInput.appForTouch(700, 660, layout))
        assertEquals(DriveApp.Phone, DriveInput.appForTouch(1050, 660, layout))
    }

    @Test
    fun `projected launcher rows open installed apps`() {
        val layout = dev.jbrio.lightcar.car.ProjectionLayout.full(1280, 720)
        val amp = ProjectedApp(
            packageName = "com.sublunar.amp",
            label = "Amp",
            kind = ProjectedAppKind.MEDIA,
            ready = true,
            status = "Playing",
            title = "Blue Monday",
            subtitle = "New Order",
            playing = true,
            hasQueue = true,
        )
        val state = DriveUiState(apps = listOf(amp))
        val metrics = projectionMetrics(layout)
        val firstCellX = (metrics.left + metrics.launcherCellWidth * 0.5f).toInt()
        val firstCellY = (metrics.launcherTop + metrics.launcherCellHeight * 0.5f).toInt()
        assertEquals(
            CarUiAction.OpenApp("com.sublunar.amp"),
            DriveInput.actionForTouch(firstCellX, firstCellY, layout, state),
        )
        // The header is not a tile.
        assertEquals(null, DriveInput.actionForTouch(firstCellX, 120, layout, state))
    }

    @Test
    fun `projected media app transport bar sends commands`() {
        val layout = dev.jbrio.lightcar.car.ProjectionLayout.full(1280, 720)
        val amp = ProjectedApp(
            packageName = "com.sublunar.amp",
            label = "Amp",
            kind = ProjectedAppKind.MEDIA,
            ready = true,
            status = "Playing",
            title = "Blue Monday",
            playing = true,
            hasQueue = true,
        )
        val state = DriveUiState(apps = listOf(amp), selectedApp = amp.packageName)
        val metrics = projectionMetrics(layout)
        val y = ((metrics.tabTop + metrics.tabBottom) / 2f).toInt()
        fun zoneX(index: Int) = (metrics.left + metrics.tabWidth * (index + 0.5f)).toInt()
        assertEquals(CarUiAction.BackToApps, DriveInput.actionForTouch(zoneX(0), y, layout, state))
        assertEquals(
            CarUiAction.Command(com.thelightphone.sdk.car.LightCarProtocol.CMD_PREVIOUS),
            DriveInput.actionForTouch(zoneX(1), y, layout, state),
        )
        assertEquals(
            CarUiAction.Command(com.thelightphone.sdk.car.LightCarProtocol.CMD_TOGGLE),
            DriveInput.actionForTouch(zoneX(2), y, layout, state),
        )
        assertEquals(
            CarUiAction.Command(com.thelightphone.sdk.car.LightCarProtocol.CMD_NEXT),
            DriveInput.actionForTouch(zoneX(3), y, layout, state),
        )
        // Above the controls, the transport bar does nothing.
        assertEquals(null, DriveInput.actionForTouch(zoneX(2), 200, layout, state))
    }

    @Test
    fun `projected other app back bar returns to launcher`() {
        val layout = dev.jbrio.lightcar.car.ProjectionLayout.full(1280, 720)
        val other = ProjectedApp(
            packageName = "org.example.notes",
            label = "Notes",
            kind = ProjectedAppKind.OTHER,
            ready = true,
            status = "Ready",
        )
        val state = DriveUiState(apps = listOf(other), selectedApp = other.packageName)
        val metrics = projectionMetrics(layout)
        val y = ((metrics.tabTop + metrics.tabBottom) / 2f).toInt()
        assertEquals(CarUiAction.BackToApps, DriveInput.actionForTouch(1000, y, layout, state))
        assertEquals(null, DriveInput.actionForTouch(1000, 200, layout, state))
    }

    @Test
    fun `projected navigation map bar sends back search toggle and next`() {
        val layout = dev.jbrio.lightcar.car.ProjectionLayout.full(1280, 720)
        val nav = ProjectedApp(
            packageName = "dev.jbrio.lightmaps",
            label = "Maps",
            kind = ProjectedAppKind.NAVIGATION,
            ready = true,
            status = "Navigating",
            title = "Turn right onto Market St",
            subtitle = "in 200 m",
            album = "12 mins / 3.5 km",
            playing = true,
        )
        val state = DriveUiState(apps = listOf(nav), selectedApp = nav.packageName)
        val metrics = projectionMetrics(layout)
        val y = ((metrics.tabTop + metrics.tabBottom) / 2f).toInt()
        val zone = metrics.usableWidth / 4f
        fun zoneX(index: Int) = (metrics.left + zone * (index + 0.5f)).toInt()
        assertEquals(CarUiAction.BackToApps, DriveInput.actionForTouch(zoneX(0), y, layout, state))
        assertEquals(CarUiAction.NavOpenSearch, DriveInput.actionForTouch(zoneX(1), y, layout, state))
        assertEquals(
            CarUiAction.Command(com.thelightphone.sdk.car.LightCarProtocol.CMD_TOGGLE),
            DriveInput.actionForTouch(zoneX(2), y, layout, state),
        )
        assertEquals(
            CarUiAction.Command(com.thelightphone.sdk.car.LightCarProtocol.CMD_NEXT),
            DriveInput.actionForTouch(zoneX(3), y, layout, state),
        )
        // Above the bar, and outside the content rectangle, navigation ignores taps.
        assertEquals(null, DriveInput.actionForTouch(zoneX(1), 200, layout, state))
        assertEquals(null, DriveInput.actionForTouch(1279, y, layout, state))
        // Stop label follows the active-route flag; guidance text feeds the projected page.
        assertEquals("STOP", nav.navigationActionLabel)
        assertEquals("START", nav.copy(playing = false).navigationActionLabel)
        assertEquals(listOf("in 200 m", "12 mins / 3.5 km"), nav.metaLines)
        assertEquals("Navigating", nav.statusLine)
    }

    @Test
    fun `projected map controls stack vertically above the attribution`() {
        val layout = dev.jbrio.lightcar.car.ProjectionLayout.full(1280, 720)
        val nav = ProjectedApp(
            packageName = "dev.jbrio.lightmaps",
            label = "Maps",
            kind = ProjectedAppKind.NAVIGATION,
            ready = true,
            mapImage = byteArrayOf(1),
            mapRevision = 1,
        )
        val state = DriveUiState(apps = listOf(nav), selectedApp = nav.packageName)
        val m = projectionMetrics(layout)
        val box = MapZoomControls.container(m)
        val locate = MapZoomControls.locate(m)
        val zoomIn = MapZoomControls.button(MapZoom.In, m)
        val out = MapZoomControls.button(MapZoom.Out, m)
        // One left-aligned pill: locate, then zoom in, then zoom out.
        assertEquals(box.top, locate.top, 0.01f)
        assertEquals(box.bottom, out.bottom, 0.01f)
        assertEquals(locate.left, zoomIn.left, 0.01f)
        assertEquals(zoomIn.left, out.left, 0.01f)
        assertEquals(locate.bottom, zoomIn.top, 0.01f)
        assertEquals(zoomIn.bottom, out.top, 0.01f)
        assertTrue(out.right < (m.left + m.right) / 2f)
        assertTrue(out.bottom <= MapZoomControls.attributionTop(m))
        assertEquals(CarUiAction.NavLocate, DriveInput.actionForTouch(locate.centerX.toInt(), locate.centerY.toInt(), layout, state))
        assertEquals(
            CarUiAction.NavMapZoom(MapZoom.In),
            DriveInput.actionForTouch(zoomIn.centerX.toInt(), zoomIn.centerY.toInt(), layout, state),
        )
        assertEquals(
            CarUiAction.NavMapZoom(MapZoom.Out),
            DriveInput.actionForTouch(out.centerX.toInt(), out.centerY.toInt(), layout, state),
        )
        // Empty map space and the attribution band are not buttons.
        assertEquals(
            null,
            DriveInput.actionForTouch((zoomIn.right + m.unit * 0.08f).toInt(), zoomIn.centerY.toInt(), layout, state),
        )
        assertEquals(
            null,
            DriveInput.actionForTouch(locate.centerX.toInt(), (MapZoomControls.attributionTop(m) + m.unit * 0.02f).toInt(), layout, state),
        )
        assertTrue(MapZoom.In.factor > 1f)
        assertTrue(MapZoom.Out.factor < 1f)
        // Before a map frame arrives the controls are hidden and ignore taps,
        // while the bottom bar keeps working.
        val waiting = DriveUiState(
            apps = listOf(nav.copy(mapImage = null, mapRevision = 0)),
            selectedApp = nav.packageName,
        )
        assertEquals(null, DriveInput.actionForTouch(locate.centerX.toInt(), locate.centerY.toInt(), layout, waiting))
        val barY = ((m.tabTop + m.tabBottom) / 2f).toInt()
        val searchX = (m.left + m.usableWidth * 0.375f).toInt()
        assertEquals(CarUiAction.NavOpenSearch, DriveInput.actionForTouch(searchX, barY, layout, waiting))
    }

    @Test
    fun `projected speed pill prefers app units over locale`() {
        assertEquals(2.23694f, speedFactorFor("mi", "IN"), 0.001f)
        assertEquals(3.6f, speedFactorFor("km", "US"), 0.001f)
        assertEquals(3.6f, speedFactorFor("", "IN"), 0.001f)
        assertEquals(2.23694f, speedFactorFor("", "US"), 0.001f)
    }

    @Test
    fun `projected address keyboard is a QWERTY layout with a number row`() {
        assertEquals(
            listOf("1234567890", "QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM"),
            NavLayout.KEY_ROWS,
        )
    }

    @Test
    fun `projected address keyboard sends characters and bar commands`() {
        val layout = dev.jbrio.lightcar.car.ProjectionLayout.full(1280, 720)
        val nav = ProjectedApp("dev.jbrio.lightmaps", "Maps", ProjectedAppKind.NAVIGATION, ready = true)
        val state = DriveUiState(
            apps = listOf(nav),
            selectedApp = nav.packageName,
            navPage = NavPage.Search,
            navQuery = "12 ",
        )
        val m = projectionMetrics(layout)
        fun cellCenter(row: Int, index: Int): Pair<Int, Int> {
            val cell = NavLayout.ROWS[row][index]
            val x = NavLayout.cellLeft(m, cell) + NavLayout.cellWidth(m, cell) * 0.5f
            val y = NavLayout.keyboardTop(m) + NavLayout.keyRowHeight(m) * (row + 0.5f)
            return x.toInt() to y.toInt()
        }
        // Every key on all four rows hits its own cell, including the hyphen
        // and delete keys flanking the bottom letter row.
        NavLayout.ROWS.forEachIndexed { row, cells ->
            cells.forEachIndexed { index, cell ->
                val (kx, ky) = cellCenter(row, index)
                val expected = when (val key = cell.key) {
                    is NavKey.Glyph -> CarUiAction.NavTypeKey(key.char)
                    NavKey.Delete -> CarUiAction.NavBackspace
                }
                assertEquals(
                    expected,
                    DriveInput.actionForTouch(kx, ky, layout, state),
                    "row $row index $index",
                )
            }
        }
        val keyW = NavLayout.keyWidth(m)
        // Full number/QWERTY rows, the home row half a key in and the bottom
        // row full width with hyphen and delete on its edges.
        val row0 = NavLayout.ROWS[0]
        val row2 = NavLayout.ROWS[2]
        val row3 = NavLayout.ROWS[3]
        assertEquals(m.left, NavLayout.cellLeft(m, row0.first()), 0.01f)
        assertEquals(m.left + keyW * 0.5f, NavLayout.cellLeft(m, row2.first()), 0.01f)
        assertEquals(m.left, NavLayout.cellLeft(m, row3.first()), 0.01f)
        assertEquals(m.right, NavLayout.cellLeft(m, row3.last()) + NavLayout.cellWidth(m, row3.last()), 0.01f)
        // Dead space beside the home row is not a neighbouring key.
        val homeRowY = (NavLayout.keyboardTop(m) + NavLayout.keyRowHeight(m) * 2.5f).toInt()
        assertEquals(null, DriveInput.actionForTouch((m.left + keyW * 0.25f).toInt(), homeRowY, layout, state))
        assertEquals(null, DriveInput.actionForTouch((m.right - keyW * 0.25f).toInt(), homeRowY, layout, state))
        // Above and below the keyboard: nothing.
        assertEquals(null, DriveInput.actionForTouch(cellCenter(0, 0).first, (NavLayout.keyboardTop(m) - 4).toInt(), layout, state))
        assertEquals(null, DriveInput.actionForTouch(cellCenter(0, 0).first, (m.tabTop - 4).toInt(), layout, state))
        val y = ((m.tabTop + m.tabBottom) / 2f).toInt()
        val zone = m.usableWidth / 3f
        fun zoneX(index: Int) = (m.left + zone * (index + 0.5f)).toInt()
        assertEquals(CarUiAction.NavSearchCancel, DriveInput.actionForTouch(zoneX(0), y, layout, state))
        assertEquals(CarUiAction.NavTypeKey(' '), DriveInput.actionForTouch(zoneX(1), y, layout, state))
        assertEquals(CarUiAction.NavSubmitSearch, DriveInput.actionForTouch(zoneX(2), y, layout, state))
    }

    @Test
    fun `projected search results select a row and bottom bar returns to keyboard`() {
        val layout = dev.jbrio.lightcar.car.ProjectionLayout.full(1280, 720)
        val nav = ProjectedApp(
            packageName = "dev.jbrio.lightmaps",
            label = "Maps",
            kind = ProjectedAppKind.NAVIGATION,
            ready = true,
            items = listOf(
                ProjectedItem("a", "Ferry Building", "Market hall"),
                ProjectedItem("b", "Market Street", "Street"),
                ProjectedItem("c", "Ferry Plaza", "Market"),
            ),
        )
        val state = DriveUiState(apps = listOf(nav), selectedApp = nav.packageName, navPage = NavPage.Results)
        val m = projectionMetrics(layout)
        val rows = NavLayout.resultRows(m)
        assertTrue(rows >= 3)
        for (index in 0 until 3) {
            val x = (m.left + m.usableWidth * 0.3f).toInt()
            val y = (NavLayout.resultsTop(m) + NavLayout.resultRowHeight(m) * (index + 0.5f)).toInt()
            assertEquals(CarUiAction.NavSelectResult(index), DriveInput.actionForTouch(x, y, layout, state))
        }
        // A row below the three results selects nothing.
        val emptyY = (NavLayout.resultsTop(m) + NavLayout.resultRowHeight(m) * 3.5f).toInt()
        assertEquals(null, DriveInput.actionForTouch((m.left + 10f).toInt(), emptyY, layout, state))
        // Any bottom-bar tap goes back to the keyboard.
        val barY = ((m.tabTop + m.tabBottom) / 2f).toInt()
        assertEquals(CarUiAction.NavResultsEdit, DriveInput.actionForTouch((m.left + 10f).toInt(), barY, layout, state))
    }

    @Test
    fun `navigation app launcher detail includes guidance without repeating the label`() {
        val idle = ProjectedApp(
            packageName = "dev.jbrio.lightmaps",
            label = "Maps",
            kind = ProjectedAppKind.NAVIGATION,
            ready = true,
            status = "Ready offline",
            title = "MAPS",
        )
        assertEquals("Ready offline", idle.launcherDetail)
        val navigating = idle.copy(
            status = "Navigating",
            title = "Turn right onto Market St",
            playing = true,
        )
        assertEquals("Navigating: Turn right onto Market St", navigating.launcherDetail)
        val starting = idle.copy(ready = false, status = "Starting maps…")
        assertEquals("Starting maps…", starting.launcherDetail)
    }

    @Test
    fun `app details summarise playback for the launcher`() {
        val paused = ProjectedApp(
            packageName = "com.sublunar.amp",
            label = "Amp",
            kind = ProjectedAppKind.MEDIA,
            ready = true,
            status = "Paused",
            title = "Blue Monday",
            subtitle = "New Order",
            album = "Power, Corruption & Lies",
            hasQueue = true,
        )
        assertEquals("Paused on Blue Monday", paused.launcherDetail)
        assertEquals(listOf("New Order", "Power, Corruption & Lies"), paused.metaLines)
        assertEquals(
            "Nothing playing",
            ProjectedApp("p", "Empty", ProjectedAppKind.MEDIA, ready = true, status = "Nothing playing").launcherDetail,
        )
    }

    @Test
    fun `an app that is still starting says so instead of nothing playing`() {
        val starting = ProjectedApp("p", "CompactCast", ProjectedAppKind.MEDIA)
        assertEquals("Starting...", starting.statusLine)
        assertEquals("Starting...", starting.launcherDetail)
        assertEquals("Starting...", starting.copy(status = "").statusLine)
    }

    @Test
    fun `meta lines trim away blanks and duplicates`() {
        val app = ProjectedApp("p", "Tool", subtitle = "  Artist  ", album = " ")
        assertEquals(listOf("Artist"), app.metaLines)
        assertEquals(emptyList(), app.copy(subtitle = " ", album = "").metaLines)
        assertEquals(listOf("Same"), app.copy(subtitle = "Same", album = " Same ").metaLines)
    }

    @Test
    fun `steering wheel keys map to cards`() {
        assertEquals(DriveApp.Home, DriveInput.appForButton(0x03, true, DriveApp.Phone))
        assertEquals(DriveApp.Navigation, DriveInput.appForButton(0x14, true, DriveApp.Home))
        assertEquals(DriveApp.Phone, DriveInput.appForButton(0x13, true, DriveApp.Home))
        assertEquals(null, DriveInput.appForButton(0x14, false, DriveApp.Home))
    }

    @Test
    fun `paged lists reach every item`() {
        val seen = (0 until 4).flatMap { page ->
            val window = listWindow(total = 10, rows = 4, page = page)
            (window.first until window.first + window.count).toList()
        }
        assertEquals((0 until 10).toList(), seen)
        assertEquals(ListWindow(first = 0, count = 4, more = false), listWindow(total = 4, rows = 4, page = 3))
    }

    @Test
    fun `long launcher grid uses a MORE tile and five per row`() {
        val layout = dev.jbrio.lightcar.car.ProjectionLayout.full(1280, 720)
        val apps = (0 until 12).map { ProjectedApp(packageName = "app.$it", label = "App $it") }
        val m = projectionMetrics(layout)
        assertEquals(5, m.launcherColumns)
        fun centerX(slot: Int) = (m.left + (slot % m.launcherColumns + 0.5f) * m.launcherCellWidth).toInt()
        fun centerY(slot: Int) = (m.launcherTop + (slot / m.launcherColumns + 0.5f) * m.launcherCellHeight).toInt()
        val state = DriveUiState(apps = apps)
        assertEquals(CarUiAction.OpenApp("app.0"), DriveInput.actionForTouch(centerX(0), centerY(0), layout, state))
        assertEquals(CarUiAction.OpenApp("app.4"), DriveInput.actionForTouch(centerX(4), centerY(4), layout, state))
        // Slot 5 starts the second row.
        assertEquals(CarUiAction.OpenApp("app.5"), DriveInput.actionForTouch(centerX(5), centerY(5), layout, state))
        // With overflow, the last slot is the MORE tile.
        val moreSlot = m.launcherSlots - 1
        assertEquals(CarUiAction.NextListPage, DriveInput.actionForTouch(centerX(moreSlot), centerY(moreSlot), layout, state))
        assertEquals(CarUiAction.OpenApp("app.9"), DriveInput.actionForTouch(centerX(0), centerY(0), layout, state.copy(listPage = 1)))
        // On the last page MORE follows the remaining tools, and empty slots are not touch targets.
        val lastPage = state.copy(listPage = 1)
        assertEquals(CarUiAction.NextListPage, DriveInput.actionForTouch(centerX(3), centerY(3), layout, lastPage))
        assertEquals(null, DriveInput.actionForTouch(centerX(5), centerY(5), layout, lastPage))
    }

    @Test
    fun `library header right side toggles shuffle and rows play absolute items`() {
        val layout = dev.jbrio.lightcar.car.ProjectionLayout.full(1280, 720)
        val items = (0 until 12).map { ProjectedItem("id-$it", "Track $it") }
        val app = ProjectedApp(packageName = "dev.jbrio.amp", label = "Amp", kind = ProjectedAppKind.MEDIA, items = items)
        val state = DriveUiState(apps = listOf(app), selectedApp = app.packageName, showLibrary = true, listPage = 1)
        val m = projectionMetrics(layout)
        val headerY = ((m.contentTop + m.libraryTop) / 2f).toInt()
        assertEquals(
            CarUiAction.ToggleShuffle,
            DriveInput.actionForTouch((m.right - m.unit * 0.01f).toInt(), headerY, layout, state),
        )
        val firstRowY = (m.libraryTop + m.libraryRowHeight * 0.5f).toInt()
        val x = (m.left + 10f).toInt()
        assertEquals(
            CarUiAction.Command(com.thelightphone.sdk.car.LightCarProtocol.CMD_PLAY_ITEM, listWindow(12, m.libraryRows, 1).first),
            DriveInput.actionForTouch(x, firstRowY, layout, state),
        )
    }

    @Test
    fun `projected map locate button sits above zoom out and triggers locate`() {
        val layout = dev.jbrio.lightcar.car.ProjectionLayout.full(1280, 720)
        val nav = ProjectedApp(
            packageName = "dev.jbrio.lightmaps",
            label = "Maps",
            kind = ProjectedAppKind.NAVIGATION,
            ready = true,
            mapImage = byteArrayOf(1),
            mapRevision = 1,
        )
        val state = DriveUiState(apps = listOf(nav), selectedApp = nav.packageName)
        val m = projectionMetrics(layout)
        val locate = MapZoomControls.locate(m)
        val out = MapZoomControls.button(MapZoom.Out, m)
        assertTrue(locate.bottom < out.top)
        assertEquals(out.left, locate.left, 0.01f)
        assertEquals(
            CarUiAction.NavLocate,
            DriveInput.actionForTouch(locate.centerX.toInt(), locate.centerY.toInt(), layout, state),
        )
    }
}
