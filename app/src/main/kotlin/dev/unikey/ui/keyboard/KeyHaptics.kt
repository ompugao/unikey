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
import dev.unikey.data.HapticLevel

/**
 * Simple 4-level haptic controller:
 * - OFF: disabled
 * - LIGHT: Android standard KEYBOARD_TAP
 * - MEDIUM: Direct Vibrator short pulse (14ms)
 * - STRONG: Direct Vibrator firm pulse (28ms)
 */
@Immutable
class KeyHaptics(
    private val vibrator: Vibrator?,
    private val view: View?,
    val level: HapticLevel,
) {
    fun keyTap() = triggerForLevel(level)

    fun cursorTick() {
        when (level) {
            HapticLevel.OFF -> Unit
            HapticLevel.LIGHT -> performViewHaptic(HapticFeedbackConstants.CLOCK_TICK)
            HapticLevel.MEDIUM -> vibrateDirect(durationMs = 8, amplitude = 110)
            HapticLevel.STRONG -> vibrateDirect(durationMs = 14, amplitude = 160)
        }
    }

    fun swipeClearArmed() {
        when (level) {
            HapticLevel.OFF -> Unit
            HapticLevel.LIGHT -> performViewHaptic(HapticFeedbackConstants.LONG_PRESS)
            HapticLevel.MEDIUM -> vibrateDirect(durationMs = 24, amplitude = 200)
            HapticLevel.STRONG -> vibrateDirect(durationMs = 40, amplitude = 250)
        }
    }

    fun preview(targetLevel: HapticLevel) = triggerForLevel(targetLevel)

    private fun triggerForLevel(target: HapticLevel) {
        when (target) {
            HapticLevel.OFF -> Unit
            HapticLevel.LIGHT -> {
                if (!performViewHaptic(HapticFeedbackConstants.KEYBOARD_TAP)) {
                    vibrateDirect(durationMs = 10, amplitude = 120)
                }
            }
            HapticLevel.MEDIUM -> vibrateDirect(durationMs = 14, amplitude = 175)
            HapticLevel.STRONG -> vibrateDirect(durationMs = 28, amplitude = 240)
        }
    }

    private fun performViewHaptic(constant: Int): Boolean {
        val v = view ?: return false
        return try {
            v.isHapticFeedbackEnabled = true
            @Suppress("DEPRECATION")
            v.performHapticFeedback(
                constant,
                HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING or
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
            )
        } catch (_: Throwable) {
            false
        }
    }

    private fun vibrateDirect(durationMs: Int, amplitude: Int) {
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
                        .setUsage(VibrationAttributes.USAGE_HARDWARE_FEEDBACK)
                        .build()
                    vib.vibrate(effect, attrs)
                } else {
                    @Suppress("DEPRECATION")
                    vib.vibrate(effect)
                }
                return
            } catch (_: Throwable) {
                // Fall back to standard View haptic
            }
        }
        performViewHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
    }
}

val LocalKeyHaptics = staticCompositionLocalOf {
    KeyHaptics(vibrator = null, view = null, level = HapticLevel.OFF)
}

@Composable
fun rememberKeyHaptics(level: HapticLevel): KeyHaptics {
    val context = LocalContext.current
    val view = LocalView.current
    val vibrator = remember(context) { resolveVibrator(context) }
    return remember(vibrator, view, level) {
        KeyHaptics(vibrator = vibrator, view = view, level = level)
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
