package com.supernova.launcher.ui

import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import kotlin.math.roundToInt

// The folder card at one expansion: 0 is the folder icon on the home screen,
// 1 the card at rest. The card scales uniformly, so its content never
// stretches to the icon's aspect, while its outline is revealed from the
// icon's plate outward. Preview members fly in the morph overlay above it.
// Every frame only sets render properties (scale, translation, outline,
// alpha); nothing in the card is laid out or redrawn.
internal class FolderReveal private constructor(
    private val card: View,
    private val dim: View,
    private val morph: FolderGridMorph?,
    // The folder icon's plate, in root coordinates.
    private val from: RectF,
    private val fromRadius: Float,
    // The card's scale at 0, and the part of it (card coordinates) that
    // covers the plate then.
    private val startScale: Float,
    private val startClip: RectF,
    private val toRadius: Float,
    private val outlineAlpha: Float,
    private val restX: Float,
    private val restY: Float,
    // No folder icon to grow out of: a plain zoom and fade in place.
    private val fadeWhole: Boolean
) {
    // -1 until the first frame is applied.
    var expansion = -1f
        private set

    private val clip = RectF()
    private val outlineRect = Rect()
    private var radius = 0f
    private val provider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(outlineRect, radius)
            outline.alpha = outlineAlpha
        }
    }

    private var translationX = 0f
    private var translationY = 0f
    private var scale = 1f

    init {
        card.pivotX = 0f
        card.pivotY = 0f
        card.outlineProvider = provider
        // The card's frame at 0 (where startClip covers the plate) and at
        // rest, for the members flying in it.
        layout(0f)
        val startX = card.left + translationX
        val startY = card.top + translationY
        morph?.followCard(startX, startY, startScale, card.left + restX, card.top + restY, startClip)
    }

    // The card's scale, translation and revealed part at e.
    private fun layout(e: Float) {
        val w = card.width.toFloat()
        val h = card.height.toFloat()
        scale = lerp(startScale, 1f, e)
        clip.set(
            lerp(startClip.left, 0f, e), lerp(startClip.top, 0f, e),
            lerp(startClip.right, w, e), lerp(startClip.bottom, h, e)
        )
        radius = lerp(fromRadius / startScale, toRadius, e)
        // The revealed part's centre travels in a straight line from the
        // plate's centre to the resting card's.
        val centerX = lerp(from.centerX(), card.left + restX + w / 2f, e)
        val centerY = lerp(from.centerY(), card.top + restY + h / 2f, e)
        translationX = centerX - card.left - scale * clip.centerX()
        translationY = centerY - card.top - scale * clip.centerY()
    }

    fun apply(value: Float) {
        val e = value.coerceIn(0f, 1f)
        expansion = e
        layout(e)
        val tx = translationX
        val ty = translationY
        card.scaleX = scale
        card.scaleY = scale
        card.translationX = tx
        card.translationY = ty
        outlineRect.set(
            clip.left.roundToInt(), clip.top.roundToInt(), clip.right.roundToInt(), clip.bottom.roundToInt()
        )
        card.invalidateOutline()
        // The card cross-fades with the overlay's copy of the icon over the
        // last stretch into it; by then it is the plate's size.
        card.alpha = if (fadeWhole) e else (e / FolderGridMorph.HANDOFF).coerceAtMost(1f)
        dim.alpha = e
        morph?.show(e, card.left + tx, card.top + ty, scale)
    }

    // At rest: the card's own outline back, style-engine corners included.
    fun finish() {
        card.outlineProvider = ViewOutlineProvider.BACKGROUND
    }

    companion object {
        // A folder opened from no icon starts this much smaller.
        private const val ZOOM_FROM = 0.92f
        private const val DEFAULT_RADIUS_DP = 24

        private fun lerp(from: Float, to: Float, progress: Float) = from + (to - from) * progress

        // The card must be laid out at rest: scale 1, resting translation.
        fun create(
            root: ViewGroup,
            card: View,
            dim: View,
            morph: FolderGridMorph?,
            source: ImageView?,
            cornerFraction: Float
        ): FolderReveal {
            val w = card.width.toFloat().coerceAtLeast(1f)
            val h = card.height.toFloat().coerceAtLeast(1f)
            val restX = card.translationX
            val restY = card.translationY
            val restLeft = card.left + restX
            val restTop = card.top + restY
            val outline = Outline()
            card.background?.getOutline(outline)
            val toRadius = outline.radius.takeIf { it >= 0f && !outline.isEmpty }
                ?: (DEFAULT_RADIUS_DP * card.resources.displayMetrics.density)
            val outlineAlpha = if (card.background == null || outline.isEmpty) 1f else outline.alpha

            val plate = source?.takeIf { it.width > 0 && it.height > 0 }?.let { plateInRoot(root, it) }
            if (plate == null || plate.isEmpty) {
                val from = RectF(restLeft, restTop, restLeft + w, restTop + h).apply {
                    inset(w * (1f - ZOOM_FROM) / 2f, h * (1f - ZOOM_FROM) / 2f)
                }
                return FolderReveal(
                    card, dim, morph, from, toRadius * ZOOM_FROM, ZOOM_FROM, RectF(0f, 0f, w, h),
                    toRadius, outlineAlpha, restX, restY, fadeWhole = true
                )
            }
            // Members shrink to their preview size with the card's own
            // scale; the plate has to fit inside the card at that scale.
            val memberScale = morph?.startScale?.takeIf { it > 0f } ?: 0f
            val startScale = maxOf(memberScale, plate.width() / w, plate.height() / h).coerceIn(0.01f, 1f)
            val clipW = (plate.width() / startScale).coerceAtMost(w)
            val clipH = (plate.height() / startScale).coerceAtMost(h)
            // Reveal from over the preview members' places in the grid, as
            // the icon's own grid opens up into them.
            val center = morph?.expandedCenter
            val cx = ((center?.x ?: (restLeft + w / 2f)) - restLeft).coerceIn(clipW / 2f, w - clipW / 2f)
            val cy = ((center?.y ?: (restTop + h / 2f)) - restTop).coerceIn(clipH / 2f, h - clipH / 2f)
            val startClip = RectF(cx - clipW / 2f, cy - clipH / 2f, cx + clipW / 2f, cy + clipH / 2f)
            return FolderReveal(
                card, dim, morph, plate, minOf(plate.width(), plate.height()) * cornerFraction,
                startScale, startClip, toRadius, outlineAlpha, restX, restY, fadeWhole = false
            )
        }

        // Where the icon's drawable sits, in root coordinates.
        private fun plateInRoot(root: View, image: ImageView): RectF? {
            val drawable = image.drawable ?: return null
            val rootAt = IntArray(2).also(root::getLocationOnScreen)
            val imageAt = IntArray(2).also(image::getLocationOnScreen)
            return RectF(drawable.bounds).apply {
                image.imageMatrix.mapRect(this)
                offset(
                    (imageAt[0] - rootAt[0] + image.paddingLeft).toFloat(),
                    (imageAt[1] - rootAt[1] + image.paddingTop).toFloat()
                )
            }
        }
    }
}
