package com.supernova.launcher.data

// Timestamped launches for a rolling seven-day window. Lifetime totals cannot
// reconstruct this history, so older installs start with an empty window.
object WeeklyLaunches {
    const val WINDOW_MILLIS = 7L * 24 * 60 * 60 * 1000

    // One entry per app: "userSerial/pkg/cls=millis,millis,...". Keeping a list
    // preserves two launches recorded in the same millisecond.
    fun decode(entries: Set<String>): Map<String, List<Long>> = entries.mapNotNull { entry ->
        val separator = entry.lastIndexOf('=')
        if (separator <= 0) return@mapNotNull null
        val times = entry.substring(separator + 1).split(',').mapNotNull(String::toLongOrNull)
        entry.substring(0, separator) to times
    }.toMap()

    fun record(entries: Set<String>, key: String, now: Long): Set<String> {
        val retained = decode(entries).mapValues { (_, times) ->
            times.filter { it > now - WINDOW_MILLIS }
        }.filterValues { it.isNotEmpty() }.toMutableMap()
        retained[key] = retained[key].orEmpty() + now
        return retained.map { (app, times) -> "$app=${times.joinToString(",")}" }.toSet()
    }

    fun counts(history: Map<String, List<Long>>, now: Long): Map<String, Int> =
        history.mapValues { (_, times) -> times.count { it > now - WINDOW_MILLIS && it <= now } }
            .filterValues { it > 0 }

    // Wake the row when a launch ages out, even if no other app is opened.
    fun nextExpiry(history: Map<String, List<Long>>, now: Long): Long? =
        history.values.asSequence().flatten().map { it + WINDOW_MILLIS }.filter { it > now }.minOrNull()
}
