package dev.steamvault.app.ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.steamvault.app.ui.downloads.heroTileNotesShown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * WP ANDROID-SHEET-BG-1 (operator decision): the bottom bar and its
 * Downloads pip, the Downloads / Clients cards (incl. the bypass gradient)
 * and the filter chips are exact web twins, through the call-site helpers
 * in ControlColors.kt.
 *
 * Two halves, both LITERAL (docs/learnings/android.md):
 * - the web rules the helpers copy, read from web/css (relative to the
 *   module directory `app/app`, as DesignTokensContractTest reads
 *   docs/design/tokens.json);
 * - the Android values those helpers produce, as ARGB hex.
 *
 * When a web check fails, one of two edits applies, and the message names
 * both: VALUE drift (the web changed a colour) -> change the helper in
 * ControlColors.kt and both literals here; GRAMMAR drift (the rule moved
 * into a selector list or a media block, or a shorthand was split) -> widen
 * [rule] instead. [rule] reads only top-level rules whose selector starts a
 * line exactly as given, merging repeats in source order.
 */
class WebSurfaceTwinTest {

    private fun read(path: String): String {
        val file = File(path)
        check(file.exists()) { "expected a file at ${file.absolutePath}" }
        return file.readText(Charsets.UTF_8)
    }

    private val appCss by lazy { read("../../web/css/app.css") }
    private val kitCss by lazy { read("../../web/css/kit.css") }
    private val themeCss by lazy { read("../../web/css/theme.css") }

    /** Declarations of the top-level rule(s) `selector{ ... }` in [css], comments stripped. */
    private fun rule(css: String, selector: String): Map<String, String> {
        val code = css.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        val blocks = Regex("(?m)^" + Regex.escape(selector) + "\\s*\\{([^}]*)\\}").findAll(code).toList()
        assertTrue(
            "no top-level `$selector{` rule found: the web renamed the selector (rename it here and in the helper's " +
                "KDoc) or moved it into a selector list / media block (GRAMMAR drift: widen WebSurfaceTwinTest.rule)",
            blocks.isNotEmpty(),
        )
        val decls = linkedMapOf<String, String>()
        for (block in blocks) {
            for (decl in block.groupValues[1].split(';')) {
                val colon = decl.indexOf(':')
                if (colon > 0) decls[decl.substring(0, colon).trim()] = decl.substring(colon + 1).trim().replace(Regex("\\s+"), " ")
            }
        }
        return decls
    }

    private fun assertDecl(css: String, file: String, selector: String, property: String, expected: String, helper: String) {
        val actual = rule(css, selector)[property]
        // Most helpers live in ControlColors.kt; the others name their file.
        val where = if (helper.contains(".kt")) helper else "$helper in ControlColors.kt"
        assertEquals(
            "web/css/$file `$selector{ $property }` is no longer `$expected`. VALUE drift: change $where " +
                "and the literals in WebSurfaceTwinTest. GRAMMAR drift: widen WebSurfaceTwinTest.rule",
            expected,
            actual,
        )
    }

