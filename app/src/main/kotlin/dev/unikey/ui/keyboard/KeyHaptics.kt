package dev.unikey.ui.keyboard

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

/**
 * Reliable Android IME haptic feedback controller using Vibrator/VibratorManager directly
 * (with KEYBOARD_TAP fallback), so tactile feedback works consistently inside InputMethodService.
 */
@Immutable
class KeyHaptics(
    private val vibrator: Vibrator?,
    private val view: View?,
    val enabled: Boolean,
    val baseDurationMs: Int,
) {
    fun keyTap() {
        if (!enabled) return
        vibratePulse(durationMs = baseDurationMs, amplitude = 160)
    }

    fun cursorTick() {
        if (!enabled) return
        vibratePulse(durationMs = (baseDurationMs * 0.65f).toInt().coerceAtLeast(5), amplitude = 100)
    }

    fun swipeClearArmed() {
        if (!enabled) return
        vibratePulse(durationMs = (baseDurationMs * 1.7f).toInt().coerceAtMost(45), amplitude = 225)
    }

    fun preview(durationMs: Int) {
        vibratePulse(durationMs = durationMs.coerceIn(6, 35), amplitude = 160)
    }

    private fun vibratePulse(durationMs: Int, amplitude: Int) {
        val vib = vibrator
        if (vib != null && vib.hasVibrator()) {
            try {
                val safeAmp = if (vib.hasAmplitudeControl()) {
                    amplitude.coerceIn(1, 255)
                } else {
                    VibrationEffect.DEFAULT_AMPLITUDE
                }
                val effect = VibrationEffect.createOneShot(durationMs.toLong().coerceAtLeast(5L), safeAmp)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val attrs = VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_TOUCH)
                        .build()
                    vib.vibrate(effect, attrs)
                } else {
                    @Suppress("DEPRECATION")
                    vib.vibrate(effect)
                }
                return
            } catch (_: Throwable) {
                // Fall through to View haptic feedback
            }
        }
        view?.performHapticFeedback(
            HapticFeedbackConstants.KEYBOARD_TAP,
            HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING,
        )
    }
}

val LocalKeyHaptics = staticCompositionLocalOf {
    KeyHaptics(vibrator = null, view = null, enabled = false, baseDurationMs = 14)
}

@Composable
fun rememberKeyHaptics(enabled: Boolean, durationMs: Int): KeyHaptics {
    val context = LocalContext.current
    val view = LocalView.current
    val vibrator = remember(context) { resolveVibrator(context) }
    return remember(vibrator, view, enabled, durationMs) {
        KeyHaptics(
            vibrator = vibrator,
            view = view,
            enabled = enabled,
            baseDurationMs = durationMs,
        )
    }
}

private fun resolveVibrator(context: Context): Vibrator? = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        vm?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
} catch (_: Throwable) {
    null
}
