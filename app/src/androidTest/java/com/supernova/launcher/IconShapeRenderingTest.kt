package com.supernova.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Region
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.supernova.launcher.data.IconRenderer
import com.supernova.launcher.data.IconGlass
import com.supernova.launcher.data.IconShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IconShapeRenderingTest {
    @Test
    fun adaptiveArtworkFillsMostOfThePlate() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val renderer = IconRenderer(context)
        if (InstrumentationRegistry.getArguments().getString("captureIconArtwork") == "true") {
            val chrome = renderer.render(
                context.packageManager.getApplicationIcon("com.android.chrome"), shape = IconShape.SQUIRCLE
            )
            val preview = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(preview)
                canvas.drawColor(0xFF243746.toInt())
                chrome.setBounds(32, 32, 224, 224)
                chrome.draw(canvas)
                context.openFileOutput("icon-artwork.png", 0).use {
                    preview.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            } finally {
                preview.recycle()
            }
        }
        for (shape in listOf(IconShape.SYSTEM, IconShape.SQUIRCLE, IconShape.CIRCLE, IconShape.ROUNDED_SQUARE)) {
            for (glass in IconGlass.entries) {
                // A logo filling half the adaptive layer, like Chrome's disc.
                val logo = InsetDrawable(GradientDrawable().apply {
                    this.shape = GradientDrawable.OVAL
                    setColor(Color.RED)
                }, 0.25f)
                val icon = renderer.render(
                    AdaptiveIconDrawable(ColorDrawable(Color.WHITE), logo), shape = shape, glass = glass
                ) as BitmapDrawable
                val bitmap = icon.bitmap
                try {
                    val row = bitmap.height / 2
                    val colored = (0 until bitmap.width).filter {
                        val pixel = bitmap.getPixel(it, row)
                        Color.red(pixel) > 200 && Color.green(pixel) < 80 && Color.blue(pixel) < 80
                    }
                    assertFalse("$shape/$glass: artwork disappeared", colored.isEmpty())
                    val width = colored.last() - colored.first() + 1
                    assertEquals("$shape/$glass: artwork should fill about 75% of the plate",
                        0.75f, width.toFloat() / bitmap.width, 0.02f)
                    assertTrue("$shape/$glass: artwork stays centered",
                        kotlin.math.abs(bitmap.width - colored.first() - colored.last() - 1) <= 1)
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }

    @Test
    fun renderedSquircleMatchesReferenceSilhouette() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val renderer = IconRenderer(context)
        val icon = renderer.render(
            AdaptiveIconDrawable(ColorDrawable(Color.WHITE), ColorDrawable(Color.TRANSPARENT)),
            shape = IconShape.SQUIRCLE
        ) as BitmapDrawable
        val bitmap = icon.bitmap
        try {
            // Left edge sampled from the original Clock screenshot, with
            // coordinates normalized to the white icon's bounding box.
            val reference = listOf(
                0.027f to 0.252f,
                0.060f to 0.179f,
                0.093f to 0.132f,
                0.126f to 0.099f,
                0.159f to 0.073f,
                0.225f to 0.040f,
                0.325f to 0.013f
            )
            for ((row, edge) in reference) {
                val y = (row * bitmap.height).toInt()
                val x = (0 until bitmap.width).first { Color.alpha(bitmap.getPixel(it, y)) >= 128 }
                assertEquals(
                    "reference left edge at $row of icon height",
                    edge, (x + 0.5f) / bitmap.width, 0.02f + 1f / bitmap.width
                )
            }
            if (InstrumentationRegistry.getArguments().getString("captureIconShape") == "true") {
                val preview = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(preview)
                    canvas.drawColor(0xFF243746.toInt())
                    icon.setBounds(32, 32, 224, 224)
                    icon.draw(canvas)
                    context.openFileOutput("squircle-rendered.png", 0).use {
                        preview.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                } finally {
                    preview.recycle()
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun squircleHasBroadCornersAndFullSides() {
        for (size in listOf(48, 96, 192)) {
            val mask = Region().apply {
                setPath(requireNotNull(IconShape.SQUIRCLE.pathFor(size.toFloat())), Region(0, 0, size, size))
            }
            // The reference silhouette clears the diagonal at 10% of the
            // width, but fills it at 14%; a near-square fills both points.
            val outer = (size * 0.10f).toInt()
            val inner = (size * 0.14f).toInt()
            for (x in listOf(outer, size - 1 - outer)) {
                for (y in listOf(outer, size - 1 - outer)) {
                    assertFalse("$size px: corner at ($x, $y) should be rounded away", mask.contains(x, y))
                }
            }
            for (x in listOf(inner, size - 1 - inner)) {
                for (y in listOf(inner, size - 1 - inner)) {
                    assertTrue("$size px: corner at ($x, $y) should remain full", mask.contains(x, y))
                }
            }
            val middle = size / 2
            assertTrue(mask.contains(middle, 1))
            assertTrue(mask.contains(size - 2, middle))
            assertTrue(mask.contains(middle, size - 2))
            assertTrue(mask.contains(1, middle))
        }
    }
}
