package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Fits a single line to its measured width. Values can stay readable by scrolling at the minimum size. */
@Composable
internal fun SingleLineText(
    text: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 14.sp,
    minFontSize: TextUnit = 10.sp,
    fontWeight: FontWeight? = null,
    color: Color = LocalContentColor.current,
    style: TextStyle = LocalTextStyle.current,
    scrollIfNeeded: Boolean = false
) {
    val line = remember(text) { text.replace(Regex("[\\r\\n\\u2028\\u2029]+"), " ") }
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val minimum = minOf(minFontSize.value, fontSize.value)
        val base = style.copy(fontWeight = fontWeight ?: style.fontWeight)
        fun fits(size: Float): Boolean = !constraints.hasBoundedWidth ||
            measurer.measure(
                line,
                style = base.copy(fontSize = size.sp),
                softWrap = false,
                maxLines = 1
            ).size.width <= constraints.maxWidth

        var chosen = fontSize.value
        val needsScroll = if (fits(chosen)) {
            false
        } else if (!fits(minimum)) {
            chosen = minimum
            scrollIfNeeded
        } else {
            var low = minimum
            var high = chosen
            while (high - low > 0.25f) {
                val middle = (low + high) / 2f
                if (fits(middle)) low = middle else high = middle
            }
            chosen = low
            false
        }

        Text(
            text = line,
            modifier = if (needsScroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
            color = color,
            style = base.copy(fontSize = chosen.sp),
            softWrap = false,
            maxLines = 1,
            overflow = if (needsScroll) TextOverflow.Clip else TextOverflow.Ellipsis
        )
    }
}
