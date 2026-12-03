package com.supernova.launcher.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.graphics.withClip
import androidx.core.graphics.withSave
import androidx.recyclerview.widget.RecyclerView
import com.supernova.launcher.R

// Only preview members travel to compact slots, each with its label. The
// other members stay on the card and are revealed or covered with it. Draw
// existing views directly: GPU display lists cache their drawing for the
// entire transition. Any folder icon gets the cross-fade with the icon
// itself; only a grid preview has members to fly.
internal class FolderGridMorph private constructor(
    private val root: ViewGroup,
    private val source: ImageView,
    private val target: RectF,
    private val gridClip: RectF,
    private val icons: List<Member>
) : Drawable() {
    private class Member(
        val view: ImageView,
        val label: View?,
        val alpha: Float,
        val labelAlpha: Float,
        val expanded: RectF,
        val collapsed: RectF,
        // The label's top-left, relative to the icon's, at rest.
        val labelX: Float,
        val labelY: Float
    ) {
        // In card coordinates, once the morph follows the card.
        val collapsedLocal = RectF()
        val expandedLocal = RectF()
        private var recorded: Drawable? = view.drawable
        private var drawing = FolderDrawing(view.width, view.height, view::draw)
        val labelDrawing = label?.takeIf { it.width > 0 && it.height > 0 }?.let {
            FolderDrawing(it.width, it.height, it::draw)
        }

        // An icon still rendering when the flight began (FolderMemberAdapter
        // binds a placeholder on a cache miss) lands mid-flight: record it
        // once, rather than fly the placeholder and swap at the end.
        fun current(): FolderDrawing {
            if (view.drawable !== recorded) {
                recorded = view.drawable
                drawing.dispose()
                drawing = FolderDrawing(view.width, view.height, view::draw)
            }
            return drawing
        }

        fun dispose() {
            drawing.dispose()
            labelDrawing?.dispose()
        }
    }

    private val sourceDrawing = FolderDrawing(source.width, source.height, source::draw)
    private val frame = RectF()
    private val clip = RectF()
    // Following the card (followCard): its frame at 0 and at rest, and
    // the current one.
    private var following = false
    private val startClipLocal = RectF()
    private val gridLocal = RectF()
    private var originX = 0f
    private var originY = 0f
    private var cardScale = 1f
    var expansion = 1f
        private set
    private var hidden = false

    // How much smaller a member is in its preview slot than in the card.
    val startScale: Float = icons.map { it.collapsed.width() / it.expanded.width() }.average()
        .toFloat().takeIf { !it.isNaN() } ?: 0f

    // Middle of the preview members' places in the open card.
    val expandedCenter: PointF? = icons.takeIf { it.isNotEmpty() }?.let { members ->
        val union = RectF(members.first().expanded)
        members.forEach { union.union(it.expanded) }
        PointF(union.centerX(), union.centerY())
    }

    init {
        icons.forEach {
            it.view.alpha = 0f
            it.label?.alpha = 0f
        }
    }

    // Members then move in the card's own frame, as its children would: the
    // card's scale and travel carry them, and each moves inside it from its
    // preview place to its cell. They stay inside the revealed part at every
    // frame, which interpolates between the same two ends. The card's frame
    // maps card coordinates to root ones as origin + scale * point; at 0 it
    // is (startX, startY, startScale), at rest (restX, restY, 1), and
    // startClip (card coordinates) is the part that covers the plate at 0.
    fun followCard(startX: Float, startY: Float, startScale: Float, restX: Float, restY: Float, startClip: RectF) {
        following = true
        startClipLocal.set(startClip)
        gridLocal.set(gridClip)
        gridLocal.offset(-restX, -restY)
        icons.forEach {
            it.expandedLocal.set(it.expanded)
            it.expandedLocal.offset(-restX, -restY)
            it.collapsedLocal.set(
                (it.collapsed.left - startX) / startScale, (it.collapsed.top - startY) / startScale,
                (it.collapsed.right - startX) / startScale, (it.collapsed.bottom - startY) / startScale
            )
        }
    }

    // The card's frame this time (followCard); ignored otherwise.
    fun show(expansion: Float, originX: Float = 0f, originY: Float = 0f, scale: Float = 1f) {
        val clamped = expansion.coerceIn(0f, 1f)
        this.originX = originX
        this.originY = originY
        cardScale = scale
        if (!hidden && clamped == this.expansion) return
        hidden = false
        this.expansion = clamped
        invalidateSelf()
    }

    // Draws nothing until the next show(): the window's first frame, while
    // the home screen still shows the folder icon itself.
    fun hide() {
        if (hidden) return
        hidden = true
        invalidateSelf()
    }

    fun dispose() {
        root.overlay.remove(this)
        icons.forEach {
            it.view.alpha = it.alpha
            it.label?.alpha = it.labelAlpha
            it.dispose()
        }
        sourceDrawing.dispose()
    }

    override fun draw(canvas: Canvas) {
        if (hidden) return
        // Close to the icon, the icon itself fades in over the members; the
        // card fades out under them over the same stretch (FolderReveal).
        val handoff = ((HANDOFF - expansion) / HANDOFF).coerceIn(0f, 1f)
        if (expansion == 0f) {
            drawSource(canvas, 1f)
            return
        }
        if (icons.isNotEmpty()) {
            if (following) {
                interpolate(startClipLocal, gridLocal, expansion, clip)
                toRoot(clip)
            } else {
                interpolate(target, gridClip, expansion, clip)
            }
            val labelAlpha = ((expansion - LABEL_FROM) / (1f - LABEL_FROM)).coerceIn(0f, 1f)
            canvas.withClip(clip) {
                icons.forEach { member -> drawMember(this, member, labelAlpha) }
            }
        }
        drawSource(canvas, handoff)
    }

    // A label rides with its icon at the icon's scale, fading in over the
    // last part of the way.
    private fun drawMember(canvas: Canvas, member: Member, labelAlpha: Float) {
        if (following) {
            interpolate(member.collapsedLocal, member.expandedLocal, expansion, frame)
            toRoot(frame)
        } else {
            interpolate(member.collapsed, member.expanded, expansion, frame)
        }
        val scaleX = frame.width() / member.view.width
        val scaleY = frame.height() / member.view.height
        canvas.withSave {
            translate(frame.left, frame.top)
            scale(scaleX, scaleY)
            member.current().draw(this)
        }
        val label = member.labelDrawing ?: return
        if (labelAlpha <= 0f) return
        canvas.withSave {
            translate(frame.left + member.labelX * scaleX, frame.top + member.labelY * scaleY)
            scale(scaleX, scaleY)
            label.draw(this, labelAlpha)
        }
    }

    private fun toRoot(rect: RectF) = rect.set(
        originX + cardScale * rect.left, originY + cardScale * rect.top,
        originX + cardScale * rect.right, originY + cardScale * rect.bottom
    )

    private fun drawSource(canvas: Canvas, alpha: Float) {
        if (alpha <= 0f) return
        canvas.withSave {
            translate(target.left, target.top)
            sourceDrawing.draw(this, alpha)
        }
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        // The last share of the way into the icon, where it cross-fades.
        const val HANDOFF = 0.15f
        // Labels are not drawn below this expansion.
        private const val LABEL_FROM = 0.35f

        fun create(
            root: ViewGroup,
            grid: RecyclerView,
            source: ImageView?,
            previewIds: List<String>,
            adapter: FolderMemberAdapter
        ): FolderGridMorph? {
            val image = source?.takeIf { it.width > 0 && it.height > 0 && it.drawable != null } ?: return null
            val drawable = image.drawable
            val folder = (if (drawable is BadgeDrawable) drawable.icon else drawable) as? FolderIconDrawable
            val rootAt = IntArray(2).also(root::getLocationOnScreen)
            val target = boundsInRoot(image, rootAt)
            val icons = if (folder?.gridSide == null) emptyList() else {
                val destinations = previewIds.zip(folder.gridMemberBounds()).associate { (id, slot) ->
                    id to RectF(slot).apply {
                        image.imageMatrix.mapRect(this)
                        offset(target.left + image.paddingLeft, target.top + image.paddingTop)
                    }
                }
                captureMembers(grid, adapter, destinations, rootAt)
            }
            return FolderGridMorph(root, image, target, boundsInRoot(grid, rootAt), icons).also {
                it.setBounds(0, 0, root.width, root.height)
                root.overlay.add(it)
            }
        }

        private fun captureMembers(
            grid: RecyclerView,
            adapter: FolderMemberAdapter,
            destinations: Map<String, RectF>,
            rootAt: IntArray
        ): List<Member> {
            val members = adapter.members
            return (0 until grid.childCount).mapNotNull { index ->
                val tile = grid.getChildAt(index)
                val id = members.getOrNull(grid.getChildAdapterPosition(tile))?.id
                val destination = destinations[id] ?: return@mapNotNull null
                val icon = tile.findViewById<ImageView>(R.id.icon)
                if (icon.width == 0 || icon.height == 0 || tile.alpha == 0f) return@mapNotNull null
                val label = tile.findViewById<View>(R.id.label)?.takeIf { it.visibility == View.VISIBLE }
                val iconBounds = boundsInRoot(icon, rootAt)
                val labelBounds = label?.let { boundsInRoot(it, rootAt) }
                Member(
                    icon, label, icon.alpha, label?.alpha ?: 1f, iconBounds, destination,
                    labelX = labelBounds?.let { it.left - iconBounds.left } ?: 0f,
                    labelY = labelBounds?.let { it.top - iconBounds.top } ?: 0f
                )
            }
        }

        private fun boundsInRoot(view: View, rootAt: IntArray): RectF {
            val at = IntArray(2).also(view::getLocationOnScreen)
            val x = (at[0] - rootAt[0]).toFloat()
            val y = (at[1] - rootAt[1]).toFloat()
            return RectF(x, y, x + view.width, y + view.height)
        }

        private fun interpolate(from: RectF, to: RectF, progress: Float, out: RectF) {
            out.set(
                from.left + (to.left - from.left) * progress,
                from.top + (to.top - from.top) * progress,
                from.right + (to.right - from.right) * progress,
                from.bottom + (to.bottom - from.bottom) * progress
            )
        }
    }
}
