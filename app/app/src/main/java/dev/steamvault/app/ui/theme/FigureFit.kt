package dev.steamvault.app.ui.theme

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp

/** How far a figure may shrink, largest first. */
private val FIGURE_STEPS = listOf(1f, 0.95f, 0.9f, 0.85f, 0.8f, 0.75f, 0.7f)

/**
 * WP ANDROID-TWIN-NITS-1: [style] for a figure whose number is [value], in
 * [room]. While the number fits, that is [style] itself; a number wider than
 * its tile (four digits and a decimal in the Downloads tiles of a 320dp
 * phone at font 2.0) gets a
 * font size a few steps smaller, so it stays in one piece and only the unit
 * wraps under it. If the smallest step is still too wide the text breaks as
 * before, it is never cut.
 */
@Composable
internal fun vaultFittingFigure(value: String, style: TextStyle, room: Dp): TextStyle {
    val measurer = rememberTextMeasurer()
    val base = LocalTextStyle.current
    // One pixel less: the tiles' widths and insets are rounded to whole pixels.
    val roomPx = with(LocalDensity.current) { room.toPx() } - 1f
    return remember(measurer, value, base, style, roomPx) {
        val step = FIGURE_STEPS.firstOrNull { step ->
            val drawn = base.merge(style.copy(fontSize = style.fontSize * step))
            measurer.measure(value, drawn, softWrap = false, maxLines = 1).size.width <= roomPx
        } ?: FIGURE_STEPS.last()
        if (step == 1f) style else style.copy(fontSize = style.fontSize * step)
    }
}
