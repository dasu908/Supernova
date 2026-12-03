package com.supernova.launcher

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Point
import android.view.accessibility.AccessibilityNodeInfo
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.supernova.launcher.data.AccessibleMoves
import com.supernova.launcher.data.ContainerType
import com.supernova.launcher.data.ItemType
import com.supernova.launcher.data.LauncherItem
import com.supernova.launcher.data.LauncherModel
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.data.Pref
import com.supernova.launcher.data.WorkspaceGeometry
import com.supernova.launcher.data.supernovaStore
import com.supernova.launcher.ui.dp
import com.supernova.launcher.widget.SupernovaWidgetHost
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeNotNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

// The edits a user makes to the home screen, made for real on a device: an
// icon dragged to a free cell, an icon moved by its screen reader action,
// and a backup restored over a changed layout.
//
// Unlike SmokeTest these change the layout and the settings. Each test
// starts by remembering the store that holds both, key for key, and ends by
// putting exactly that back, along with the automatic backups folder,
// whether it passed or not: the phone is left as it was found. Run them the
// way SmokeTest's header says, never with connectedDebugAndroidTest.
@RunWith(AndroidJUnit4::class)
class LayoutEditTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext
    private val appId = context.packageName
    private val graph = context.appGraph

    private lateinit var backup: String
    private lateinit var storeBefore: Preferences
    private lateinit var modelBefore: LauncherModel
    private lateinit var prefsBefore: LauncherPrefs
    private val autoBackups = File(context.filesDir, "auto_backups")
    private val autoBackupsKept = File(context.cacheDir, "layout-edit-test-auto-backups")

    @Before
    fun rememberTheLayout() {
        runBlocking {
            storeBefore = context.supernovaStore.data.first()
            prefsBefore = graph.preferences.snapshot()
            modelBefore = graph.repository.modelFlow.first()
            backup = graph.repository.exportBackup(prefsBefore)
        }
        autoBackupsKept.deleteRecursively()
        if (autoBackups.exists()) autoBackups.copyRecursively(autoBackupsKept, overwrite = true)

        // By class: this build needn't be the default home app.
        context.startActivity(
            Intent(context, LauncherActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        assertTrue("the home screen didn't draw", shows("workspacePager"))
        // The page is there before its icons are: a fresh process binds
        // them once they have been rendered.
        modelBefore.items.firstOrNull { it.container == ContainerType.WORKSPACE && it.label.isNotBlank() }
            ?.let { device.wait(Until.hasObject(By.desc(it.label)), WAIT_MS) }
        device.waitForIdle()
        // Started while already in front, the launcher takes this as the
        // home button pressed again, which may be set to open the drawer.
        if (device.hasObject(By.res(appId, "drawerSheet"))) {
            device.pressBack()
            device.wait(Until.gone(By.res(appId, "drawerSheet")), WAIT_MS)
        }
    }

    // The store as it was, key for key: not a backup import, which would
    // leave every setting stored where before only the changed ones were.
    @After
    fun putTheLayoutBack() {
        runBlocking {
            context.supernovaStore.edit { store ->
                store.clear()
                store += storeBefore
            }
            assertEquals("the layout wasn't restored", modelBefore, graph.repository.modelFlow.first())
            assertEquals("the settings weren't restored", prefsBefore, graph.preferences.snapshot())
        }
        autoBackups.deleteRecursively()
        if (autoBackupsKept.exists()) autoBackupsKept.copyRecursively(autoBackups, overwrite = true)
        autoBackupsKept.deleteRecursively()
    }

    @Test
    fun anIconDragsToAFreeCell() {
        assumeFalse("the desktop is locked", prefsBefore.desktopLocked)
        val cols = prefsBefore.gridCols
        val rows = prefsBefore.gridRows
        val page = modelBefore.defaultPage
        val icon = iconsOnPage(page).firstOrNull()
        val free = WorkspaceGeometry.findFreeCell(modelBefore, page, 1, 1, cols, rows)
        assumeNotNull("no icon to drag on the main page", icon)
        assumeNotNull("no free cell on the main page", free)
        val view = device.findObject(By.desc(icon!!.label))

        // The grid as the page lays it out, checked against where the icon
        // itself sits before anything is dragged by it.
        val pager = device.findObject(By.res(appId, "workspacePager")).visibleBounds
        val density = context.resources.displayMetrics.density
        val padH = (prefsBefore.desktopPaddingH * density).toInt()
        val padV = (prefsBefore.desktopPaddingV * density).toInt()
        val cellW = (pager.width() - padH * 2) / cols.toFloat()
        val cellH = (pager.height() - padV * 2) / rows.toFloat()
        fun onScreen(cellX: Float, cellY: Float) =
            Point((pager.left + padH + cellX * cellW).toInt(), (pager.top + padV + cellY * cellH).toInt())
        val expected = cellOf(icon).let { (cellX, cellY) -> onScreen(cellX + HALF, cellY + HALF) }
        val actual = view.visibleCenter
        assumeTrue(
            "the page's cells aren't where this test works them out to be",
            abs(actual.x - expected.x) < cellW / 2 && abs(actual.y - expected.y) < cellH / 2
        )

        view.drag(onScreen(free!!.first + HALF, free.second + HALF), DRAG_SPEED)

        val moved = awaitItem(icon.id) { it.page == page && sitsOn(it, free.first, free.second) }
        assertNotNull("the icon didn't land on the free cell ${free.first},${free.second}", moved)
        assertEquals(ContainerType.WORKSPACE, moved!!.container)
    }

    @Test
    fun aScreenReaderActionMovesAnIcon() {
        assumeFalse("the desktop is locked", prefsBefore.desktopLocked)
        val grid = AccessibleMoves.Grid(
            prefsBefore.gridCols,
            prefsBefore.gridRows,
            if (prefsBefore.dockEnabled) prefsBefore.dockCount * prefsBefore.dockPages else 0
        )
        val page = modelBefore.defaultPage
        // An icon with a free cell beside it, and the move that takes it there.
        val steps = listOf(
            AccessibleMoves.Move.RIGHT to R.string.a11y_move_right,
            AccessibleMoves.Move.LEFT to R.string.a11y_move_left,
            AccessibleMoves.Move.DOWN to R.string.a11y_move_down,
            AccessibleMoves.Move.UP to R.string.a11y_move_up
        )
        val choice = iconsOnPage(page).firstNotNullOfOrNull { icon ->
            steps.firstNotNullOfOrNull { (move, label) ->
                val target = AccessibleMoves.target(modelBefore, icon, move, grid, page)
                (target as? AccessibleMoves.Target.Cell)
                    ?.takeIf { move in AccessibleMoves.offered(modelBefore, icon, grid) }
                    ?.let { Triple(icon, label, it) }
            }
        }
        assumeNotNull("no icon on the main page has a free cell beside it", choice)
        val (icon, label, target) = choice!!

        // The way a screen reader reaches it: the icon's node, and the
        // action it lists by its label.
        val node = findNode(instrumentation.uiAutomation.rootInActiveWindow) { it.contentDescription == icon.label }
        assertNotNull("the icon has no accessibility node", node)
        val action = node!!.actionList.firstOrNull { it.label == context.getString(label) }
        assertNotNull("the icon doesn't offer \"${context.getString(label)}\"", action)
        assertTrue("the action wasn't taken", node.performAction(action!!.id))

        val moved = awaitItem(icon.id) { sitsOn(it, target.cellX, target.cellY) }
        assertNotNull("the icon didn't move to ${target.cellX},${target.cellY}", moved)
    }

    @Test
    fun aBackupRestoresTheLayoutAndSettingsItWasTakenFrom() = runBlocking {
        // A change to each half of what a backup holds.
        graph.repository.setAppOverride(PROBE_APP) { it.copy(customLabel = "layout edit test") }
        graph.preferences.set(Pref.dockLabels, !prefsBefore.dockLabels)
        assertNotEquals(modelBefore, graph.repository.modelFlow.first())
        assertNotEquals(prefsBefore, graph.preferences.snapshot())

        // Restored the way Settings restores one: apps that are gone and
        // widgets no longer bound are judged for real.
        val manager = AppWidgetManager.getInstance(context)
        val hostIds = SupernovaWidgetHost(context.applicationContext, SupernovaWidgetHost.HOST_ID).appWidgetIds.toSet()
        val result = graph.repository.importBackup(
            backup,
            graph.preferences.snapshot(),
            isInstalled = { pkg, serial -> graph.catalog.isInstalled(pkg, serial) },
            widgetBound = { id, provider ->
                id in hostIds && provider != null &&
                    manager.getAppWidgetInfo(id)?.provider?.flattenToString() == provider
            }
        )

        val restored = graph.repository.modelFlow.first()
        assertEquals(prefsBefore, graph.preferences.snapshot())
        assertEquals(null, restored.appOverrides[PROBE_APP])
        assertEquals(restored.items.size, result.restored)
        // With no app gone and no widget unbound since, which is the usual
        // case for a phone's own layout, it comes back whole.
        if (result.droppedMissingApps == 0 && result.widgetsNeedingRebind == 0) assertEquals(modelBefore, restored)
    }

    @Test
    fun drawerFolderAppsKeepADraggedOrderAndCanSortAlphabetically() =
        checkDrawerFolderReorder(com.supernova.launcher.ui.FolderScroll.HORIZONTAL)

    @Test
    fun verticallyScrollingDrawerFolderCanReorderAndSortAlphabetically() =
        checkDrawerFolderReorder(com.supernova.launcher.ui.FolderScroll.VERTICAL)

    private fun checkDrawerFolderReorder(scroll: com.supernova.launcher.ui.FolderScroll) {
        val group = prepareDrawerReorder(scroll)
        openTestDrawer()
        val folder = By.desc(context.getString(R.string.folder_desc, group.name))
        assertTrue(device.wait(Until.hasObject(folder), WAIT_MS))
        device.findObject(folder).findObject(By.res(appId, "appIcon")).click()
        assertTrue(shows("folderGrid"))
        val icons = device.findObject(By.res(appId, "folderGrid")).findObjects(By.res(appId, "icon"))
        assertTrue("not enough folder icons", icons.size >= 4)
        dragBetween(icons.first().visibleCenter, icons[3].visibleCenter)
        val scope = group.id
        val saved = awaitDrawerOrder(scope)
        assertNotNull("folder drag did not save an order", saved)
        assertEquals(group.members, saved!!.toSet())
        device.pressBack()
        assertTrue(device.wait(Until.hasObject(folder), WAIT_MS))
        device.findObject(folder).findObject(By.res(appId, "appIcon")).click()
        assertTrue(shows("folderGrid"))
        assertEquals(saved, awaitDrawerOrder(scope))
        device.findObject(By.res(appId, "folderEditButton")).click()
        val sort = By.text(context.getString(R.string.sort_alpha_action))
        assertTrue(device.wait(Until.hasObject(sort), WAIT_MS))
        device.findObject(sort).click()
        assertEquals(emptyList<String>(), awaitDrawerOrder(scope, alphabetical = true))
        device.pressBack()
    }

    private fun prepareDrawerReorder(
        scroll: com.supernova.launcher.ui.FolderScroll
    ): com.supernova.launcher.data.DrawerGroup {
        val apps = graph.catalog.listLaunchableApps().filterNot { it.privateSpace || it.work }.take(6)
        assertTrue(apps.size >= 4)
        val group = com.supernova.launcher.data.DrawerGroup(
            name = "Reorder test", id = "#reorder-test", keepInMain = true,
            type = com.supernova.launcher.data.DrawerGroupType.FOLDER,
            members = apps.map { "${it.userSerial}/${it.packageName}/${it.className}" }.toSet()
        )
        runBlocking {
            graph.preferences.writeAll(prefsBefore.copy(
                drawerGroups = setOf(group.encode()), drawerFolderOrders = "{}",
                drawerTabBar = com.supernova.launcher.ui.DrawerTabBar.NONE,
                drawerStyle = com.supernova.launcher.ui.DrawerStyle.VERTICAL_GRID,
                drawerColumns = 3, drawerRows = 0, drawerFrequentRow = false,
                folderColumns = 3, folderScroll = scroll,
                drawerAutoKeyboard = false, drawerFoldersFirst = true, drawerLabels = true,
                smartFolders = false, hiddenApps = emptySet(), desktopLocked = false,
                gestureBindings = emptySet(), disableAnimations = true
            ))
        }
        device.waitForIdle()
        return group
    }

    private fun openTestDrawer() {
        context.startActivity(
            Intent(context, LauncherActivity::class.java)
                .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        if (device.wait(Until.hasObject(By.res(appId, "drawerRecycler")), 1_000L)) return
        assertTrue("launcher not visible: ${device.currentPackageName}", shows("workspacePager"))
        device.waitForIdle()
        device.swipe(device.displayWidth / 2, device.displayHeight * 2 / 3,
            device.displayWidth / 2, device.displayHeight / 5, 90)
        assertTrue(shows("drawerRecycler"))
        device.waitForIdle()
    }

    private fun dragBetween(from: Point, to: Point) {
        // Hold for the long-press menu, move past the drag threshold, and
        // pause over the destination before letting go.
        assertTrue(device.swipe(arrayOf(from, from, from, to, to), 100))
        device.waitForIdle()
    }

    private fun awaitDrawerOrder(scope: String, alphabetical: Boolean = false): List<String>? = runBlocking {
        repeat(POLLS) {
            val raw = graph.preferences.snapshot().drawerFolderOrders
            val order = com.supernova.launcher.data.DrawerFolderOrder.read(raw, scope)
            if (order != null && (order.isEmpty() == alphabetical)) return@runBlocking order
            delay(POLL_MS)
        }
        null
    }

    @Test
    fun bottomDrawerSearchKeepsSectionOrderAndAnchorsAboveTheField() =
        checkDrawerSearchPosition(com.supernova.launcher.ui.DrawerBarPlacement.BOTTOM)

    @Test
    fun bottomDrawerSearchWithOnlyAppsLeavesSpaceAbove() =
        checkDrawerSearchPosition(com.supernova.launcher.ui.DrawerBarPlacement.BOTTOM, appsOnly = true)

    @Test
    fun topDrawerSearchKeepsItsAppMatchBelowTheField() =
        checkDrawerSearchPosition(com.supernova.launcher.ui.DrawerBarPlacement.TOP)

    @Test
    fun bottomDrawerSearchStartsAtAppsWhenResultsOverflow() {
        val chrome = graph.catalog.listLaunchableApps().firstOrNull { it.packageName == "com.android.chrome" }
        val hasChromeActions = chrome != null && graph.catalog.appShortcuts(chrome.packageName, chrome.userSerial).isNotEmpty()
        val bar = com.supernova.launcher.ui.SearchBarConfig.decode(prefsBefore.searchBarConfig)
        runBlocking {
            graph.preferences.writeAll(prefsBefore.copy(
                searchBarConfig = bar.copy(drawer = bar.drawer.copy(
                    enabled = true, globalOnTap = false,
                    placement = com.supernova.launcher.ui.DrawerBarPlacement.BOTTOM.name
                )).encode(),
                drawerTabBar = com.supernova.launcher.ui.DrawerTabBar.NONE,
                drawerStyle = com.supernova.launcher.ui.DrawerStyle.VERTICAL_GRID,
                drawerAutoKeyboard = true, disableAnimations = true, hiddenApps = emptySet(),
                searchShortcuts = true, searchContacts = false, searchCards = false,
                searchFolders = false, searchCalculator = false, searchAppsOneRow = false,
                searchChips = "GOOGLE", searchWebProvider = com.supernova.launcher.search.WebProvider.GOOGLE
            ))
        }
        openTestDrawer()
        var results: androidx.recyclerview.widget.RecyclerView? = null
        instrumentation.runOnMainSync {
            val activity = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED)
                .filterIsInstance<LauncherActivity>().single()
            val list = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.drawerSearchResults)
            results = list
            // Guarantee overflow, including on tablets and with floating IMEs.
            list.layoutParams = list.layoutParams.apply { height = context.dp(180) }
        }
        try {
            device.findObject(By.res(appId, "drawerSearch")).click()
            device.waitForIdle()
            device.findObject(By.res(appId, "drawerSearch")).text = "c"
            // The action can be below the viewport, so inspect the attached
            // adapter rather than requiring its view to be visible.
            val atStart = runBlocking {
                repeat(POLLS) {
                    var ready = false
                    instrumentation.runOnMainSync {
                        val list = results!!
                        // Wait for late actions when shortcut access is available;
                        // otherwise Apps and Search with still guarantee overflow.
                        val minSections = if (hasChromeActions) 4 else 2
                        ready = (list.adapter?.itemCount ?: 0) >= minSections &&
                            !list.canScrollVertically(-1) && list.canScrollVertically(1)
                    }
                    if (ready) return@runBlocking true
                    delay(POLL_MS)
                }
                false
            }
            assertTrue("overflowing results must start at Apps after late actions arrive", atStart)
            assertTrue(device.hasObject(By.res(appId, "searchSectionTitle")
                .text(context.getString(R.string.search_results_apps))))
        } finally {
            instrumentation.runOnMainSync {
                results?.let { list ->
                    list.layoutParams = list.layoutParams.apply {
                        height = android.view.ViewGroup.LayoutParams.MATCH_PARENT
                    }
                }
            }
        }
    }

    private fun checkDrawerSearchPosition(
        placement: com.supernova.launcher.ui.DrawerBarPlacement,
        appsOnly: Boolean = false
    ) {
        val apps = graph.catalog.listLaunchableApps().filterNot { it.privateSpace || it.work }
        val app = apps.firstOrNull { it.packageName == "com.android.chrome" } ?: apps.first { it.label.length >= 3 }
        val key = "${app.userSerial}/${app.packageName}/${app.className}"
        val label = modelBefore.appOverrides[key]?.customLabel ?: app.label
        val bar = com.supernova.launcher.ui.SearchBarConfig.decode(prefsBefore.searchBarConfig)
        runBlocking {
            graph.preferences.writeAll(prefsBefore.copy(
                searchBarConfig = bar.copy(drawer = bar.drawer.copy(
                    enabled = true, globalOnTap = false, placement = placement.name
                )).encode(),
                drawerTabBar = com.supernova.launcher.ui.DrawerTabBar.NONE,
                drawerStyle = com.supernova.launcher.ui.DrawerStyle.VERTICAL_GRID,
                drawerAutoKeyboard = true, disableAnimations = true, hiddenApps = emptySet(),
                searchShortcuts = false, searchContacts = false, searchCards = false,
                searchFolders = false, searchCalculator = false, searchAppsOneRow = true,
                searchChips = "GOOGLE", searchWebProvider = com.supernova.launcher.search.WebProvider.GOOGLE
            ))
        }
        openTestDrawer()
        device.findObject(By.res(appId, "drawerSearch")).click()
        device.waitForIdle()
        device.findObject(By.res(appId, "drawerSearch")).text = label
        assertTrue("app match did not appear", shows("topHitRow"))
        if (appsOnly) {
            // Exercise a short, apps-only result set through the real drawer's
            // attached adapter and layout manager, without a web fallback.
            instrumentation.runOnMainSync {
                val activity = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED)
                    .filterIsInstance<LauncherActivity>().single()
                val list = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.drawerSearchResults)
                val adapter = list.adapter as com.supernova.launcher.ui.SearchResultsAdapter
                adapter.setAppearance(prefsBefore.copy(searchChips = "NONE"),
                    android.graphics.Color.BLUE, android.graphics.Color.BLACK,
                    android.graphics.Color.WHITE, android.graphics.Color.BLACK)
                adapter.submitResults(
                    listOf(com.supernova.launcher.search.SearchResult.App(app)), label,
                    com.supernova.launcher.ui.SearchResultsAdapter.TopHit(app, emptyList())
                )
            }
            device.waitForIdle()
        }
        val bottom = placement == com.supernova.launcher.ui.DrawerBarPlacement.BOTTOM
        val positioned = awaitSearchPosition(bottom)
        if (!positioned) device.takeScreenshot(File(context.cacheDir, "drawer-search-position.png"))
        assertTrue("results group is too far from the search field: " +
            "${device.findObject(By.res(appId, "topHitRow"))?.visibleBounds} / " +
            "${device.findObject(By.res(appId, "drawerSearchField"))?.visibleBounds}", positioned)
        val appBounds = device.findObject(By.res(appId, "topHitRow")).visibleBounds
        if (appsOnly) {
            assertEquals(1, device.findObjects(By.res(appId, "searchSectionTitle")).size)
        } else {
            val providers = device.findObject(By.text(context.getString(R.string.search_with))).visibleBounds
            assertTrue("search providers must follow apps at either placement", providers.top >= appBounds.bottom)
        }
        if (bottom) {
            val results = device.findObject(By.res(appId, "drawerSearchResults")).visibleBounds
            assertTrue("unused space must stay above the bottom results group", appBounds.top > results.top + results.height() / 4)
        }
        device.findObject(By.res(appId, "drawerSearch")).text = ""
    }

    private fun awaitSearchPosition(bottom: Boolean): Boolean = runBlocking {
        val maxGap = ((if (bottom) 25 else 72) * context.resources.displayMetrics.density).toInt()
        repeat(POLLS) {
            // Anchor the group, preserving section order at either placement.
            val sections = device.findObjects(By.res(appId, "searchSectionTitle"))
            val match = (if (bottom) sections.lastOrNull() else sections.firstOrNull())?.parent?.visibleBounds
            val field = device.findObject(By.res(appId, "drawerSearchField"))?.visibleBounds
            if (match != null && field != null) {
                val gap = if (bottom) field.top - match.bottom else match.top - field.bottom
                // This works with a full keyboard or a floating handwriting
                // toolbar: the card follows wherever the field actually sits.
                if (gap in 0..maxGap) return@runBlocking true
            }
            delay(POLL_MS)
        }
        false
    }

    // The icons on the page that only one view on screen is called by.
    private fun iconsOnPage(page: Int): List<LauncherItem> = modelBefore.items.filter { item ->
        item.container == ContainerType.WORKSPACE && item.page == page &&
            (item.itemType == ItemType.APP || item.itemType == ItemType.SHORTCUT) &&
            item.label.isNotBlank() && device.findObjects(By.desc(item.label)).size == 1
    }

    // The cell an icon is shown in, by its top-left corner; whole numbers
    // for one sitting on the grid.
    private fun cellOf(item: LauncherItem): Pair<Float, Float> =
        WorkspaceGeometry.itemRect(item, prefsBefore.gridCols, prefsBefore.gridRows).let { it.left to it.top }

    private fun sitsOn(item: LauncherItem, cellX: Int, cellY: Int): Boolean =
        cellOf(item).let { (x, y) -> abs(x - cellX) < NEAR && abs(y - cellY) < NEAR }

    private fun awaitItem(id: String, landed: (LauncherItem) -> Boolean): LauncherItem? = runBlocking {
        repeat(POLLS) {
            val item = graph.repository.modelFlow.first().items.firstOrNull { it.id == id }
            if (item != null && landed(item)) return@runBlocking item
            delay(POLL_MS)
        }
        null
    }

    private fun findNode(
        root: AccessibilityNodeInfo?,
        matches: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        root ?: return null
        if (matches(root)) return root
        for (i in 0 until root.childCount) {
            findNode(root.getChild(i), matches)?.let { return it }
        }
        return null
    }

    private fun shows(viewId: String): Boolean =
        device.wait(Until.hasObject(By.res(appId, viewId)), WAIT_MS)

    private companion object {
        const val WAIT_MS = 5_000L
        const val POLL_MS = 100L
        const val POLLS = 50
        const val DRAG_SPEED = 1_500
        const val HALF = 0.5f

        // A free-positioned icon's cell is worked out from a fraction.
        const val NEAR = 0.05f

        // An override under a key no app has: it changes the layout document
        // without showing anywhere.
        const val PROBE_APP = "0/com.supernova.launcher.test.probe/Probe"
    }
}
