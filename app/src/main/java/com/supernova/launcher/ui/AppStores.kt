package com.supernova.launcher.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.net.toUri
import com.supernova.launcher.runLogged
import com.supernova.launcher.search.SearchChip

// The app stores on the device: every app that opens a market:// details
// link and can be launched (Play Store, F-Droid, Galaxy Store, Aurora and
// the like). The Play Store comes first, the rest by name.
object AppStores {

    class Store(val packageName: String, val label: CharSequence, val launch: Intent)

    private const val PLAY_STORE = "com.android.vending"

    fun installed(context: Context): List<Store> {
        val pm = context.packageManager
        val probe = Intent(Intent.ACTION_VIEW, "market://details?id=${context.packageName}".toUri())
        val packages = pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.packageName }
            .distinct()
        return packages.mapNotNull { pkg ->
            val launch = pm.getLaunchIntentForPackage(pkg) ?: return@mapNotNull null
            val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)) }.getOrNull() ?: pkg
            Store(pkg, label, launch)
        }.sortedWith(
            compareBy<Store> { it.packageName != PLAY_STORE }
                .thenBy(java.text.Collator.getInstance()) { it.label.toString() }
        )
    }

    // Prefer Android's default market handler; with no default, the installed
    // list puts Play Store first. Use the same store for its home and searches.
    fun open(context: Context, query: String = "") {
        val stores = installed(context)
        val probe = Intent(Intent.ACTION_VIEW, "market://details?id=${context.packageName}".toUri())
        val defaultPackage = context.packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
        val store = stores.firstOrNull { it.packageName == defaultPackage } ?: stores.firstOrNull() ?: return
        val term = query.trim()
        val intent = if (term.isEmpty()) store.launch else {
            Intent(Intent.ACTION_VIEW, SearchChip.PLAY_STORE.url(term).toUri()).setPackage(store.packageName)
        }
        runLogged("open app store") { context.startActivity(intent) }
    }
}
