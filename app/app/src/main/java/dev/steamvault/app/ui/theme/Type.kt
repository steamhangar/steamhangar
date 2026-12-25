package dev.steamvault.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Typography basics (WP 4b.1).
 *
 * The mockup's type stack (mockup-notes.md "Type") is a CSS font-family
 * fallback list with no bundled webfont: Roboto for UI text, Roboto
 * Condensed for capsule art titles, Roboto Mono for numbers/ids/paths.
 * Roboto ships as the Android system font on every device this app targets
 * (minSdk 26), so [FontFamily.Default] already renders as Roboto with no
 * bundled font files needed. Condensed and Mono variants are NOT bundled in
 * this WP (no capsule/library UI exists yet) — [FontFamily.Monospace] is
 * used as the interim numeric/id family; a real Roboto Condensed/Mono
 * asset pair is a follow-up WP (4b.4 library grid) if the system fallback
 * proves visually insufficient.
 */
val VaultTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 22.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
    ),
)

// WP ANDROID-TWIN-DETAIL-1a: the web kit's type roles that no Material role
// matches, px = sp (they grow with the system font size). None of them has a
// line height: Compose keeps the font's own for a single line, and a wrapped
// label stays readable at a large font. WebSurfaceTwinTest pins them against
// web/css.

/** Section label, web `.kit .sec` (--fs-2, 500, --dim): sentence case, no tracking (DESIGN.md "Case"). */
val VaultSectionLabelStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Medium,
    fontSize = 12.sp,
    color = VaultColors.Dim,
)

/** The key label over a figure, web `.kit .tile .k` and `.kit .ccard .stats .k` (--fs-1, 500, --dim). */
val VaultTileKeyStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Medium,
    fontSize = 11.sp,
    color = VaultColors.Dim,
)

/** A tile's figure, web `.kit .tile .v` (--fs-6, 500, -.3px tracking, tabular figures); it takes the text colour. */
val VaultTileValueStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Medium,
    fontSize = 24.sp,
    letterSpacing = (-0.3).sp,
    fontFeatureSettings = "tnum",
)

/** A Clients card figure, web `.kit .ccard .stats .v` (--fs-5, 500, tabular figures); it takes the text colour. */
val VaultStatValueStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Medium,
    fontSize = 18.sp,
    fontFeatureSettings = "tnum",
)

/** The unit inside a figure, web `.v small` (--fs-2, --dim, no tracking; it keeps the figure's weight). */
val VaultTileUnitStyle = SpanStyle(fontSize = 12.sp, color = VaultColors.Dim, letterSpacing = 0.sp)

/** The note under a figure, web `.kit .tile .n` (--fs-2, --dim). */
val VaultTileNoteStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Normal,
    fontSize = 12.sp,
    color = VaultColors.Dim,
)

/** Toast text, web `.toast` (12.5px); the colour is the toast's content colour. */
val VaultToastTextStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Normal,
    fontSize = 12.5.sp,
)

/** Monospace style for numbers/ids/paths — mockup's `--mono` role. */
val VaultMonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 13.sp,
)
