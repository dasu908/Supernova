package com.supernova.launcher.ui

import android.graphics.Canvas
import android.graphics.RenderNode
import android.os.Build
import androidx.annotation.RequiresApi

// A display list records vector paths, shadows and badges once. Animation
// frames replay it on the GPU with transforms; no bitmap copies or icon
// drawing are needed. API 28 and software canvases keep the direct path.
internal class FolderDrawing(
    private val width: Int,
    private val height: Int,
    private val content: (Canvas) -> Unit
) {
    private val recorded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        Recorded(width, height, content)
    } else null

    fun draw(canvas: Canvas, alpha: Float = 1f) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && canvas.isHardwareAccelerated) {
            recorded?.draw(canvas, alpha)
        } else if (alpha == 1f) {
            content(canvas)
        } else if (alpha > 0f) {
            val layer = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (alpha * OPAQUE).toInt())
            content(canvas)
            canvas.restoreToCount(layer)
        }
    }

    fun dispose() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) recorded?.dispose()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private class Recorded(width: Int, height: Int, content: (Canvas) -> Unit) {
        private val node = RenderNode("folder-content").apply {
            setPosition(0, 0, width, height)
            clipToBounds = false
            val canvas = beginRecording(width, height)
            try {
                content(canvas)
            } finally {
                endRecording()
            }
        }

        fun draw(canvas: Canvas, alpha: Float) {
            node.alpha = alpha
            canvas.drawRenderNode(node)
        }

        fun dispose() = node.discardDisplayList()
    }

    companion object {
        private const val OPAQUE = 255
    }
}
