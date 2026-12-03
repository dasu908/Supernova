package com.supernova.launcher.ui

// Grid previews retain the window's top-left rows. If the final preview
// row has space, the preceding row's overflow can settle into that space.
object FolderPreviewPick {

    // Grid adapts to the whole folder, before its preview is cropped.
    fun resolvedStyle(style: FolderPreviewStyle, memberCount: Int): FolderPreviewStyle =
        if (style == FolderPreviewStyle.GRID && memberCount > GRID_SIDE * GRID_SIDE) {
            FolderPreviewStyle.GRID_3X3
        } else {
            style
        }

    fun <T> shown(
        members: List<T>,
        style: FolderPreviewStyle,
        prioritizeFirst: Boolean,
        limit: Int,
        windowColumns: Int = 4
    ): List<T> {
        // A first app drawn large shows it and the next three, no more: it
        // used to ask for nine icons and draw four (#289).
        val layout = resolvedStyle(style, members.size)
        val side = when {
            prioritizeFirst -> 0
            layout == FolderPreviewStyle.GRID -> GRID_SIDE
            layout == FolderPreviewStyle.GRID_3X3 -> GRID_3X3_SIDE
            else -> 0
        }
        val capacity = if (prioritizeFirst) PRIORITIZED else if (side > 0) side * side else limit
        if (side == 0 || windowColumns <= side || members.size <= capacity) {
            return members.take(minOf(capacity, limit))
        }
        val indices = members.indices.filter {
            it % windowColumns < side && it / windowColumns < side
        }.toMutableList()
        // Keep existing rows in place; only overflow fills the vacant tail.
        val overflow = members.indices.filter {
            it % windowColumns >= side && it / windowColumns < side
        }.asReversed()
        indices.addAll(overflow.take((capacity - indices.size).coerceAtLeast(0)))
        return indices.take(limit).map(members::get)
    }

    private const val PRIORITIZED = 4
    private const val GRID_SIDE = 2
    private const val GRID_3X3_SIDE = 3
}
