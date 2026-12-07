package com.machiav3lli.backup.ui.compose.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween

/**
 * Solina motion tokens.
 *
 * One speed for a screen change: 300ms. The old 600ms pager slide felt like the
 * app was thinking; anything above ~300ms reads as lag on a mid-range phone.
 */
object Motion {
    const val ScreenMs = 300

    /** Pager/tab/page transitions. */
    fun <T> screen(): TweenSpec<T> = tween(ScreenMs, easing = FastOutSlowInEasing)
}
