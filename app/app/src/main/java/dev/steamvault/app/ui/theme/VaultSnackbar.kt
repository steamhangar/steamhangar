package dev.steamvault.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Toast corners, web `.toast{ border-radius:var(--r-m) }` (12px). */
val VaultToastShape: Shape = RoundedCornerShape(12.dp)

/** Toast padding on every side, web `.toast{ padding:var(--sp-3) }` (12px). */
val VaultToastPadding: Dp = 12.dp

/** Gap between the key line and the text, web `.toast{ gap:var(--sp-2) }` (8px). */
val VaultToastGap: Dp = 8.dp

/** Widest toast, web `.toast{ max-width:min(480px, calc(100% - var(--sp-7))) }`. */
val VaultToastMaxWidth: Dp = 480.dp

/** Narrowest toast, web `.toast{ min-width:220px }`. */
val VaultToastMinWidth: Dp = 220.dp

/**
 * Space around a page's toast. Sides: half of the web's
 * `max-width: ... calc(100% - var(--sp-7))` (32px). Below: `.toast{
 * bottom:calc(var(--nav-h) + var(--sp-4) + ...) }` (16px over the nav bar).
 */
val VaultToastMargin: Dp = 16.dp

/** The visible toast inside the width it was offered, for the size tests. */
internal const val TOAST_BOX_TAG = "toast-box"

/**
 * The app's toast, twin of the web `.toast` (theme.css), WP ANDROID-SHEET-BG-1:
 * the ground is the theme's `inverseSurface` (--raised-2) with
 * `inverseOnSurface` text (--text); this adds the `1px solid var(--line)`
 * edge and the 3px leading key line (`.toast-key`, --accent), which a warn
 * toast swaps to --stale (`.toast.warn .toast-key`): "pay attention", never
 * "failed" (the Library's paused-dedupe toast, LibraryScreen.kt). The key
 * stretches to the text's height like `align-self:stretch`.
 *
 * WP SNACKBAR-LIVE-1: every toast is a polite live region, so TalkBack reads
 * it when it appears (Detail, Downloads, Library, Clients); call sites add
 * no live region of their own.
 *
 * WP ANDROID-TWIN-DETAIL-1a: a Surface with the Snackbar's colours and
 * elevation instead of material3's Snackbar, which fixes its own 16dp side
 * padding and 48dp height; the web toast has 12px on every side and 12.5px
 * text. The toast has no action, so nothing in it needs a touch target; an
 * action added later must bring its own 48dp one.
 *
 * The toast takes the width it is offered and centres a box in it, like the
 * web's `left:50%`. The box is as wide as its text, but at least
 * [VaultToastMinWidth] and at most [VaultToastMaxWidth]
 * (ANDROID-TWIN-NITS-1). `wrapContentWidth` drops the incoming minimum width
 * first; without it `widthIn` would lose against a `fillMaxWidth`. The pages
 * pass [VaultToastMargin]; the detail sheet's toast sits inside the sheet's
 * own side padding instead.
 */
@Composable
fun VaultSnackbar(message: String, modifier: Modifier = Modifier, warn: Boolean = false) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentWidth()
            .widthIn(min = VaultToastMinWidth, max = VaultToastMaxWidth)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .border(1.dp, VaultColors.Line, VaultToastShape),
        shape = VaultToastShape,
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.testTag(TOAST_BOX_TAG).padding(VaultToastPadding).height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(if (warn) VaultColors.StatusStale else VaultColors.Accent, RoundedCornerShape(percent = 50)),
            )
            Spacer(modifier = Modifier.width(VaultToastGap))
            Text(message, style = VaultToastTextStyle, modifier = Modifier.weight(1f, fill = false))
        }
    }
}
