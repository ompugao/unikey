package dev.unikey.ime

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.ImageViewStyle
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi
import dev.unikey.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

data class InlineAutofillState(
    val views: List<View> = emptyList(),
    val generation: Long = 0L,
) {
    val isNotEmpty: Boolean get() = views.isNotEmpty()
}

/**
 * Manages Android 11+ (API 30+) Inline Autofill Suggestions for password managers such as Bitwarden.
 * Handles themed presentation specs, async inflation with stale-generation guarding, and safe cleanup.
 */
class InlineAutofillManager {
    private val generationCounter = AtomicLong(0L)
    private val _state = MutableStateFlow(InlineAutofillState())
    val state: StateFlow<InlineAutofillState> = _state.asStateFlow()

    @Volatile
    private var hasPendingRequest: Boolean = false

    @SuppressLint("RestrictedApi")
    @RequiresApi(Build.VERSION_CODES.R)
    fun createRequest(context: Context): InlineSuggestionsRequest {
        hasPendingRequest = true
        val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val density = context.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()

        val chipBgRes = if (isDark) {
            R.drawable.bg_inline_suggestion_chip_dark
        } else {
            R.drawable.bg_inline_suggestion_chip_light
        }
        val titleColor = if (isDark) Color.parseColor("#F3F4F6") else Color.parseColor("#111827")
        val subtitleColor = if (isDark) Color.parseColor("#9CA3AF") else Color.parseColor("#4B5563")

        val chipIcon = Icon.createWithResource(context, chipBgRes)
        val style = InlineSuggestionUi.newStyleBuilder()
            .setSingleIconChipStyle(
                ViewStyle.Builder()
                    .setBackground(chipIcon)
                    .setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
                    .build()
            )
            .setChipStyle(
                ViewStyle.Builder()
                    .setBackground(chipIcon)
                    .setPadding(dp(10f), dp(2f), dp(10f), dp(2f))
                    .build()
            )
            .setStartIconStyle(
                ImageViewStyle.Builder()
                    .setLayoutMargin(0, 0, dp(4f), 0)
                    .build()
            )
            .setTitleStyle(
                TextViewStyle.Builder()
                    .setTextColor(titleColor)
                    .setTextSize(13f)
                    .setTypeface("sans-serif", Typeface.NORMAL)
                    .build()
            )
            .setSubtitleStyle(
                TextViewStyle.Builder()
                    .setTextColor(subtitleColor)
                    .setTextSize(11f)
                    .build()
            )
            .setEndIconStyle(
                ImageViewStyle.Builder()
                    .setLayoutMargin(dp(4f), 0, 0, 0)
                    .build()
            )
            .build()

        val stylesBundle = UiVersions.newStylesBuilder()
            .addStyle(style)
            .build()

        val minSize = Size(dp(44f), dp(30f))
        val maxSize = Size(dp(260f), dp(34f))
        val spec = InlinePresentationSpec.Builder(minSize, maxSize)
            .setStyle(stylesBundle)
            .build()

        return InlineSuggestionsRequest.Builder(listOf(spec))
            .setMaxSuggestionCount(MAX_SUGGESTIONS)
            .build()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun handleResponse(context: Context, response: InlineSuggestionsResponse): Boolean {
        hasPendingRequest = false
        val suggestions = response.inlineSuggestions
        val gen = generationCounter.incrementAndGet()

        if (suggestions.isEmpty()) {
            _state.value = InlineAutofillState(views = emptyList(), generation = gen)
            return true
        }

        // Order regular credential chips first, pinned vault actions (e.g. "Open Bitwarden") after
        val ordered = suggestions.filterNot { it.info.isPinned } + suggestions.filter { it.info.isPinned }
        val total = ordered.size
        val inflatedSlots = arrayOfNulls<View>(total)
        var completedCount = 0

        val density = context.resources.displayMetrics.density
        val chipHeightPx = (34f * density).roundToInt()
        val maxWidthPx = (260f * density).roundToInt()
        val executor = context.mainExecutor

        ordered.forEachIndexed { index, suggestion ->
            inflateSuggestion(
                context = context,
                suggestion = suggestion,
                chipHeightPx = chipHeightPx,
                fallbackWidthPx = maxWidthPx,
                executor = executor,
            ) { contentView ->
                if (generationCounter.get() != gen) return@inflateSuggestion
                inflatedSlots[index] = contentView
                completedCount++
                val readyViews = inflatedSlots.filterNotNull()
                if (readyViews.isNotEmpty() || completedCount >= total) {
                    _state.value = InlineAutofillState(views = readyViews, generation = gen)
                }
            }
        }
        return true
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun inflateSuggestion(
        context: Context,
        suggestion: InlineSuggestion,
        chipHeightPx: Int,
        fallbackWidthPx: Int,
        executor: java.util.concurrent.Executor,
        callback: (View?) -> Unit,
    ) {
        try {
            suggestion.inflate(
                context,
                Size(ViewGroup.LayoutParams.WRAP_CONTENT, chipHeightPx),
                executor,
                callback,
            )
        } catch (_: Throwable) {
            try {
                suggestion.inflate(
                    context,
                    Size(fallbackWidthPx, chipHeightPx),
                    executor,
                    callback,
                )
            } catch (_: Throwable) {
                callback(null)
            }
        }
    }

    /**
     * Clears stale inline suggestions. When [restarting] is true (e.g. returning from Bitwarden
     * biometric unlock or editor rebind on the same field), preserves currently valid chips.
     */
    fun onStartInputView(restarting: Boolean) {
        if (!restarting && !hasPendingRequest) {
            clear()
        }
    }

    fun clear() {
        hasPendingRequest = false
        val gen = generationCounter.incrementAndGet()
        if (_state.value.views.isNotEmpty()) {
            _state.value = InlineAutofillState(views = emptyList(), generation = gen)
        }
    }

    companion object {
        private const val MAX_SUGGESTIONS = 6
    }
}
