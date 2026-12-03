package com.supernova.launcher

import android.graphics.Color
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.supernova.launcher.data.AppCatalog
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.search.SearchResult
import com.supernova.launcher.search.WebEngine
import com.supernova.launcher.search.WebProvider
import com.supernova.launcher.ui.SearchResultsAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchSectionsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = ContextThemeWrapper(instrumentation.targetContext, R.style.Theme_Supernova)
    private val catalog = AppCatalog(context)

    @Test
    fun appActionsAreGroupedAndKeepTheirClickAndLongPressTargets() = instrumentation.runOnMainSync {
        var clicked: SearchResult.Shortcut? = null
        var held: SearchResult.Shortcut? = null
        val adapter = adapter(
            onShortcut = { clicked = it },
            onLongPress = { held = it }
        )
        val incognito = shortcut("incognito", "Incognito Tab")
        val tab = shortcut("tab", "New Tab")
        val results = listOf(incognito, tab, SearchResult.Web("c", WebEngine(WebProvider.GOOGLE)))
        adapter.submitResults(results, "c", null)
        val holders = (0 until adapter.itemCount).map { position ->
            adapter.onCreateViewHolder(FrameLayout(context), adapter.getItemViewType(position)).also {
                adapter.onBindViewHolder(it, position)
            }
        }
        val cards = holders.filter { it.itemView.findViewById<TextView>(R.id.searchSectionTitle) != null }
        assertEquals(listOf("Chrome", context.getString(R.string.search_with)), cards.map {
            it.itemView.findViewById<TextView>(R.id.searchSectionTitle).text.toString()
        })
        cards.forEach { assertNotNull("section has no visual boundary", it.itemView.background) }
        val actionCard = cards.first()
        val flow = (actionCard.itemView.findViewById<ViewGroup>(R.id.searchSectionContent)).getChildAt(0) as ViewGroup
        assertEquals(2, flow.childCount)
        val pill = flow.getChildAt(0)
        pill.performClick()
        pill.performLongClick()
        assertEquals(incognito, clicked)
        assertEquals(incognito, held)
        // Async provider results must preserve the target while it is held.
        pill.alpha = 0f
        adapter.submitResults(results, "c", null)
        adapter.onBindViewHolder(actionCard, holders.indexOf(actionCard))
        assertSame(pill, flow.getChildAt(0))
        assertEquals(1f, pill.alpha)
    }

    @Test
    fun topHitOwnsItsActionsWhileOtherProfilesKeepTheirs() {
        val app = catalog.listLaunchableApps().first()
        instrumentation.runOnMainSync {
            val own = shortcut("own", "Open tab").copy(packageName = app.packageName, userSerial = app.userSerial)
            val other = own.copy(shortcutId = "other", userSerial = app.userSerial + 100)
            val adapter = adapter()
            adapter.submitResults(
                listOf(SearchResult.App(app), own, other, SearchResult.Web("tab", WebEngine(WebProvider.GOOGLE))),
                "tab", SearchResultsAdapter.TopHit(app, listOf(own))
            )
            val rows = bindRows(adapter)
            val actionCards = rows.filter { row ->
                row.findViewById<TextView>(R.id.searchSectionTitle)?.text?.toString() == "Chrome"
            }
            assertEquals("top hit's actions were duplicated", 1, actionCards.size)
            val content = actionCards.single().findViewById<ViewGroup>(R.id.searchSectionContent)
            assertEquals(1, (content.getChildAt(0) as ViewGroup).childCount)
            assertEquals(listOf(context.getString(R.string.search_results_apps), "Chrome",
                context.getString(R.string.search_with)), rows.mapNotNull {
                it.findViewById<TextView>(R.id.searchSectionTitle)?.text?.toString()
            })
            assertNotNull("best app must lead the results", rows.first().findViewById<View>(R.id.topHitRow))
        }
    }

    @Test
    fun webEngineStillAppearsInsideThePanelWhenProviderIconsAreDisabled() = instrumentation.runOnMainSync {
        val adapter = adapter().apply {
            setAppearance(LauncherPrefs(searchChips = ""), Color.BLUE, Color.BLACK, Color.WHITE, Color.BLACK)
        }
        adapter.submitResults(listOf(SearchResult.Web("weather", WebEngine(WebProvider.DUCKDUCKGO))), "weather", null)
        val panel = bindRows(adapter).last()
        assertNotNull(panel.background)
        assertEquals(context.getString(R.string.search_with),
            panel.findViewById<TextView>(R.id.searchSectionTitle).text.toString())
        val content = panel.findViewById<ViewGroup>(R.id.searchSectionContent)
        assertTrue("web search is missing", content.getChildAt(0).isClickable)
    }

    private fun bindRows(adapter: SearchResultsAdapter): List<View> = (0 until adapter.itemCount).map { position ->
        adapter.onCreateViewHolder(FrameLayout(context), adapter.getItemViewType(position)).also {
            adapter.onBindViewHolder(it, position)
        }.itemView
    }

    private fun shortcut(id: String, label: String) = SearchResult.Shortcut(
        "com.android.chrome", id, label, 0, null, "Chrome"
    )

    private fun adapter(
        onShortcut: (SearchResult.Shortcut) -> Unit = {},
        onLongPress: (SearchResult.Shortcut) -> Unit = {}
    ) = SearchResultsAdapter(catalog, SearchResultsAdapter.Callbacks(
        onApp = { _, _ -> }, onShortcut = { _, shortcut -> onShortcut(shortcut) },
        onContact = {}, onContactCall = {}, onContactMessage = {}, onChip = { _, _ -> },
        onWeb = {}, onCopyCalculation = {}, onFrequentApp = { _, _ -> }, onFolder = {}, onAppInfo = {},
        onShortcutLongPress = { _, shortcut -> onLongPress(shortcut) }
    )).apply {
        setAppearance(LauncherPrefs(searchChips = "GOOGLE"), Color.BLUE, Color.BLACK, Color.WHITE, Color.BLACK)
    }
}
