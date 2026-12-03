package com.supernova.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.supernova.launcher.data.IconShape
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.ui.FolderIconDrawable
import com.supernova.launcher.ui.FolderOutlineColor
import com.supernova.launcher.ui.FolderPreviewStyle
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FolderIconRenderingTest {
    @Test
    fun gridIconsReachTheCornersWithoutBeingClippedByThePlate() {
        for (count in listOf(4, 9)) {
            for (shape in listOf(IconShape.CIRCLE, IconShape.SQUIRCLE)) {
                val bitmap = Bitmap.createBitmap(180, 180, Bitmap.Config.ARGB_8888)
                try {
                    val icons = List(count) { ColorDrawable(Color.RED) }
                    val folder = FolderIconDrawable(icons, 150, shape = shape, plateColor = Color.BLUE)
                    folder.setBounds(15, 15, 165, 165)
                    folder.draw(Canvas(bitmap))
                    // A corner icon sits over the curved plate, with only a small inset.
                    assertEquals("$count icons, $shape: top-left icon", Color.RED, bitmap.getPixel(24, 24))
                    assertEquals("$count icons, $shape: bottom-right icon", Color.RED, bitmap.getPixel(155, 155))
                    assertEquals("the plate keeps its curved shape", Color.TRANSPARENT, bitmap.getPixel(15, 15))
                    val first = icons.first().bounds
                    val last = icons.last().bounds
                    assertEquals("balanced horizontal inset", first.left - 15, 165 - last.right)
                    assertEquals("balanced vertical inset", first.top - 15, 165 - last.bottom)
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }

    @Test
    fun otherPreviewStylesStillClipMembersToThePlate() {
        val bitmap = Bitmap.createBitmap(150, 150, Bitmap.Config.ARGB_8888)
        try {
            val folder = FolderIconDrawable(
                List(3) { ColorDrawable(Color.RED) }, 150,
                style = FolderPreviewStyle.STACK, shape = IconShape.CIRCLE
            )
            folder.setBounds(0, 0, 150, 150)
            folder.draw(Canvas(bitmap))
            assertEquals(Color.TRANSPARENT, bitmap.getPixel(20, 20))
            assertEquals(Color.RED, bitmap.getPixel(75, 75))
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun subtleOutlineKeepsTheReferenceTintWithASlightlyMoreVisibleEdge() {
        val bitmap = Bitmap.createBitmap(180, 180, Bitmap.Config.ARGB_8888)
        try {
            val prefs = LauncherPrefs(folderIconOutline = true, folderIconOutlineColor = FolderOutlineColor.LIGHT_GRAY)
            val folder = FolderIconDrawable(
                List(4) { ColorDrawable(Color.RED) }, 150, shape = IconShape.CIRCLE,
                plateColor = Color.TRANSPARENT,
                outlineColor = FolderIconDrawable.outlineColor(prefs, Color.GREEN),
                outlineWidthPx = prefs.folderIconOutlineColor.widthDp * 2f
            )
            folder.setBounds(15, 15, 165, 165)
            val canvas = Canvas(bitmap)
            // Sampled from the plate between app icons in the supplied screenshot.
            canvas.drawColor(0xFF1A2427.toInt())
            folder.draw(canvas)
            assertEquals("the outline doesn't cross over a corner icon", Color.RED, bitmap.getPixel(34, 40))
            val rim = bitmap.getPixel(90, 15)
            assertEquals("lifted edge red", 44f, Color.red(rim).toFloat(), 2f)
            assertEquals("lifted edge green", 55f, Color.green(rim).toFloat(), 2f)
            assertEquals("lifted edge blue", 58f, Color.blue(rim).toFloat(), 2f)
        } finally {
            bitmap.recycle()
        }
    }
}
