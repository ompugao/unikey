package dev.unikey.ui.keyboard

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

@Immutable
data class HapticDiagnostics(
    val hasVibrator: Boolean,
    val isPowerSaveMode: Boolean,
    val systemTouchHapticsEnabled: Boolean,
)

/**
 * Android IME haptic feedback controller.
 * - System mode (default, same channel as Gboard on Android 14/15/16):
 *   Uses View.performHapticFeedback(KEYBOARD_TAP / CLOCK_TICK / LONG_PRESS), which routes
 *   directly through Android's keyboard vibration channel and works reliably inside InputMethodService.
 * - Custom mode:
 *   Drives Vibrator/VibratorManager with user-chosen millisecond duration and amplitude.
 */
@Immutable
class KeyHaptics(
    private val vibrator: Vibrator?,
    private val view: View?,
    val enabled: Boolean,
    val useSystemHaptics: Boolean,
    val baseDurationMs: Int,
) {
    fun keyTap() {
        if (!enabled) return
        if (useSystemHaptics) {
            if (performViewHaptic(HapticFeedbackConstants.KEYBOARD_TAP)) return
        }
        vibrateCustom(durationMs = baseDurationMs, amplitude = 180)
    }

    fun cursorTick() {
        if (!enabled) return
        if (useSystemHaptics) {
            if (performViewHaptic(HapticFeedbackConstants.CLOCK_TICK)) return
        }
        vibrateCustom(durationMs = (baseDurationMs * 0.65f).toInt().coerceAtLeast(6), amplitude = 110)
    }

    fun swipeClearArmed() {
        if (!enabled) return
        if (useSystemHaptics) {
            if (performViewHaptic(HapticFeedbackConstants.LONG_PRESS)) return
        }
        vibrateCustom(durationMs = (baseDurationMs * 1.8f).toInt().coerceAtMost(50), amplitude = 235)
    }

    fun testSystemKeyboardTap(): Boolean = performViewHaptic(HapticFeedbackConstants.KEYBOARD_TAP)

    fun testCustomPulse(durationMs: Int = baseDurationMs) {
        vibrateCustom(durationMs = durationMs.coerceIn(6, 60), amplitude = 220)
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

    private fun vibrateCustom(durationMs: Int, amplitude: Int) {
        val vib = vibrator
        if (vib != null && vib.hasVibrator()) {
            try {
                val safeAmp = if (vib.hasAmplitudeControl()) {
                    amplitude.coerceIn(1, 255)
                } else {
                    VibrationEffect.DEFAULT_AMPLITUDE
                }
                val effect = VibrationEffect.createOneShot(durationMs.toLong().coerceAtLeast(6L), safeAmp)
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
                // Fall through to View haptic feedback
            }
        }
        performViewHaptic(HapticFeedbackConstants.KEYBOARD_TAP)
    }
}

val LocalKeyHaptics = staticCompositionLocalOf {
    KeyHaptics(
        vibrator = null,
        view = null,
        enabled = false,
        useSystemHaptics = true,
        baseDurationMs = 20,
    )
}

@Composable
fun rememberKeyHaptics(
    enabled: Boolean,
    useSystemHaptics: Boolean,
    durationMs: Int,
): KeyHaptics {
    val context = LocalContext.current
    val view = LocalView.current
    val vibrator = remember(context) { resolveVibrator(context) }
    return remember(vibrator, view, enabled, useSystemHaptics, durationMs) {
        KeyHaptics(
            vibrator = vibrator,
            view = view,
            enabled = enabled,
            useSystemHaptics = useSystemHaptics,
            baseDurationMs = durationMs,
        )
    }
}

fun readHapticDiagnostics(context: Context): HapticDiagnostics {
    val vibrator = resolveVibrator(context)
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val touchEnabled = try {
        Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0
    } catch (_: Throwable) {
        true
    }
    return HapticDiagnostics(
        hasVibrator = vibrator?.hasVibrator() == true,
        isPowerSaveMode = pm?.isPowerSaveMode == true,
        systemTouchHapticsEnabled = touchEnabled,
    )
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
