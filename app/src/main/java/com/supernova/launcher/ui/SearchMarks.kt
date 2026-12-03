package com.supernova.launcher.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.drawable.toDrawable
import com.supernova.launcher.R
import com.supernova.launcher.data.IconRenderer
import com.supernova.launcher.data.CustomShapeSpec
import com.supernova.launcher.data.IconGlass
import com.supernova.launcher.data.IconShape
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.data.ReshapeLegacy
import com.supernova.launcher.search.SearchChip
import com.supernova.launcher.search.WebProvider

// The "Search with" row both search surfaces show when a query matches nothing
// locally: the configured providers as brand marks. Shared so the app drawer
// and the global overlay answer an empty search identically.
object SearchMarks {

    // Provider marks use the same base icon size as app results.
    const val MARK_DP = AppDrawerAdapter.TILE_ICON_DP

    @androidx.annotation.StringRes
    fun labelOf(chip: SearchChip): Int = when (chip) {
        SearchChip.PLAY_STORE -> R.string.chip_play_store
        SearchChip.MAPS -> R.string.chip_maps
        SearchChip.YOUTUBE -> R.string.chip_youtube
        SearchChip.WIKIPEDIA -> R.string.chip_wikipedia
        SearchChip.SPOTIFY -> R.string.chip_spotify
        SearchChip.GOOGLE -> R.string.chip_google
    }

    // False with every provider unticked: there is no "Search with" to show.
    fun hasProviders(prefs: LauncherPrefs?): Boolean =
        SearchChip.decode(prefs?.searchChips.orEmpty()).isNotEmpty()

    // The web engine leads, so a web search stays reachable even when Google is
    // not one of the chips.
    fun chipsFor(prefs: LauncherPrefs?): List<SearchChip> {
        val configured = SearchChip.decode(prefs?.searchChips.orEmpty())
        val engine = when (prefs?.searchWebProvider ?: WebProvider.GOOGLE) {
            WebProvider.GOOGLE -> SearchChip.GOOGLE
            else -> null
        }
        return (listOfNotNull(engine) + configured).distinct()
    }

    fun entries(
        context: Context,
        prefs: LauncherPrefs?,
        renderer: IconRenderer,
        accentColor: Int,
        onTap: (SearchChip) -> Unit
    ): List<FrequentAppsRowView.Entry> {
        renderer.reshapeLegacy = prefs?.let(ReshapeLegacy::fromPrefs) ?: ReshapeLegacy.OFF
        renderer.normalizeSize = prefs?.iconNormalization ?: false
        renderer.shadow = prefs?.iconShadow ?: false
        renderer.glass = prefs?.iconGlass ?: IconGlass.OFF
        return chipsFor(prefs).map { chip ->
            FrequentAppsRowView.Entry(
                context.getString(labelOf(chip)),
                markFor(context, chip, prefs, renderer, accentColor)
            ) { onTap(chip) }
        }
    }

    // Rendered marks, by chip and the renderer's look: the row rebinds on
    // every keystroke, and loading and rendering each provider's icon again
    // was most of a keystroke's main-thread time. Missing providers' letter
    // tiles use the same shape and cache. Cleared when apps change (forget).
    private val rendered = HashMap<String, Drawable.ConstantState>()

    fun forget() = synchronized(rendered) { rendered.clear() }

    private fun markFor(
        context: Context,
        chip: SearchChip,
        prefs: LauncherPrefs?,
        renderer: IconRenderer,
        accentColor: Int
    ): Drawable {
        val shape = prefs?.iconShape ?: IconShape.SYSTEM
        val custom = CustomShapeSpec.decode(prefs?.iconShapeCustom.orEmpty())
        val color = accentColor.takeIf { it != 0 } ?: context.getColor(R.color.textPrimary)
        val key = "${chip.name}|${renderer.iconSizePx}|${renderer.shadow}|${renderer.glass}|" +
            "${renderer.reshapeLegacy}|${renderer.normalizeSize}|$shape|$custom|$color"
        synchronized(rendered) { rendered[key] }?.let { return it.newDrawable(context.resources) }
        val installed = chip.iconPackage?.let { pkg ->
            runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()
        }
        // An adaptive letter tile inherits the platform mask with System,
        // and any selected custom shape, just like an installed app's icon.
        val source = installed ?: AdaptiveIconDrawable(
            ((0x33 shl 24) or (color and 0xFFFFFF)).toDrawable(),
            MonogramDrawable(context.getString(labelOf(chip)).take(1).uppercase(), Color.TRANSPARENT, color)
        )
        return renderer.renderOwnIcon(source, shape, custom, renderer.glass).also { mark ->
            mark.constantState?.let { state -> synchronized(rendered) { rendered[key] = state } }
        }
    }
}
