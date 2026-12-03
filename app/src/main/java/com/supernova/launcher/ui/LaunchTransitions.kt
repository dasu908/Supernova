package com.supernova.launcher.ui

import android.app.ActivityOptions
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import com.supernova.launcher.R

/** One style-to-resource mapping for both the preview and the launch request. */
object LaunchTransitions {
    data class Resources(val enter: Int, val exit: Int)

    fun resources(style: LaunchAnimation): Resources? = when (style) {
        LaunchAnimation.CIRCLE -> Resources(R.anim.launch_fade_enter, R.anim.launch_fade_exit)
        LaunchAnimation.SLIDE_UP -> Resources(R.anim.launch_slide_up_enter, R.anim.launch_slide_up_exit)
        LaunchAnimation.BLINK -> Resources(R.anim.launch_blink_enter, R.anim.launch_blink_exit)
        LaunchAnimation.SLIDE_LEFT -> Resources(R.anim.launch_slide_left_enter, R.anim.launch_slide_left_exit)
        else -> null
    }

    // Gesture/search launches can have no icon. Keep the selected transition,
    // using the center of the launcher as the origin for icon-based styles.
    fun options(style: LaunchAnimation, source: View, origin: Rect = Rect(0, 0, source.width, source.height)): Bundle? {
        resources(style)?.let {
            return ActivityOptions.makeCustomAnimation(source.context, it.enter, it.exit).toBundle()
        }
        return when (style) {
            LaunchAnimation.SYSTEM -> null
            LaunchAnimation.REVEAL -> ActivityOptions.makeClipRevealAnimation(
                source, origin.left, origin.top, origin.width(), origin.height()
            ).toBundle()
            LaunchAnimation.ADAPTIVE_ICON, LaunchAnimation.ZOOM -> ActivityOptions.makeScaleUpAnimation(
                source, origin.left, origin.top, origin.width(), origin.height()
            ).toBundle()
            else -> error("Missing animation resources for $style")
        }
    }

    fun centerOrigin(source: View): Rect = Rect(
        source.width / 2, source.height / 2, source.width / 2 + 1, source.height / 2 + 1
    )
}
