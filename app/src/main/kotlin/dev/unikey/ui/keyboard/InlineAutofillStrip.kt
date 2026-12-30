package dev.unikey.ui.keyboard

import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.inline.InlineContentView
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dev.unikey.ime.InlineAutofillState
import kotlin.math.roundToInt

/**
 * Hosts Android 11+ InlineContentView chips inside a native HorizontalScrollView.
 * Sets setZOrderedOnTop(true) so Bitwarden's SurfaceControl renders ABOVE Compose's opaque
 * CandidateBar background, and clips chips to the scroll viewport on layout/scroll.
 */
@Composable
fun InlineAutofillStrip(
    state: InlineAutofillState,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight(),
        factory = { context ->
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
            HorizontalScrollView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                isFillViewport = true
                clipToPadding = true
                clipChildren = true
                addView(container)
                setOnScrollChangeListener { _, _, _, _, _ ->
                    updateChipClipBounds(this, container)
                }
                addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    updateChipClipBounds(this, container)
                }
                tag = container
            }
        },
        update = { scrollView ->
            val container = scrollView.tag as LinearLayout
            val renderedGen = container.tag as? Long
            if (renderedGen == state.generation) return@AndroidView

            container.removeAllViews()
            val density = scrollView.resources.displayMetrics.density
            val gapPx = (6f * density).roundToInt()
            val defaultHeightPx = (34f * density).roundToInt()

            state.views.forEachIndexed { idx, chipView ->
                (chipView.parent as? ViewGroup)?.removeView(chipView)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && chipView is InlineContentView) {
                    chipView.setZOrderedOnTop(true)
                }
                val existingLp = chipView.layoutParams
                val chipWidth = existingLp?.width?.takeIf { it > 0 } ?: ViewGroup.LayoutParams.WRAP_CONTENT
                val chipHeight = existingLp?.height?.takeIf { it > 0 } ?: defaultHeightPx

                val lp = LinearLayout.LayoutParams(chipWidth, chipHeight).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    if (idx > 0) {
                        marginStart = gapPx
                    }
                }
                container.addView(chipView, lp)
            }
            container.tag = state.generation
            scrollView.scrollTo(0, 0)
            scrollView.post { updateChipClipBounds(scrollView, container) }
        },
    )
}

private fun updateChipClipBounds(scrollView: HorizontalScrollView, container: LinearLayout) {
    val viewportW = scrollView.width
    if (viewportW <= 0) return
    val scrollX = scrollView.scrollX
    for (i in 0 until container.childCount) {
        val child = container.getChildAt(i)
        val w = child.width
        val h = child.height
        if (w <= 0 || h <= 0) continue

        val leftInViewport = child.left - scrollX
        val rightInViewport = child.right - scrollX
        val clipLeft = (0 - leftInViewport).coerceAtLeast(0)
        val clipRight = (w - (rightInViewport - viewportW).coerceAtLeast(0)).coerceAtLeast(clipLeft)

        if (clipLeft >= clipRight) {
            child.visibility = View.INVISIBLE
        } else {
            child.visibility = View.VISIBLE
            child.clipBounds = Rect(clipLeft, 0, clipRight, h)
        }
    }
}
