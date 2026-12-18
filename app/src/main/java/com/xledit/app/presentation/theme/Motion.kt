package com.xledit.app.presentation.theme

import android.provider.Settings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

object XleditMotion {
    fun <T> expressiveSpatial(reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) snap()
        else spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)

    fun <T> expressiveEffects(reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) snap()
        else tween(durationMillis = 220)

    fun <T> quickSpring(reducedMotion: Boolean): AnimationSpec<T> =
        if (reducedMotion) snap()
        else spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
}

@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            scale == 0f
        }.getOrDefault(false)
    }
}
