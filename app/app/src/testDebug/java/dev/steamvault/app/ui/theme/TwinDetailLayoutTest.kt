package dev.steamvault.app.ui.theme

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.steamvault.app.R
import dev.steamvault.app.ui.clients.ClientCard
import dev.steamvault.app.ui.clients.SummaryTiles
import dev.steamvault.app.ui.clients.logic.AgentHealth
import dev.steamvault.app.ui.clients.logic.BYPASS_HINT_SUMMARY
import dev.steamvault.app.ui.clients.logic.CardPill
import dev.steamvault.app.ui.clients.logic.CardStat
import dev.steamvault.app.ui.clients.logic.ClientCardView
import dev.steamvault.app.ui.clients.logic.ClientKind
import dev.steamvault.app.ui.clients.logic.NO_STATS_TEXT
import dev.steamvault.app.ui.clients.logic.NowBox
import dev.steamvault.app.ui.clients.logic.OUTDATED_BOX_TITLE
import dev.steamvault.app.ui.clients.logic.PillLook
import dev.steamvault.app.ui.clients.logic.RECENT_HEADING
import dev.steamvault.app.ui.clients.logic.RecentChip
import dev.steamvault.app.ui.clients.logic.RecentChips
import dev.steamvault.app.ui.clients.logic.SummaryTile
import dev.steamvault.app.ui.nav.NavPip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * WP ANDROID-TWIN-DETAIL-1a: measured sizes of the toast, the nav pip and
 * the figure tiles at font 1.0, 1.3 and 2.0. The values they must have come
 * from web/css (pinned in `WebSurfaceTwinTest`); this proves material3
 * really draws them (its Badge minimum is 16dp, its Snackbar padding 16dp)
 * and that a large font grows the boxes instead of cutting the text. A
 * figure breaks between number and unit only; a number that is wider than
 * its tile on its own shrinks until it fits (ANDROID-TWIN-NITS-1,
 * [vaultFittingFigure]).
 *
 * Font 2.0 does not double every size: from font 1.03 on Compose uses its own
 * font scaling curves, whatever the SDK. At 2.0, 12sp are 24dp, 14sp 26dp,
 * 15sp 27dp, 18sp 30dp and 24sp 36dp.
 *
 * WP ANDROID-TWIN-DETAIL-1b adds the sheet grip and the Clients card on both
 * sides of its 806dp threshold.
 * Semantics only, no golden.
 */
@RunWith(RobolectricTestRunner::class)
// NATIVE graphics: LEGACY measures text at about one pixel per character (APP-DL-STATS-1).
// 420dpi: at 1px per dp a 15dp pip and a 16dp one would differ by less than the tolerance.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h800dp-420dpi")
class TwinDetailLayoutTest {

    @get:Rule(order = 0)
    val hostActivity: TestRule = RegisterTwinDetailHostActivityRule()

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var px = 0f

