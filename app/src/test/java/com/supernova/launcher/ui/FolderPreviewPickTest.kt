package com.supernova.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderPreviewPickTest {

    private val apps = ('a'..'l').map(Char::toString)

    @Test
    fun autoGridUsesTwoColumnsThroughFourAppsThenThree() {
        for (count in 0..4) {
            assertEquals(FolderPreviewStyle.GRID, FolderPreviewPick.resolvedStyle(FolderPreviewStyle.GRID, count))
        }
        for (count in listOf(5, 9, 12)) {
            assertEquals(FolderPreviewStyle.GRID_3X3, FolderPreviewPick.resolvedStyle(FolderPreviewStyle.GRID, count))
        }
        for (count in 0..9) {
            assertEquals(
                apps.take(count),
                FolderPreviewPick.shown(
                    apps.take(count), FolderPreviewStyle.GRID, prioritizeFirst = false, limit = 9
                )
            )
        }
    }

    @Test
    fun explicitStylesKeepTheirLayoutForSmallAndLargeFolders() {
        for (style in FolderPreviewStyle.entries.filter { it != FolderPreviewStyle.GRID }) {
            for (count in listOf(2, 4, 5, 12)) {
                assertEquals(style, FolderPreviewPick.resolvedStyle(style, count))
            }
        }
    }

    @Test
    fun wideFoldersKeepRowsInsteadOfRepackingEveryIcon() {
        // Four-column window: a b c d / e f g h / i j k l.
        // Three-column preview: a b c / d e f / g h i.
        assertEquals(
            listOf("a", "b", "c", "e", "f", "g", "i", "j", "k"),
            FolderPreviewPick.shown(apps, FolderPreviewStyle.GRID, prioritizeFirst = false, limit = 9)
        )
        assertEquals(
            listOf("a", "b", "c", "e", "f", "g", "i", "j", "k"),
            FolderPreviewPick.shown(apps, FolderPreviewStyle.GRID_3X3, prioritizeFirst = false, limit = 9)
        )
    }

    @Test
    fun travelOnlyMovesUberEatsIntoTheEmptyBottomRightSlot() {
        assertEquals(
            listOf("a", "b", "c", "e", "f", "g", "i", "j", "h"),
            FolderPreviewPick.shown(apps.take(10), FolderPreviewStyle.GRID, prioritizeFirst = false, limit = 9)
        )
    }

    @Test
    fun smallFoldersKeepEveryMemberInOrder() {
        assertEquals(
            listOf("a", "b", "c", "d"),
            FolderPreviewPick.shown(apps.take(4), FolderPreviewStyle.GRID, prioritizeFirst = false, limit = 9)
        )
        // Three apps in a three-column window: the tile holds them all.
        assertEquals(
            listOf("a", "b", "c"),
            FolderPreviewPick.shown(apps.take(3), FolderPreviewStyle.GRID, prioritizeFirst = false, limit = 9)
        )
    }

    @Test
    fun callerLimitAlsoCapsGridAndPrioritizedPreviews() {
        for (prioritized in listOf(false, true)) {
            assertEquals(
                apps.take(2),
                FolderPreviewPick.shown(apps, FolderPreviewStyle.GRID, prioritizeFirst = prioritized, limit = 2)
            )
        }
    }

    @Test
    fun otherStylesTakeTheFirstApps() {
        assertEquals(
            apps.take(9),
            FolderPreviewPick.shown(apps, FolderPreviewStyle.LINE, prioritizeFirst = false, limit = 9)
        )
    }

    // A first app drawn large shows four: it and the next three (#289).
    @Test
    fun prioritizedFirstTakesFour() {
        assertEquals(
            apps.take(4),
            FolderPreviewPick.shown(apps, FolderPreviewStyle.GRID, prioritizeFirst = true, limit = 9)
        )
    }
}
