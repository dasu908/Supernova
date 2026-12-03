package com.supernova.launcher.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// Each drawer folder keeps its own order by stable app/folder identity.
// Missing entries follow in their normal order; hidden/uninstalled entries
// are harmless and can regain their place when they return.
object DrawerFolderOrder {
    fun read(raw: String, scope: String): List<String>? = decode(raw)[scope]

    // An empty list explicitly selects alphabetical order for this scope.
    fun updated(raw: String, scope: String, keys: List<String>): String =
        Json.encodeToString(decode(raw) + (scope to keys.filter(String::isNotBlank).distinct()))

    fun <T> apply(items: List<T>, keys: List<String>, keyOf: (T) -> String): List<T> {
        val rank = keys.withIndex().associate { it.value to it.index }
        return items.sortedBy { rank[keyOf(it)] ?: Int.MAX_VALUE }
    }

    private fun decode(raw: String): Map<String, List<String>> =
        runCatching { Json.decodeFromString<Map<String, List<String>>>(raw) }.getOrDefault(emptyMap())
}