    /** [content] once per font scale; the argument is the scale's tag suffix. */
    private fun show(content: @Composable (Float) -> Unit) {
        composeRule.setContent {
            val base = LocalDensity.current
            px = base.density
            SteamVaultTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (scale in SCALES) {
                        CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = scale)) { content(scale) }
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun node(tag: String): SemanticsNode =
        composeRule.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode()

    private fun textNode(tag: String, text: String): SemanticsNode =
        composeRule.onNode(hasText(text) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).fetchSemanticsNode()

    /** The visible toast inside the width [tag] was offered. */
    private fun toastBox(tag: String): SemanticsNode =
        composeRule.onNode(hasTestTag(TOAST_BOX_TAG) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).fetchSemanticsNode()

    private fun layoutOf(node: SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
        composeRule.runOnUiThread { action?.invoke(results) }
        return results.single()
    }

    /**
     * Every line fits its node and the last character is drawn; the message
     * carries the numbers. Not `hasVisualOverflow`: for a plain String, Text
     * rebuilds the layout for semantics with a paragraph as wide as the
     * offered space, while the node only takes the text's own width, so that
     * flag is set for every uncut text narrower than its slot.
     */
    private fun assertNotCut(what: String, layout: TextLayoutResult) {
        val length = layout.layoutInput.text.length
        val last = layout.lineCount - 1
        val right = (0..last).maxOf { layout.getLineRight(it) }
        val bottom = layout.getLineBottom(last)
        val end = layout.getLineEnd(last, visibleEnd = true)
        assertTrue(
            "$what is cut: node ${layout.size}, widest line to $right, last line to $bottom, " +
                "paragraph ${layout.multiParagraph.width} x ${layout.multiParagraph.height}, " +
                "${last + 1} lines, drawn to character $end of $length",
            right <= layout.size.width + 1f && bottom <= layout.size.height + 1f && end == length,
        )
    }

    /** Bounds from position and size: `boundsInRoot` would be clipped to the scroll viewport. */
    private fun SemanticsNode.top() = positionInRoot.y
    private fun SemanticsNode.left() = positionInRoot.x
    private fun SemanticsNode.bottom() = positionInRoot.y + size.height
    private fun SemanticsNode.right() = positionInRoot.x + size.width

    @Test
    fun `MUTATION TARGET -- the toast has 12dp padding, 12_5sp text and stays a polite live region`() {
        show { scale ->
            Box(Modifier.width(336.dp)) { VaultSnackbar(SHORT, Modifier.testTag("short-$scale")) }
            Box(Modifier.width(336.dp)) { VaultSnackbar(LONG, Modifier.testTag("long-$scale"), warn = true) }
        }
        for (scale in SCALES) {
            for ((tag, message) in listOf("short-$scale" to SHORT, "long-$scale" to LONG)) {
                val toast = toastBox(tag)
                val text = textNode(tag, message)
                assertEquals("$tag: live region", LiveRegionMode.Polite, node(tag).config.getOrNull(SemanticsProperties.LiveRegion))
                assertEquals("$tag: top padding", 12 * px, text.top() - toast.top(), TOLERANCE)
                assertEquals("$tag: bottom padding", 12 * px, toast.bottom() - text.bottom(), TOLERANCE)
                assertEquals("$tag: 12 padding + 3 key + 8 gap", 23 * px, text.left() - toast.left(), TOLERANCE)
                assertTrue("$tag: end padding", toast.right() - text.right() >= 12 * px - TOLERANCE)
                val layout = layoutOf(text)
                assertEquals("$tag: font size", 12.5f, layout.layoutInput.style.fontSize.value, 0.001f)
                assertNotCut(tag, layout)
            }
            assertTrue("precondition: the long toast wraps at $scale", layoutOf(textNode("long-$scale", LONG)).lineCount > 1)
        }
        // ANDROID-TWIN-NITS-1: the short toast stops at the web's minimum, not at the offered width.
        assertEquals("the short toast's width", 220 * px, toastBox("short-1.0").size.width.toFloat(), TOLERANCE)
    }

    @Test
    @Config(qualifiers = "w800dp-h800dp-420dpi")
    fun `MUTATION TARGET -- on a wide page the toast is as wide as its text, 220 to 480dp, and centred, also with fillMaxWidth`() {
        show { scale ->
            VaultSnackbar(SHORT, Modifier.testTag("plain-$scale"))
            VaultSnackbar(SHORT, Modifier.testTag("filled-$scale").fillMaxWidth())
            VaultSnackbar(MEDIUM, Modifier.testTag("medium-$scale"))
            VaultSnackbar(LONG, Modifier.testTag("long-$scale"))
        }
        for (scale in SCALES) {
            for ((tag, message) in listOf("plain-$scale" to SHORT, "filled-$scale" to SHORT, "medium-$scale" to MEDIUM, "long-$scale" to LONG)) {
                // The tagged node is the offered width; the text sits 23 from the box's left and 12 from its right edge.
                val page = node(tag)
                val toast = toastBox(tag)
                val text = textNode(tag, message)
                assertEquals("$tag: precondition, the page is 800dp", 800 * px, page.size.width.toFloat(), TOLERANCE)
                val expected = maxOf(220 * px, text.size.width + 35 * px)
                assertEquals("$tag: toast width", expected, toast.size.width.toFloat(), 2 * TOLERANCE)
                assertTrue("$tag: wider than 480dp", toast.size.width <= 480 * px + TOLERANCE)
                assertEquals("$tag: centred", toast.left() - page.left(), page.right() - toast.right(), 2 * TOLERANCE)
            }
            assertTrue("precondition: the long toast wraps at $scale", layoutOf(textNode("long-$scale", LONG)).lineCount > 1)
        }
        val medium = toastBox("medium-1.0").size.width
        assertTrue("precondition: the medium toast ($medium px) is between the two limits", medium > 230 * px && medium < 470 * px)
    }

    @Test
    fun `MUTATION TARGET -- the nav pip is 15dp at font 1_0 and grows with the font`() {
        show { scale ->
            NavPip(7, Modifier.testTag("one-$scale"))
            NavPip(120, Modifier.testTag("many-$scale"))
        }
        val one = node("one-1.0")
        assertEquals("width of a one-digit pip", 15 * px, one.size.width.toFloat(), TOLERANCE)
        assertEquals("height", 15 * px, one.size.height.toFloat(), TOLERANCE)
        for (scale in SCALES) {
            for ((tag, count) in listOf("one-$scale" to "7", "many-$scale" to "99")) {
                val pip = node(tag)
                val text = textNode(tag, count)
                assertTrue("$tag is under 15dp high (${pip.size.height} px)", pip.size.height >= 15 * px - TOLERANCE)
                assertTrue("$tag: the count (${text.top()}..${text.bottom()}) leaves the pip (${pip.top()}..${pip.bottom()})", text.top() >= pip.top() && text.bottom() <= pip.bottom())
                assertTrue("$tag: the count (${text.left()}..${text.right()}) leaves the pip's sides (${pip.left()}..${pip.right()})", text.left() >= pip.left() && text.right() <= pip.right())
                assertNotCut(tag, layoutOf(text))
            }
        }
        assertTrue("the pip does not grow with the font", node("one-2.0").size.height > one.size.height)
    }

    @Test
    fun `figure tiles show the label as written, cut no text, and keep the number whole`() {
        show { scale ->
            // The Clients page's width at 360dp (12dp insets).
            Box(Modifier.width(336.dp).testTag("tiles-$scale")) { SummaryTiles(TILES) }
        }
        for (scale in SCALES) {
            val tag = "tiles-$scale"
            for (tile in TILES) {
                val figure = "${tile.value} ${tile.unit}"
                for ((text, size) in listOf(tile.label to 11f, figure to 24f, tile.detail to 12f)) {
                    val layout = layoutOf(textNode(tag, text))
                    val drawn = layout.layoutInput.style.fontSize.value
                    // Only a number that would not fit at a large font may be smaller, and never under 70 %.
                    if (scale <= 1.3f || text != figure) assertEquals("$tag \"$text\": font size", size, drawn, 0.001f)
                    assertTrue("$tag \"$text\": font size $drawn", drawn in size * 0.7f - 0.001f..size)
                    assertNotCut("$tag \"$text\"", layout)
                }
                assertEquals("$tag \"$figure\" breaks inside the number", 0, layoutOf(textNode(tag, figure)).getLineForOffset(tile.value.length - 1))
            }
        }
        // The numbers that fit keep their size next to the one that shrinks.
        fun drawn(tile: SummaryTile) = layoutOf(textNode("tiles-2.0", "${tile.value} ${tile.unit}"))
        fun describe(tile: SummaryTile) = drawn(tile).let { layout ->
            val first = layout.getLineRight(0) / px
            "\"${tile.value}\" at font 2.0: ${layout.layoutInput.style.fontSize}, first line $first dp of ${layout.layoutInput.constraints.maxWidth / px} dp"
        }
        assertTrue("precondition, too wide for its tile: ${describe(TILES[0])}", drawn(TILES[0]).layoutInput.style.fontSize.value < 24f)
        for (tile in TILES.drop(1)) assertEquals("fits and keeps its size: ${describe(tile)}", 24f, drawn(tile).layoutInput.style.fontSize.value, 0.001f)
    }

    @Test
    fun `MUTATION TARGET -- the sheet grip is 38 x 4 with 9dp above and 2dp below, and keeps its spoken name`() {
        show { scale -> Box(Modifier.testTag("handle-$scale")) { VaultSheetDragHandle() } }
        for (scale in SCALES) {
            val tag = "handle-$scale"
            val handle = composeRule.onNode(hasContentDescription("Drag handle") and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).fetchSemanticsNode()
            val grip = composeRule.onNode(hasTestTag(SHEET_GRIP_TAG) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).fetchSemanticsNode()
            assertEquals("$tag: grip width", 38 * px, grip.size.width.toFloat(), TOLERANCE)
            assertEquals("$tag: grip height", 4 * px, grip.size.height.toFloat(), TOLERANCE)
            assertEquals("$tag: above the grip", 9 * px, grip.top() - handle.top(), TOLERANCE)
            assertEquals("$tag: below the grip", 2 * px, handle.bottom() - grip.bottom(), TOLERANCE)
            assertEquals("$tag: 60 left of the grip", 60 * px, grip.left() - handle.left(), TOLERANCE)
            assertEquals("$tag: 60 right of the grip", 60 * px, handle.right() - grip.right(), TOLERANCE)
        }
    }

    @Test
    @Config(qualifiers = "w900dp-h800dp-420dpi")
    fun `MUTATION TARGET -- the client card stacks its zones at 805dp and has three columns at 806dp and 900dp`() {
        show { scale ->
            for (width in listOf(805, 806, 900)) {
                Box(Modifier.width(width.dp).testTag("card-$width-$scale")) { ClientCard(CARD, onRename = {}, onRemove = {}) }
            }
        }
        for (scale in SCALES) {
            for (width in listOf(805, 806, 900)) {
                val tag = "card-$width-$scale"
                val card = node(tag)
                assertEquals("$tag: precondition, the card's width", width * px, card.size.width.toFloat(), TOLERANCE)
                // The first text of each zone, the last one of zones 1 and 2, and the footer.
                val meta = textNode(tag, CARD.meta)
                val installed = textNode(tag, "Installed")
                val recent = textNode(tag, RECENT_HEADING)
                val footer = textNode(tag, CARD.lastActive)
                val contentLeft = card.left() + 20 * px
                assertEquals("$tag: the footer starts at the content edge", contentLeft, footer.left(), TOLERANCE)
                val columns = vaultClientCardColumns(width.dp)
                if (width == 805) {
                    assertEquals("$tag: one column", null, columns)
                    for ((zone, text) in listOf("activity" to installed, "recent games" to recent)) {
                        assertEquals("$tag: the $zone zone starts at the content edge", contentLeft, text.left(), TOLERANCE)
                    }
                    assertTrue("$tag: activity is under the identity", installed.top() > meta.bottom())
                    assertTrue("$tag: recent games are under the activity", recent.top() > installed.bottom())
                } else {
                    val (first, second) = columns ?: error("$tag: no columns")
                    val activityLeft = contentLeft + (first.value + 32) * px
                    val recentLeft = activityLeft + (second.value + 32) * px
                    assertEquals("$tag: the activity column", activityLeft, installed.left(), 2 * TOLERANCE)
                    assertEquals("$tag: the recent games column", recentLeft, recent.left(), 2 * TOLERANCE)
                    assertEquals("$tag: recent games start at the top of the card", card.top() + 18 * px, recent.top(), 2 * TOLERANCE)
                    assertTrue("$tag: the identity stays in its column", meta.right() <= activityLeft - 32 * px + 2 * TOLERANCE)
                }
                for (text in listOf(installed, recent, textNode(tag, "Rename"), textNode(tag, "Remove agent"))) {
                    assertTrue("$tag: text (${text.left()}..${text.right()}) leaves the card's right edge ${card.right()}", text.right() <= card.right() - 20 * px + TOLERANCE)
                }
                val lastOfZones = maxOf(recent.bottom(), textNode(tag, "Loaded").bottom())
                assertTrue("$tag: the footer is under the zones", footer.top() > lastOfZones)
            }
        }
    }

    @Test
    @Config(qualifiers = "w900dp-h800dp-420dpi")
    fun `MUTATION TARGET -- a client card figure sits 5dp under its label and is not cut`() {
        show { scale ->
            // The Clients page's width at 360dp, and the narrowest three columns.
            for (width in listOf(336, 806)) {
                Box(Modifier.width(width.dp).testTag("stats-$width-$scale")) { ClientCard(CARD, onRename = {}, onRemove = {}) }
            }
        }
        for (scale in SCALES) {
            for (width in listOf(336, 806)) {
                val tag = "stats-$width-$scale"
                for (stat in CARD.stats) {
                    val label = textNode(tag, stat.label)
                    val figure = textNode(tag, "${stat.value} ${stat.unit}")
                    assertEquals("$tag ${stat.key}: gap", 5 * px, figure.top() - label.bottom(), TOLERANCE)
                    assertNotCut("$tag ${stat.key} label", layoutOf(label))
                    assertNotCut("$tag ${stat.key} figure", layoutOf(figure))
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "w900dp-h800dp-420dpi")
    fun `every kind of client card keeps its zones in their three columns`() {
        // What identity, activity and recent games show per card; the footer text ends the card.
        val variants = listOf(
            Triple("outdated", OUTDATED_CARD, listOf(listOf(OUTDATED_BOX_TITLE, OUTDATED_TEXT), listOf("Installed"), listOf(RECENT_HEADING))),
            Triple("loading", CARD.copy(now = LOADING), listOf(listOf(CARD.meta), listOf(LOADING.title, LOADING.sub, LOADING.speed), listOf(RECENT_HEADING))),
            Triple("no-agent", CARD.copy(kind = ClientKind.ADDRESS, health = null, rename = false, removeId = null), listOf(listOf(CARD.meta), listOf("Installed"), listOf(RECENT_HEADING))),
            Triple("bypass", BYPASS_CARD, listOf(listOf(BYPASS_HEALTH, BYPASS_HINT_SUMMARY), listOf("Installed"), listOf(RECENT_HEADING))),
            Triple("no-statistics", CARD.copy(stats = NO_FIGURES, recent = null), listOf(listOf(CARD.meta), listOf("Installed", "Hit rate"), listOf(RECENT_HEADING, NO_STATS_TEXT))),
        )
        show { scale ->
            for ((name, card, _) in variants) {
                Box(Modifier.width(806.dp).testTag("$name-$scale")) { ClientCard(card, onRename = {}, onRemove = {}) }
            }
        }
        val columns = vaultClientCardColumns(806.dp) ?: error("806dp: no columns")
        for (scale in SCALES) {
            for ((name, card, zones) in variants) {
                val tag = "$name-$scale"
                val root = node(tag)
                val footer = textNode(tag, card.lastActive)
                var left = root.left() + 20 * px
                for ((index, texts) in zones.withIndex()) {
                    val right = left + columns[index].value * px
                    for (text in texts) {
                        val at = textNode(tag, text)
                        val where = "$tag column ${index + 1} ($left..$right): \"$text\" at ${at.left()}..${at.right()}"
                        assertTrue(where, at.left() >= left - 2 * TOLERANCE && at.right() <= right + 2 * TOLERANCE)
                        assertTrue("$where is not above the footer", at.bottom() < footer.top())
                        assertNotCut(where, layoutOf(at))
                    }
                    left = right + 32 * px
                }
                assertTrue("$tag: the footer leaves the card", footer.bottom() <= root.bottom() - 18 * px + TOLERANCE)
            }
        }
    }

    @Test
    @Config(qualifiers = "w900dp-h800dp-420dpi")
    fun `MUTATION TARGET -- the loading speed is beside the title, and under it only where the title has no room`() {
        show { scale ->
            // The narrowest three columns, and the Clients page's width at 360dp and 320dp.
            for (width in listOf(806, 336, 296)) {
                Box(Modifier.width(width.dp).testTag("now-$width-$scale")) { ClientCard(CARD.copy(now = LOADING), onRename = {}, onRemove = {}) }
            }
            for (now in listOf(SLOW, FASTER)) {
                Box(Modifier.width(306.dp).testTag("${now.speed}-$scale")) { ClientCard(CARD.copy(now = now), onRename = {}, onRemove = {}) }
            }
        }
        var measured = ""
        fun stacked(tag: String, now: NowBox.Loading = LOADING): Boolean {
            val title = textNode(tag, LOADING.title)
            val sub = textNode(tag, LOADING.sub)
            val speed = textNode(tag, now.speed)
            for (text in listOf(title, sub, speed)) assertNotCut(tag, layoutOf(text))
            assertEquals("$tag: the speed is one line", 1, layoutOf(speed).lineCount)
            val under = speed.top() >= sub.bottom() + 4 * px - TOLERANCE
            fun SemanticsNode.box() = "${left() / px}..${right() / px} x ${top() / px}..${bottom() / px} dp"
            measured = "$tag: title ${title.box()}, sub ${sub.box()}, speed ${speed.box()}"
            if (under) {
                assertEquals("$tag: under the title, at its left edge", title.left(), speed.left(), TOLERANCE)
            } else {
                assertTrue("$tag: beside the title, 12dp apart at least", speed.left() >= title.right() + 12 * px - TOLERANCE)
            }
            return under
        }
        fun assertStacked(expected: Boolean, tag: String, now: NowBox.Loading = LOADING) {
            val under = stacked(tag, now)
            assertEquals("the speed is under the title; $measured", expected, under)
        }
        for (tag in listOf("now-806-1.0", "now-806-1.3", "now-336-1.0", "now-336-1.3", "now-296-1.0", "now-296-1.3")) assertStacked(false, tag)
        // At font 2.0 the title keeps its 104dp beside the speed (146dp) at 360dp only.
        assertStacked(true, "now-806-2.0")
        assertStacked(false, "now-336-2.0")
        assertStacked(true, "now-296-2.0")
        // The layout does not follow the current speed: at 306dp "9.9 MB/s" alone would leave the title enough room.
        for (now in listOf(SLOW, FASTER)) {
            for (scale in SCALES) assertStacked(scale == 2.0f, "${now.speed}-$scale", now)
        }
    }

    @Test
    @Config(qualifiers = "w900dp-h800dp-420dpi")
    fun `MUTATION TARGET -- the open bypass explanation stays open across the column threshold`() {
        val width = mutableStateOf(806)
        composeRule.setContent {
            SteamVaultTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Box(Modifier.width(width.value.dp).testTag("card")) { ClientCard(BYPASS_CARD, onRename = {}, onRemove = {}) }
                }
            }
        }
        val explanation = composeRule.onNode(hasText(composeRule.activity.getString(R.string.clients_bypass_explanation)), useUnmergedTree = true)
        explanation.assertDoesNotExist()
        composeRule.onNode(hasText(BYPASS_HINT_SUMMARY) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        explanation.assertExists()
        val wideLeft = textNode("card", RECENT_HEADING).left()
        for (next in listOf(805, 806)) {
            composeRule.runOnUiThread { width.value = next }
            composeRule.waitForIdle()
            explanation.assertExists()
            val left = textNode("card", RECENT_HEADING).left()
            if (next == 805) assertTrue("precondition: the zones stack at 805dp", left < wideLeft) else assertEquals("precondition: three columns again", wideLeft, left, TOLERANCE)
        }
    }

    private companion object {
        val SCALES = listOf(1.0f, 1.3f, 2.0f)

        /** Padding, key and gap are rounded to whole pixels one by one. */
        const val TOLERANCE = 1.5f
        const val SHORT = "Prefill queued"
        const val MEDIUM = "The repair is running, see Downloads"
        const val LONG = "Workshop livingroom game is already in the queue and paused. Resume it on the Downloads page to load it now."
        val TILES = listOf(
            // About 149dp at font 2.0 in the 131dp of its tile; "1023.9" needs 109dp.
            SummaryTile("served", "Served", "123456.7", "GB", "from the cache in 30 days"),
            SummaryTile("connected", "Connected", "12", "devices", "of 24 known"),
            SummaryTile("loaded", "Loaded", "1023.9", "GB", "from the internet"),
        )
        val CARD = ClientCardView(
            key = "client:den",
            kind = ClientKind.AGENT,
            name = "Den PC",
            meta = "agent · den",
            pill = CardPill("Online", PillLook.ONLINE),
            outdatedText = null,
            health = AgentHealth(bypass = false, head = "Healthy", text = "last seen 4 min ago · agent 0.1.0"),
            now = NowBox.Idle("Loading nothing right now"),
            stats = listOf(
                CardStat("installed", "Installed", "12", "games"),
                CardStat("loaded", "Loaded", "38.2", "GB"),
                CardStat("hitrate", "Hit rate", "75", "%", meter = 75),
            ),
            recent = RecentChips(listOf(RecentChip("Quiet Harbor", "4.1 GB"), RecentChip("Orbit", null)), more = 3),
            noRecent = "Nothing loaded",
            lastActive = "Last active 4 min ago",
            unlinked = null,
            rename = true,
            removeId = "den",
            removeBlocked = false,
            removeError = null,
        )
        const val OUTDATED_TEXT = "The agent runs 0.1.0, the server ships 0.2.0."
        val OUTDATED_CARD = CARD.copy(outdatedText = OUTDATED_TEXT)
        val LOADING = NowBox.Loading(title = "Quiet Harbor", sub = "Loading into the cache", speed = "48.2 MB/s")
        val SLOW = LOADING.copy(speed = "9.9 MB/s")
        val FASTER = LOADING.copy(speed = "10.0 MB/s")
        val BYPASS_CARD = CARD.copy(health = AgentHealth(bypass = true, head = "Bypassing the cache", text = "12 games reported"))

        /** The health row is one text: head, two spaces, observation. */
        const val BYPASS_HEALTH = "Bypassing the cache  12 games reported"
        val NO_FIGURES = listOf("installed" to "Installed", "loaded" to "Loaded", "hitrate" to "Hit rate").map { (key, label) -> CardStat(key, label, "–", "") }
    }
}

/** Registers the empty host activity for the test only; own name, private
 * test classes share one JVM namespace per package (android.md). */
private class RegisterTwinDetailHostActivityRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
            base.evaluate()
        }
    }
}