    @Test
    fun `the web rules the twin helpers copy are unchanged`() {
        // Bottom bar: VaultNavBarContainer, vaultNavBarTopBorder, vaultNavBarItemColors.
        assertDecl(appCss, "app.css", ".nav", "background", "color-mix(in srgb, var(--bg) 96%, transparent)", "VaultNavBarContainer")
        assertDecl(appCss, "app.css", ".nav", "border-top", "1px solid var(--line-soft)", "vaultNavBarTopBorder")
        assertDecl(appCss, "app.css", ".nav-btn", "color", "var(--dim-2)", "vaultNavBarItemColors (unselected)")
        assertDecl(appCss, "app.css", ".nav-btn[aria-current=\"page\"]", "color", "var(--accent)", "vaultNavBarItemColors (selected)")
        assertEquals(
            "web `.nav-btn[aria-current=\"page\"]` now paints a background: VALUE drift -> give vaultNavBarItemColors an " +
                "indicatorColor to match (it is transparent)",
            null,
            rule(appCss, ".nav-btn[aria-current=\"page\"]")["background"],
        )
        // Downloads job card: vaultJobCardColors, vaultJobCardBorder.
        assertDecl(kitCss, "kit.css", ".kit .job", "background", "var(--raised)", "vaultJobCardColors")
        assertDecl(kitCss, "kit.css", ".kit .job", "border", "1px solid color-mix(in srgb, var(--run) 40%, var(--line))", "vaultJobCardBorder")
        assertDecl(kitCss, "kit.css", ".kit .job.held", "border-color", "var(--line-soft)", "vaultJobCardBorder (held)")
        // Clients sheet row and History failure hint: vaultPanelCardColors, vaultPanelCardBorder.
        assertDecl(appCss, "app.css", ".jobcard", "background", "var(--surface)", "vaultPanelCardColors")
        assertDecl(appCss, "app.css", ".jobcard", "border", "1px solid var(--line-soft)", "vaultPanelCardBorder")
        assertDecl(appCss, "app.css", ".jobcard.bypass", "border-color", "color-mix(in srgb, var(--stale) 35%, transparent)", "vaultPanelCardBorder (bypass)")
        assertDecl(kitCss, "kit.css", ".kit .hpanel", "background", "var(--surface)", "vaultPanelCardColors")
        assertDecl(kitCss, "kit.css", ".kit .hpanel", "border", "1px solid var(--line-soft)", "vaultPanelCardBorder")
        // Selected filter chip: vaultFilterChipColors, VaultFilterChipSelectedFill, vaultFilterChipBorder.
        val pressed = ".kit .fchip[aria-pressed=\"true\"]"
        assertDecl(kitCss, "kit.css", pressed, "background", "color-mix(in srgb, var(--accent) 10%, var(--surface))", "VaultFilterChipSelectedFill")
        assertDecl(kitCss, "kit.css", pressed, "color", "var(--accent)", "vaultFilterChipColors (selected label)")
        assertDecl(kitCss, "kit.css", pressed, "border-color", "var(--accent)", "vaultFilterChipBorder")
        // The pressed chip's count (operator decision: accent on both sides).
        assertDecl(kitCss, "kit.css", "$pressed b", "color", "var(--accent)", "vaultFilterChipColors (count = selected label colour)")
        // Unselected filter chip: vaultFilterChipColors, vaultFilterChipBorder.
        assertDecl(kitCss, "kit.css", ".kit .fchip", "background", "var(--surface)", "vaultFilterChipColors (containerColor)")
        assertDecl(kitCss, "kit.css", ".kit .fchip", "color", "var(--dim)", "vaultFilterChipColors (labelColor)")
        assertDecl(kitCss, "kit.css", ".kit .fchip", "border", "1px solid var(--line-soft)", "vaultFilterChipBorder (borderColor)")
        // Bypassing Clients sheet row: VaultBypassCardStops / VaultBypassCardGround.
        assertDecl(
            appCss, "app.css", ".jobcard.bypass", "background",
            "linear-gradient(180deg,color-mix(in srgb, var(--stale) 7%, transparent),var(--surface))", "VaultBypassCardStops",
        )
        // Downloads nav pip: the Badge in BottomNavBar.kt.
        assertDecl(appCss, "app.css", ".nav-pip", "background", "var(--run)", "BottomNavBar.kt NavPip (containerColor StatusRun)")
        assertDecl(appCss, "app.css", ".nav-pip", "color", "#08120F", "BottomNavBar.kt NavPip (contentColor StatusIconInk)")
        assertDecl(appCss, "app.css", ".nav-pip", "font-weight", "700", "BottomNavBar.kt NavPip (fontWeight)")
        assertDecl(appCss, "app.css", ".nav-pip", "font-family", "var(--mono)", "BottomNavBar.kt NavPip (fontFamily)")
        // Clients screen card: ClientCard's Surface colour, vaultClientCardBorder.
        assertDecl(kitCss, "kit.css", ".kit .ccard", "background", "var(--surface)", "ClientCardViews.kt ClientCard (Surface color)")
        assertDecl(kitCss, "kit.css", ".kit .ccard", "border", "1px solid var(--line-soft)", "vaultClientCardBorder")
        assertDecl(kitCss, "kit.css", ".kit .ccard.warn", "border-color", "color-mix(in srgb, var(--stale) 45%, var(--line))", "vaultClientCardBorder (warn)")
        assertDecl(kitCss, "kit.css", ".kit .ccard", "border-radius", "var(--r-l)", "ClientCardViews.kt CardShape (18dp)")
        assertDecl(kitCss, "kit.css", ".kit .ccard", "padding", "18px var(--sp-5)", "vaultClientCardPadding (wide: 18 x 20)")
        assertDecl(kitCss, "kit.css", ".kit .ccard", "gap", "var(--sp-5) var(--sp-7)", "vaultClientCardZoneGap (wide: row gap 20)")
        // The phone case lives in a container query, which rule() does not read.
        val query = kitCss.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("\\s+"), " ")
        val at = query.indexOf("@container (max-width: 460px){")
        assertTrue(
            "kit.css `@container (max-width: 460px){ .kit .ccard{ padding:14px; } }` changed. VALUE drift (width or " +
                "padding): change vaultClientCardPadding and WebSurfaceTwinTest. GRAMMAR drift: widen this lookup",
            at >= 0 && query.substring(at, minOf(query.length, at + 120)).contains(".kit .ccard{ padding:14px; }"),
        )
        val stackedAt = query.indexOf("@container (width < 806px){")
        assertTrue(
            "kit.css `@container (width < 806px){ .kit .ccard{ grid-template-columns:1fr; gap:var(--sp-4); } }` changed. " +
                "VALUE drift (width or gap): change VaultClientCardThreeColumnsFrom, vaultClientCardZoneGap and WebSurfaceTwinTest. GRAMMAR drift: widen this lookup",
            stackedAt >= 0 && query.substring(stackedAt, minOf(query.length, stackedAt + 120)).contains(".kit .ccard{ grid-template-columns:1fr; gap:var(--sp-4); }"),
        )
    }

    @Test
    fun `the web rules of menus, dialogs, sheets, toasts, the switch, the command box and tiles are unchanged`() {
        // Menu: theme surfaceContainer (Raised2) and vaultMenuBorder.
        assertDecl(appCss, "app.css", ".pop", "background", "var(--raised-2)", "Theme.kt surfaceContainer")
        assertDecl(appCss, "app.css", ".pop", "border", "1px solid var(--line)", "vaultMenuBorder")
        // Dialog: theme surfaceContainerHigh (Raised), VaultDialogShape, vaultDialogBorder.
        assertDecl(appCss, "app.css", ".dialog", "background", "var(--raised)", "Theme.kt surfaceContainerHigh")
        assertDecl(appCss, "app.css", ".dialog", "border", "1px solid var(--line)", "vaultDialogBorder")
        assertDecl(appCss, "app.css", ".dialog", "border-radius", "var(--r-l)", "VaultDialogShape (18dp)")
        // Sheet: VaultScrim and VaultSheetDragHandle.
        assertDecl(appCss, "app.css", ".sheet-backdrop", "background", "color-mix(in srgb, var(--bg) 62%, transparent)", "VaultScrim")
        assertDecl(appCss, "app.css", ".sheet .grab", "width", "38px", "VaultSheetDragHandle (width)")
        assertDecl(appCss, "app.css", ".sheet .grab", "height", "4px", "VaultSheetDragHandle (height)")
        assertDecl(appCss, "app.css", ".sheet .grab", "background", "var(--line)", "VaultSheetDragHandle (color)")
        // Toast: VaultSnackbar (ground = theme inverseSurface / inverseOnSurface).
        assertDecl(themeCss, "theme.css", ".toast", "background", "var(--raised-2)", "Theme.kt inverseSurface")
        assertDecl(themeCss, "theme.css", ".toast", "color", "var(--text)", "Theme.kt inverseOnSurface")
        assertDecl(themeCss, "theme.css", ".toast", "border", "1px solid var(--line)", "VaultSnackbar.kt VaultSnackbar (border)")
        assertDecl(themeCss, "theme.css", ".toast", "border-radius", "var(--r-m)", "VaultSnackbar.kt VaultToastShape (12dp)")
        assertDecl(themeCss, "theme.css", ".toast-key", "width", "3px", "VaultSnackbar.kt VaultSnackbar (key width)")
        assertDecl(themeCss, "theme.css", ".toast-key", "background", "var(--accent)", "VaultSnackbar.kt VaultSnackbar (key)")
        assertDecl(themeCss, "theme.css", ".toast.warn .toast-key", "background", "var(--stale)", "VaultSnackbar.kt VaultSnackbar (warn key)")
        // Switch: vaultSwitchColors.
        val sw = ".kit.view-settings .sw"
        assertDecl(kitCss, "kit.css", sw, "background", "var(--raised-2)", "vaultSwitchColors (uncheckedTrackColor)")
        assertDecl(kitCss, "kit.css", sw, "border", "1px solid var(--line-strong)", "vaultSwitchColors (uncheckedBorderColor)")
        assertDecl(kitCss, "kit.css", "$sw::after", "background", "var(--dim)", "vaultSwitchColors (uncheckedThumbColor)")
        assertDecl(kitCss, "kit.css", "$sw[aria-checked=\"true\"]", "background", "var(--accent-glow)", "vaultSwitchColors (checkedTrackColor)")
        assertDecl(kitCss, "kit.css", "$sw[aria-checked=\"true\"]", "border-color", "var(--accent)", "vaultSwitchColors (checkedBorderColor)")
        assertDecl(kitCss, "kit.css", "$sw[aria-checked=\"true\"]::after", "background", "var(--accent)", "vaultSwitchColors (checkedThumbColor)")
        // Failure-hint command box: vaultCommandBox.
        assertDecl(kitCss, "kit.css", ".kit .hpanel .cmd", "background", "var(--bg)", "vaultCommandBox (background)")
        assertDecl(kitCss, "kit.css", ".kit .hpanel .cmd", "border", "1px solid var(--line)", "vaultCommandBox (border)")
        assertDecl(kitCss, "kit.css", ".kit .hpanel .cmd", "border-radius", "var(--r-s)", "vaultCommandBox (8dp corners)")
        assertDecl(kitCss, "kit.css", ".kit .hpanel .cmd", "padding", "var(--sp-2) 10px", "vaultCommandBox (8 x 10 padding)")
        // Figure tiles (Clients summary, Settings storage balance): VaultTileShape, vaultTileBorderColor.
        assertDecl(kitCss, "kit.css", ".kit .tile", "background", "var(--surface)", "the tile backgrounds (Surface) in ClientCardViews.kt and SettingsScreen.kt")
        assertDecl(kitCss, "kit.css", ".kit .tile", "border", "1px solid var(--line-soft)", "vaultTileBorderColor")
        assertDecl(kitCss, "kit.css", ".kit .tile", "border-radius", "var(--r-m)", "VaultTileShape (12dp)")
        assertDecl(kitCss, "kit.css", ".kit .tile", "padding", "14px var(--sp-4)", "VaultTilePadding (14 x 16)")
        assertDecl(kitCss, "kit.css", ".kit .tile.hi", "border-color", "color-mix(in srgb, var(--stale) 55%, var(--line))", "vaultTileBorderColor (hi)")
        assertEquals(
            "web `.kit .tile .v` now has a colour: VALUE drift -> the Settings tile value is Text on every tile",
            null,
            rule(kitCss, ".kit .tile .v")["color"],
        )
    }

    @Test
    fun `the web type roles of tiles and section labels, the toast and the nav pip are unchanged`() {
        // WP ANDROID-TWIN-DETAIL-1a. The tokens the rules below use.
        for ((token, px) in listOf("--fs-1" to "11px", "--fs-2" to "12px", "--fs-5" to "18px", "--fs-6" to "24px", "--sp-1" to "4px", "--sp-2" to "8px", "--sp-3" to "12px", "--sp-4" to "16px", "--sp-6" to "24px")) {
            assertDecl(themeCss, "theme.css", ":root", token, px, "the Type.kt styles, VaultSnackbar.kt paddings, ControlColors.kt VaultTileGap or BottomNavBar.kt NavPip")
        }
        assertDecl(kitCss, "kit.css", ".kit .sec", "font", "500 var(--fs-2)/1 var(--ui)", "Type.kt VaultSectionLabelStyle")
        assertDecl(kitCss, "kit.css", ".kit .sec", "color", "var(--dim)", "Type.kt VaultSectionLabelStyle")
        for (key in listOf(".kit .tile .k", ".kit .ccard .stats .k")) {
            assertDecl(kitCss, "kit.css", key, "font", "500 var(--fs-1)/1 var(--ui)", "Type.kt VaultTileKeyStyle")
            assertDecl(kitCss, "kit.css", key, "color", "var(--dim)", "Type.kt VaultTileKeyStyle")
        }
        for (label in listOf(".kit .sec", ".kit .tile .k", ".kit .ccard .stats .k")) {
            for (property in listOf("text-transform", "letter-spacing")) {
                assertEquals("web `$label` now has `$property` (labels are sentence case, DESIGN.md \"Case\")", null, rule(kitCss, label)[property])
            }
        }
        assertDecl(kitCss, "kit.css", ".kit .tile .v", "font", "500 var(--fs-6)/1.1 var(--ui)", "Type.kt VaultTileValueStyle")
        assertDecl(kitCss, "kit.css", ".kit .tile .v", "letter-spacing", "-.3px", "Type.kt VaultTileValueStyle")
        assertDecl(kitCss, "kit.css", ".kit .tile .v", "font-variant-numeric", "tabular-nums", "Type.kt VaultTileValueStyle (tnum)")
        assertDecl(kitCss, "kit.css", ".kit .tile .v small", "font-size", "var(--fs-2)", "Type.kt VaultTileUnitStyle")
        assertDecl(kitCss, "kit.css", ".kit .tile .v small", "color", "var(--dim)", "Type.kt VaultTileUnitStyle")
        assertDecl(kitCss, "kit.css", ".kit .tile .v small", "letter-spacing", "0", "Type.kt VaultTileUnitStyle")
        assertDecl(kitCss, "kit.css", ".kit .ccard .stats .v", "font", "500 var(--fs-5)/1.1 var(--ui)", "Type.kt VaultStatValueStyle")
        assertDecl(kitCss, "kit.css", ".kit .ccard .stats .v", "font-variant-numeric", "tabular-nums", "Type.kt VaultStatValueStyle (tnum)")
        assertDecl(kitCss, "kit.css", ".kit .tile", "gap", "var(--sp-1)", "VaultTileGap")
        assertDecl(kitCss, "kit.css", ".kit .ccard .stats .v small", "font-size", "var(--fs-2)", "Type.kt VaultTileUnitStyle")
        assertDecl(kitCss, "kit.css", ".kit .tile .n", "font-size", "var(--fs-2)", "Type.kt VaultTileNoteStyle")
        assertDecl(kitCss, "kit.css", ".kit .tile .n", "color", "var(--dim)", "Type.kt VaultTileNoteStyle")
        assertDecl(themeCss, "theme.css", ".toast", "padding", "var(--sp-3)", "VaultSnackbar.kt VaultToastPadding")
        assertDecl(themeCss, "theme.css", ".toast", "gap", "var(--sp-2)", "VaultSnackbar.kt VaultToastGap")
        assertDecl(themeCss, "theme.css", ".toast", "max-width", "min(480px, calc(100% - var(--sp-7)))", "VaultSnackbar.kt VaultToastMaxWidth and VaultToastMargin (half of --sp-7 per side)")
        assertDecl(themeCss, "theme.css", ".toast", "min-width", "220px", "VaultSnackbar.kt VaultToastMinWidth")
        assertDecl(themeCss, "theme.css", ".toast", "bottom", "calc(var(--nav-h) + var(--sp-4) + env(safe-area-inset-bottom, 0px))", "VaultSnackbar.kt VaultToastMargin (below)")
        assertDecl(themeCss, "theme.css", ".toast", "font-size", "12.5px", "Type.kt VaultToastTextStyle")
        assertDecl(appCss, "app.css", ".nav-pip", "min-width", "15px", "BottomNavBar.kt NavPip (sizeIn)")
        assertDecl(appCss, "app.css", ".nav-pip", "height", "15px", "BottomNavBar.kt NavPip (sizeIn)")
        assertDecl(appCss, "app.css", ".nav-pip", "padding", "0 var(--sp-1)", "BottomNavBar.kt NavPip (the Badge's own 4dp)")
        assertDecl(appCss, "app.css", ".nav-pip", "font-size", "var(--fs-1)", "BottomNavBar.kt NavPip (fontSize)")
    }

    @Test
    fun `the web corners, the cover capsule, the sheet grip margins and the wide client card are unchanged`() {
        // WP ANDROID-TWIN-DETAIL-1b.
        for ((token, px) in listOf("--r-s" to "8px", "--r-m" to "12px", "--r-l" to "18px", "--r-xl" to "26px")) {
            assertDecl(themeCss, "theme.css", ":root", token, px, "VaultRadiusS / M / L / Xl")
        }
        // The 32px column gap; the row gap (--sp-5) and the zone's --sp-3 have their literals elsewhere here.
        assertDecl(themeCss, "theme.css", ":root", "--sp-7", "32px", "VaultClientCardColumnGap")
        assertDecl(kitCss, "kit.css", ".kit .lib-split .pop.menu", "border-radius", "var(--r-m)", "VaultMenuShape")
        assertDecl(kitCss, "kit.css", ".kit .lib-split .pop.menu", "padding", "6px", "vaultMenuItem (side inset)")
        assertDecl(appCss, "app.css", ".pop.menu .menuitem", "border-radius", "var(--r-s)", "vaultMenuItem (corners)")
        for (corner in listOf("border-top-left-radius", "border-top-right-radius")) {
            assertDecl(appCss, "app.css", ".sheet", corner, "var(--r-xl)", "VaultSheetShape")
        }
        assertDecl(appCss, "app.css", ".sheet .grab", "margin", "9px auto 2px", "VaultSheetDragHandle (padding)")
        assertDecl(appCss, "app.css", ".sheet .grab", "border-radius", "999px", "VaultSheetDragHandle (grip)")
        assertDecl(appCss, "app.css", ".sheet .grab::before", "inset", "-20px -60px -6px", "VaultSheetDragHandle (158 wide)")
        // The detail sheet's grip: its colour; the missing 2px below are the documented deviation (no hero art in the app).
        val detailGrab = ".kit.game-detail .grab"
        assertDecl(kitCss, "kit.css", detailGrab, "background", "color-mix(in srgb, var(--text) 45%, transparent)", "VaultDetailGripColor")
        assertDecl(kitCss, "kit.css", detailGrab, "margin", "9px auto 0", "VaultSheetDragHandle (padding, see its KDoc)")
        assertDecl(kitCss, "kit.css", detailGrab, "position", "absolute", "VaultSheetDragHandle (see its KDoc)")
        // Covers and capsules.
        assertDecl(kitCss, "kit.css", ".kit .card .cap", "border-radius", "var(--r-m)", "VaultCoverShape")
        assertDecl(kitCss, "kit.css", ".kit .grid.list .card .cap", "border-radius", "var(--r-s)", "VaultMiniCoverShape (list row)")
        assertDecl(kitCss, "kit.css", ".kit .gd-head .gd-mini", "border-radius", "var(--r-s)", "VaultMiniCoverShape (detail header)")
        assertDecl(kitCss, "kit.css", ".kit .cap .sz", "background", "color-mix(in srgb, var(--bg) 72%, transparent)", "VaultCoverPillGround")
        assertDecl(kitCss, "kit.css", ".kit .cap .sz", "color", "var(--text)", "GameCard.kt CapsulePill and GroupCardParts.kt NeverPlayedPill (text)")
        // The Downloads hero and the parts of the Clients card.
        assertDecl(kitCss, "kit.css", ".kit .hero", "border-radius", "var(--r-l)", "DownloadsStats.kt HeroShape")
        assertDecl(kitCss, "kit.css", ".kit .ccard .ico", "border-radius", "var(--r-s)", "ClientCardViews.kt IconTileShape")
        for (box in listOf(".kit .ccard .upd", ".kit .ccard .now")) {
            assertDecl(kitCss, "kit.css", box, "border-radius", "var(--r-m)", "ClientCardViews.kt BoxShape")
        }
        for (property in listOf("background", "border", "border-radius", "padding")) {
            assertEquals("web `.kit .ccard .agent` is a box again (`$property`): give ClientCardViews.kt AgentHealthRow the same", null, rule(kitCss, ".kit .ccard .agent")[property])
        }
        assertEquals("web `.kit .ccard .ico` has a border now: give ClientCardViews.kt KindIconTile the same", null, rule(kitCss, ".kit .ccard .ico")["border"])
        assertDecl(kitCss, "kit.css", ".kit .gchip", "border-radius", "999px", "ClientCardViews.kt ChipShape and ChipRadius")
        assertDecl(kitCss, "kit.css", ".kit .gchip", "padding", "6px 10px", "ClientCardViews.kt ChipPadding")
        assertDecl(kitCss, "kit.css", ".kit .gchip", "border", "1px solid var(--line-soft)", "ClientCardViews.kt RecentZone (chip border)")
        assertDecl(kitCss, "kit.css", ".kit .gchip.more", "border-style", "dashed", "ClientCardViews.kt RecentZone (dashedBorder)")
        assertEquals("web `.kit .gchip.more` has its own border colour now", null, rule(kitCss, ".kit .gchip.more")["border-color"])
        assertEquals("web `.kit .gchip.more` has its own padding now", null, rule(kitCss, ".kit .gchip.more")["padding"])
        assertEquals("web `.kit .gchip.more` has its own corners now", null, rule(kitCss, ".kit .gchip.more")["border-radius"])
        assertDecl(kitCss, "kit.css", ".kit .ccard .stats .v", "margin-top", "5px", "VaultStatValueTopGap")
        assertDecl(kitCss, "kit.css", ".kit .ccard .stats", "gap", "var(--sp-3)", "VaultClientCardStatGap")
        assertDecl(kitCss, "kit.css", ".kit .meter", "margin-top", "6px", "VaultMeterTopGap")
        assertDecl(
            kitCss, "kit.css", ".kit .ccard", "grid-template-columns",
            "minmax(260px, 1.1fr) minmax(220px, 1fr) minmax(220px, 1fr)", "vaultClientCardColumns",
        )
        assertDecl(kitCss, "kit.css", ".kit .ccard .z", "gap", "var(--sp-3)", "VaultClientCardColumnRowGap")
        assertDecl(kitCss, "kit.css", ".kit .ccard .cf", "grid-column", "1 / -1", "ClientCardViews.kt ClientCard (footer under the columns)")
        // The list is the query container and one column, so the card's width stands in for it.
        assertDecl(kitCss, "kit.css", ".kit .ccards", "container-type", "inline-size", "vaultClientCardColumns (cardWidth)")
        assertEquals("web `.kit .ccards` has columns now: a card is no longer as wide as the list", null, rule(kitCss, ".kit .ccards")["grid-template-columns"])
    }

    @Test
    fun `the Android corners are the web radius tokens, px = dp`() {
        assertEquals("--r-s", 8.dp, VaultRadiusS)
        assertEquals("--r-m", 12.dp, VaultRadiusM)
        assertEquals("--r-l", 18.dp, VaultRadiusL)
        assertEquals("--r-xl", 26.dp, VaultRadiusXl)
        assertEquals("--r-m", RoundedCornerShape(12.dp), VaultMenuShape)
        assertEquals("--r-xl, top only", RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp, bottomEnd = 0.dp, bottomStart = 0.dp), VaultSheetShape)
        assertEquals("--r-m", RoundedCornerShape(12.dp), VaultCoverShape)
        assertEquals("--r-s", RoundedCornerShape(8.dp), VaultMiniCoverShape)
        assertEquals(5.dp, VaultStatValueTopGap)
        assertEquals("--sp-3", 12.dp, VaultClientCardStatGap)
        assertEquals(6.dp, VaultMeterTopGap)
        // Text #E6EFF1 at 45 %: alpha round(0.45 * 255) = 115 = 0x73.
        assertEquals(argb(0x73E6EFF1), VaultDetailGripColor.toArgb())
    }

    @Test
    fun `the cover capsule is bg at 72 percent and its text keeps 4_5 to 1 on a white cover`() {
        // Alpha round(0.72 * 255) = 184 = 0xB8.
        assertEquals(argb(0xB8081113), VaultCoverPillGround.toArgb())
        fun onWhite(ground: Color): Float =
            (VaultColors.Text.luminance() + 0.05f) / (ground.compositeOver(Color.White).luminance() + 0.05f)
        assertEquals(6.69f, onWhite(VaultCoverPillGround), 0.05f)
        assertTrue("the text floor (DESIGN.md \"Contrast floors\")", onWhite(VaultCoverPillGround) >= 4.5f)
        assertTrue("precondition: the check tells the old black 55 % apart", onWhite(Color.Black.copy(alpha = 0.55f)) < 4.5f)
    }

    @Test
    fun `the client card has three columns from a 806 list on, split like the web grid`() {
        assertEquals(806.dp, VaultClientCardThreeColumnsFrom)
        // The threshold is what the web grid needs: its minimums, two column gaps, padding and border on both sides.
        val card = rule(kitCss, ".kit .ccard")
        val root = rule(themeCss, ":root")
        fun px(value: String?): Int = Regex("""(\d+)px""").find(value.orEmpty())?.groupValues?.get(1)?.toInt() ?: error("no px length in `$value`")
        val minimums = Regex("""minmax\((\d+)px,""").findAll(card["grid-template-columns"].orEmpty()).map { it.groupValues[1].toInt() }.toList()
        assertEquals("the web card's columns", 3, minimums.size)
        assertEquals(
            "the web card needs another width for its columns: VALUE drift -> VaultClientCardThreeColumnsFrom",
            VaultClientCardThreeColumnsFrom.value.toInt(),
            minimums.sum() + 2 * px(root["--sp-7"]) + 2 * px(root["--sp-5"]) + 2 * px(card["border"]),
        )
        assertEquals("805 is still inside `width < 806px`", null, vaultClientCardColumns(805.dp))
        assertEquals(null, vaultClientCardColumns(360.dp))
        assertEquals(32.dp, VaultClientCardColumnGap)
        assertEquals(12.dp, VaultClientCardColumnRowGap)
        fun check(cardWidth: Int, vararg expected: Float) {
            val columns = vaultClientCardColumns(cardWidth.dp) ?: error("$cardWidth: the zones stack")
            assertEquals(3, columns.size)
            for ((i, width) in expected.withIndex()) assertEquals("$cardWidth: column ${i + 1}", width, columns[i].value, 0.05f)
            // 20 padding on both sides, two 32 gaps.
            assertEquals("$cardWidth: the columns fill the card", cardWidth - 104f, columns.map { it.value }.sum(), 0.05f)
        }
        // 1.1fr is still narrower than 260: the minimum holds.
        check(806, 260f, 221f, 221f)
        check(824, 260f, 230f, 230f)
        // 796 free, 1fr = 796 / 3.1 = 256.77.
        check(900, 282.45f, 256.77f, 256.77f)
    }

    @Test
    fun `the Android type roles are the web values, px = sp`() {
        assertEquals("--fs-2", 12.sp, VaultSectionLabelStyle.fontSize)
        assertEquals("--fs-1", 11.sp, VaultTileKeyStyle.fontSize)
        assertEquals("--fs-5", 18.sp, VaultStatValueStyle.fontSize)
        assertEquals("--fs-6", 24.sp, VaultTileValueStyle.fontSize)
        assertEquals("--fs-2", 12.sp, VaultTileUnitStyle.fontSize)
        assertEquals("--fs-2", 12.sp, VaultTileNoteStyle.fontSize)
        assertEquals(12.5.sp, VaultToastTextStyle.fontSize)
        for (style in listOf(VaultSectionLabelStyle, VaultTileKeyStyle, VaultTileValueStyle, VaultStatValueStyle)) assertEquals(FontWeight.Medium, style.fontWeight)
        for (style in listOf(VaultTileNoteStyle, VaultToastTextStyle)) assertEquals(FontWeight.Normal, style.fontWeight)
        assertEquals("web `.v small` keeps the figure's weight", null, VaultTileUnitStyle.fontWeight)
        for (style in listOf(VaultSectionLabelStyle, VaultTileKeyStyle, VaultTileNoteStyle)) {
            assertEquals("labels and notes are not tracked", TextUnit.Unspecified, style.letterSpacing)
            assertEquals("--dim", VaultColors.Dim, style.color)
        }
        assertEquals((-0.3).sp, VaultTileValueStyle.letterSpacing)
        assertEquals("tnum", VaultTileValueStyle.fontFeatureSettings)
        assertEquals("tnum", VaultStatValueStyle.fontFeatureSettings)
        assertEquals(0.sp, VaultTileUnitStyle.letterSpacing)
        assertEquals("--dim", VaultColors.Dim, VaultTileUnitStyle.color)
        assertEquals("--sp-3", 12.dp, VaultToastPadding)
        assertEquals("--sp-2", 8.dp, VaultToastGap)
        assertEquals(480.dp, VaultToastMaxWidth)
        assertEquals(220.dp, VaultToastMinWidth)
        assertEquals("--sp-7 / 2 at the sides, --sp-4 below", 16.dp, VaultToastMargin)
        assertEquals("--sp-1", 4.dp, VaultTileGap)
    }

    private fun argb(value: Long): Int = value.toInt()

    @Test
    fun `srgbMix is the browser's color-mix in srgb`() {
        // Hand-computed per channel: round(a + (b - a) * t).
        // accent #2ED9CE 10 % into surface #111D20: (19.9, 47.8, 49.4) -> #143031.
        assertEquals(argb(0xFF143031), srgbMix(VaultColors.Surface, VaultColors.Accent, 0.10f).toArgb())
        // run #F2CE5B 40 % into line #26363B: (119.6, 114.8, 71.8) -> #787348.
        assertEquals(argb(0xFF787348), srgbMix(VaultColors.Line, VaultColors.StatusRun, 0.40f).toArgb())
        assertEquals(argb(0xFF111D20), srgbMix(VaultColors.Surface, VaultColors.Accent, 0f).toArgb())
        assertEquals(argb(0xFF2ED9CE), srgbMix(VaultColors.Surface, VaultColors.Accent, 1f).toArgb())
        // The fraction is clamped, so a slip cannot push a channel out of range.
        assertEquals(argb(0xFF2ED9CE), srgbMix(VaultColors.Surface, VaultColors.Accent, 2f).toArgb())
        assertEquals(argb(0xFF111D20), srgbMix(VaultColors.Surface, VaultColors.Accent, -1f).toArgb())
    }

    @Test
    fun `the twin values are the web colours`() {
        // `.nav` --bg at 96 %: alpha round(0.96 * 255) = 245 = 0xF5.
        assertEquals(argb(0xF5081113), VaultNavBarContainer.toArgb())
        assertEquals(argb(0xFF143031), VaultFilterChipSelectedFill.toArgb())

        fun color(border: androidx.compose.foundation.BorderStroke): Int {
            assertEquals(1.dp, border.width)
            return (border.brush as SolidColor).value.toArgb()
        }
        assertEquals("`.kit .job` border", argb(0xFF787348), color(vaultJobCardBorder(held = false)))
        assertEquals("`.kit .job.held` border = LineSoft", argb(0xFF1D2A2E), color(vaultJobCardBorder(held = true)))
        assertEquals("`.jobcard` / `.hpanel` border = LineSoft", argb(0xFF1D2A2E), color(vaultPanelCardBorder()))
        // --stale #F07B2E at 35 %: alpha round(0.35 * 255) = 89 = 0x59.
        assertEquals("`.jobcard.bypass` border", argb(0x59F07B2EL), color(vaultPanelCardBorder(bypass = true)))
        // `.kit .ccard.warn`: stale #F07B2E 45 % into line #26363B = (128.9, 85.05, 53.15) -> #815535.
        assertEquals("`.ccard.warn` border", argb(0xFF815535), color(vaultClientCardBorder(warn = true)))
        assertEquals("`.ccard` border = LineSoft", argb(0xFF1D2A2E), color(vaultClientCardBorder(warn = false)))
        // `.jobcard.bypass` gradient over the sheet's Surface: stale 7 % into surface
        // = (32.61, 35.58, 32.98) -> #212421 at the top, Surface #111D20 at the bottom.
        assertEquals(listOf(argb(0xFF212421), argb(0xFF111D20)), VaultBypassCardStops.map { it.toArgb() })
        // `.nav-pip`: --run fill, the literal #08120F ink.
        assertEquals(argb(0xFFF2CE5B), VaultColors.StatusRun.toArgb())
        assertEquals(argb(0xFF08120F), VaultColors.StatusIconInk.toArgb())
        // `.sheet-backdrop` --bg at 62 %: alpha round(0.62 * 255) = 158 = 0x9E.
        assertEquals(argb(0x9E081113), VaultScrim.toArgb())
        assertEquals("`.pop` border = Line", argb(0xFF26363B), color(vaultMenuBorder()))
        // `.kit .tile.hi`: stale 55 % into line = (149.1, 91.95, 51.85) -> #955C34.
        assertEquals(argb(0xFF955C34), vaultTileBorderColor(hi = true).toArgb())
        assertEquals(argb(0xFF1D2A2E), vaultTileBorderColor(hi = false).toArgb())
        assertEquals("--r-l", RoundedCornerShape(18.dp), VaultDialogShape)
        assertEquals("--r-m", RoundedCornerShape(12.dp), VaultTileShape)
        assertEquals("--r-m", RoundedCornerShape(12.dp), VaultToastShape)
    }

    @Test
    fun `the tile and Clients card paddings are the web values, px = dp`() {
        fun sides(p: PaddingValues) = listOf(
            p.calculateTopPadding(), p.calculateRightPadding(LayoutDirection.Ltr),
            p.calculateBottomPadding(), p.calculateLeftPadding(LayoutDirection.Ltr),
        )
        // `.kit .tile{ padding:14px var(--sp-4) }`, --sp-4 = 16px.
        assertEquals(listOf(14.dp, 16.dp, 14.dp, 16.dp), sides(VaultTilePadding))
        // `.kit .ccard{ padding:18px var(--sp-5) }`, --sp-5 = 20px; 14px all round at a list of at most 460.
        assertEquals(listOf(14.dp, 14.dp, 14.dp, 14.dp), sides(vaultClientCardPadding(360.dp)))
        assertEquals(listOf(14.dp, 14.dp, 14.dp, 14.dp), sides(vaultClientCardPadding(460.dp)))
        assertEquals(listOf(18.dp, 20.dp, 18.dp, 20.dp), sides(vaultClientCardPadding(461.dp)))
        // Zone gap: --sp-4 = 16px under a list of 806, the --sp-5 = 20px row gap from there on.
        assertEquals(16.dp, vaultClientCardZoneGap(360.dp))
        assertEquals(16.dp, vaultClientCardZoneGap(805.dp))
        assertEquals(20.dp, vaultClientCardZoneGap(806.dp))
    }

    @Test
    fun `the sheet paddings are the web values, px = dp`() {
        fun sides(p: PaddingValues) = listOf(
            p.calculateTopPadding(), p.calculateRightPadding(LayoutDirection.Ltr),
            p.calculateBottomPadding(), p.calculateLeftPadding(LayoutDirection.Ltr),
        )
        assertDecl(appCss, "app.css", ".sheet .body", "padding", "10px 18px 22px", "VaultSheetBodyPadding")
        assertEquals(listOf(10.dp, 18.dp, 22.dp, 18.dp), sides(VaultSheetBodyPadding))
        // The detail sheet: the body gives its padding to `.gd-body`; the top is the documented deviation (no hero art in the app).
        assertDecl(kitCss, "kit.css", ".kit.game-detail .body", "padding", "0", "vaultDetailSheetPadding")
        assertDecl(kitCss, "kit.css", ".kit .gd-body", "padding", "22px 26px 26px", "vaultDetailSheetPadding (wide sides)")
        assertBlockHas("@container gd (max-width:520px){", ".kit .gd-body{ padding:var(--sp-5) var(--sp-4) var(--sp-6)", "vaultDetailSheetPadding (narrow sides, bottom)")
        assertEquals(listOf(10.dp, 16.dp, 24.dp, 16.dp), sides(vaultDetailSheetPadding(360.dp)))
        assertEquals(listOf(10.dp, 16.dp, 24.dp, 16.dp), sides(vaultDetailSheetPadding(520.dp)))
        assertEquals(listOf(10.dp, 26.dp, 24.dp, 26.dp), sides(vaultDetailSheetPadding(521.dp)))
    }

    @Test
    fun `the web hides the hero tile notes at the width where the app does`() {
        assertBlockHas("@container (max-width:460px){", ".kit .hero .tile .n{ display:none; }", "DownloadsStats.kt heroTileNotesShown")
        assertDecl(kitCss, "kit.css", ".kit.dl", "container-type", "inline-size", "DownloadsStats.kt heroTileNotesShown (listWidth)")
        assertEquals(listOf(false, false, true), listOf(360.dp, 460.dp, 461.dp).map { heroTileNotesShown(it) })
    }

    /** One of kit.css's `[query]` blocks (up to the next at-rule) contains [declaration]. */
    private fun assertBlockHas(query: String, declaration: String, helper: String) {
        val css = kitCss.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("\\s+"), " ")
        val blocks = css.split(query).drop(1).map { it.substringBefore("@") }
        assertTrue(
            "kit.css `$query ... $declaration` is gone. VALUE drift: change $helper and WebSurfaceTwinTest. " +
                "GRAMMAR drift: widen assertBlockHas",
            blocks.any { it.contains(declaration) },
        )
    }
}
