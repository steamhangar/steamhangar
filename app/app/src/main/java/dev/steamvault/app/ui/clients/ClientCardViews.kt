package dev.steamvault.app.ui.clients

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.steamvault.app.R
import dev.steamvault.app.ui.clients.logic.AGENT_OUTDATED_PILL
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
import dev.steamvault.app.ui.clients.logic.SummaryTile
import dev.steamvault.app.ui.clients.logic.UNREMOVABLE_SLASH_NOTE
import dev.steamvault.app.ui.clients.logic.moreChipText
import dev.steamvault.app.ui.clients.logic.outdatedAgentsPillText
import dev.steamvault.app.ui.status.StatusKind
import dev.steamvault.app.ui.status.StatusTone
import dev.steamvault.app.ui.status.discColorFor
import dev.steamvault.app.ui.status.pillGroundColor
import dev.steamvault.app.ui.status.pillTextColor
import dev.steamvault.app.ui.status.toneFor
import dev.steamvault.app.ui.theme.VaultClientCardColumnGap
import dev.steamvault.app.ui.theme.VaultClientCardColumnRowGap
import dev.steamvault.app.ui.theme.VaultClientCardStatGap
import dev.steamvault.app.ui.theme.VaultColors
import dev.steamvault.app.ui.theme.VaultMeterTopGap
import dev.steamvault.app.ui.theme.VaultRadiusL
import dev.steamvault.app.ui.theme.VaultRadiusM
import dev.steamvault.app.ui.theme.VaultRadiusS
import dev.steamvault.app.ui.theme.VaultSectionLabelStyle
import dev.steamvault.app.ui.theme.VaultStatValueStyle
import dev.steamvault.app.ui.theme.VaultStatValueTopGap
import dev.steamvault.app.ui.theme.VaultTileGap
import dev.steamvault.app.ui.theme.VaultTileKeyStyle
import dev.steamvault.app.ui.theme.VaultTileNoteStyle
import dev.steamvault.app.ui.theme.VaultTilePadding
import dev.steamvault.app.ui.theme.VaultTileShape
import dev.steamvault.app.ui.theme.VaultTileUnitStyle
import dev.steamvault.app.ui.theme.VaultTileValueStyle
import dev.steamvault.app.ui.theme.vaultClientCardBorder
import dev.steamvault.app.ui.theme.vaultClientCardColumns
import dev.steamvault.app.ui.theme.vaultClientCardPadding
import dev.steamvault.app.ui.theme.vaultClientCardZoneGap
import dev.steamvault.app.ui.theme.vaultFittingFigure
import dev.steamvault.app.ui.theme.vaultTileBorderColor

/*
 * The rc20 Clients card and summary tiles in Material terms (WP
 * ANDROID-REDESIGN-1a; web `components/client-card.js` and the tiles of
 * `views/clients.js`, design `docs/design/rc20/clients.html` and kit.html
 * "Clients card, three zones"). Draws `logic/ClientCard.kt`'s
 * [ClientCardView] / [SummaryTile] and computes nothing.
 *
 * The three zones stack in one column on a list under 806dp (always the
 * case on a phone) and sit side by side from there on, like the web card:
 * identity (icon tile, name, mono meta line, pills, outdated box, agent
 * health row), activity (the "now" box and the three figures), recent games
 * as chips; footer with last-active text and the actions. Colors are the
 * kit tokens ([VaultColors]).
 */

private val CardShape = RoundedCornerShape(VaultRadiusL) // web `.kit .ccard{ border-radius:var(--r-l) }`
private val BoxShape = RoundedCornerShape(VaultRadiusM) // web `.kit .ccard .upd` and `.now`
private val IconTileShape = RoundedCornerShape(VaultRadiusS) // web `.kit .ccard .ico`
private val ChipRadius = 999.dp // web `.kit .gchip`, the dashed `.more` too
private val ChipShape = RoundedCornerShape(percent = 50)
/** web `.kit .gchip{ padding:6px 10px }`. */
private val ChipPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
private val SmallButtonPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)

/** Section label (web `.kit .sec`), sentence case as written. */
@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = VaultSectionLabelStyle, modifier = modifier)
}

/**
 * One device. The card merges its text, so TalkBack reads it as one item
 * in visual order; each button inside stays its own stop with its own
 * label ("Rename <name>", "Remove agent <id>"), and the remove error is
 * announced when it appears (web role=alert).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClientCard(
    model: ClientCardView,
    onRename: (() -> Unit)?,
    onRemove: (() -> Unit)?,
) {
    // Above the stacked / three-column branch: crossing the threshold (a
    // rotation) must not close the explanation.
    var bypassOpen by rememberSaveable { mutableStateOf(false) }
    // Zone 1: identity and health.
    val identity: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KindIconTile(model.kind)
            Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                Text(model.name, style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium), color = VaultColors.Text)
                Text(model.meta, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp), color = VaultColors.Dim2)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusPill(model.pill)
            if (model.outdatedText != null) StatusPill(CardPill(AGENT_OUTDATED_PILL, PillLook.RUNNING), stale = true)
        }
        model.outdatedText?.let { OutdatedBox(it) }
        model.health?.let { AgentHealthRow(it.bypass, it.head, it.text, bypassOpen, onToggle = { bypassOpen = !bypassOpen }) }
    }
    // Zone 2: activity and numbers.
    val activity: @Composable () -> Unit = {
        NowBoxView(model.now)
        StatGrid(model.stats)
    }
    // Zone 3: recent games.
    val recent: @Composable () -> Unit = { RecentZone(model) }

    // WP ANDROID-SHEET-BG-1: the padding follows the web card's container query (vaultClientCardPadding).
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val cardPadding = vaultClientCardPadding(maxWidth)
        // WP ANDROID-TWIN-DETAIL-1b: three columns on a list from 806 on, else the zones stack.
        val columns = vaultClientCardColumns(maxWidth)
        Surface(
            color = VaultColors.Surface,
            shape = CardShape,
            // WP ANDROID-SHEET-BG-1: web `.kit .ccard` / `.ccard.warn` (stale 45 % into Line).
            border = vaultClientCardBorder(warn = model.outdatedText != null || model.health?.bypass == true),
            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        ) {
            Column(modifier = Modifier.padding(cardPadding), verticalArrangement = Arrangement.spacedBy(vaultClientCardZoneGap(maxWidth))) {
                if (columns == null) {
                    identity()
                    activity()
                    recent()
                } else {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(VaultClientCardColumnGap)) {
                        listOf(identity, activity, recent).forEachIndexed { index, zone ->
                            Column(
                                modifier = Modifier.weight(columns[index].value),
                                verticalArrangement = Arrangement.spacedBy(VaultClientCardColumnRowGap),
                            ) { zone() }
                        }
                    }
                }

                // Footer, across all columns.
                CardFooter(model, onRename, onRemove)
            }
        }
    }
}

/** The kind icon in its tile (web `.ico`): decoration, the meta line says what it is. */
@Composable
private fun KindIconTile(kind: ClientKind) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(38.dp)
            .clip(IconTileShape)
            .background(VaultColors.Raised)
            .clearAndSetSemantics {},
    ) {
        KindIcon(kind, VaultColors.Accent, 20.dp)
    }
}

/** web `CLIENT_ICONS`, coordinate for coordinate on a 24-unit grid. */
@Composable
private fun KindIcon(kind: ClientKind, color: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension / 24f
        val stroke = Stroke(width = 1.8f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = Offset(x * s, y * s)
        when (kind) {
            ClientKind.AGENT -> {
                drawRoundRect(color, p(3f, 4f), Size(18f * s, 12f * s), CornerRadius(2f * s), style = stroke)
                drawLine(color, p(8f, 20f), p(16f, 20f), stroke.width, StrokeCap.Round)
                drawLine(color, p(12f, 16f), p(12f, 20f), stroke.width, StrokeCap.Round)
            }
            ClientKind.RUNNER -> {
                drawRoundRect(color, p(3f, 5f), Size(18f * s, 6f * s), CornerRadius(2f * s), style = stroke)
                drawRoundRect(color, p(3f, 13f), Size(18f * s, 6f * s), CornerRadius(2f * s), style = stroke)
            }
            ClientKind.ADDRESS -> {
                drawCircle(color, 9f * s, p(12f, 12f), style = stroke)
                drawLine(color, p(3f, 12f), p(21f, 12f), stroke.width, StrokeCap.Round)
                val path = Path().apply {
                    moveTo(12f * s, 3f * s)
                    cubicTo(15f * s, 6f * s, 15f * s, 18f * s, 12f * s, 21f * s)
                    moveTo(12f * s, 3f * s)
                    cubicTo(9f * s, 6f * s, 9f * s, 18f * s, 12f * s, 21f * s)
                }
                drawPath(path, color, style = stroke)
            }
        }
    }
}

/**
 * WP PILL-TONE-1: the tone of a card pill, the web `connectionPill` kinds'
 * default tones (running -> run, cached -> ok, notinuse / unknown ->
 * neutral); the outdated pill is a warning (stale). Was the accent for
 * "Downloading" until then, unlike the web's yellow.
 */
private fun pillTone(look: PillLook, stale: Boolean): StatusTone = when {
    stale -> toneFor(StatusKind.WARN)
    look == PillLook.RUNNING -> toneFor(StatusKind.RUNNING)
    look == PillLook.ONLINE -> toneFor(StatusKind.CACHED)
    else -> toneFor(StatusKind.NOTINUSE)
}

/** Kit `.pill`: dot + word on a rounded chip; the dot is decoration. */
@Composable
private fun StatusPill(pill: CardPill, stale: Boolean = false) {
    val tone = pillTone(pill.look, stale)
    val dot = discColorFor(tone)
    val text = pillTextColor(tone)
    val bg = pillGroundColor(tone)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(bg).padding(start = 8.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
    ) {
        Box(Modifier.size(7.dp).background(dot, CircleShape))
        Text(pill.text, style = MaterialTheme.typography.labelMedium, color = text, modifier = Modifier.padding(start = 6.dp))
    }
}

/**
 * The outdated-agent box (web `.upd`). The web's "Show update command"
 * button opens Add a device, which the app does not have (no install
 * command on the phone), so the box states the versions only.
 */
@Composable
private fun OutdatedBox(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(BoxShape)
            .background(VaultColors.StatusStale.copy(alpha = 0.08f))
            .border(1.dp, VaultColors.StatusStale.copy(alpha = 0.3f), BoxShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Canvas(Modifier.size(18.dp).clearAndSetSemantics {}) {
            val s = size.minDimension / 24f
            val w = 2f * s
            drawLine(VaultColors.StatusStale, Offset(12f * s, 3f * s), Offset(12f * s, 15f * s), w, StrokeCap.Round)
            drawLine(VaultColors.StatusStale, Offset(8f * s, 11f * s), Offset(12f * s, 15f * s), w, StrokeCap.Round)
            drawLine(VaultColors.StatusStale, Offset(16f * s, 11f * s), Offset(12f * s, 15f * s), w, StrokeCap.Round)
            drawLine(VaultColors.StatusStale, Offset(4f * s, 19f * s), Offset(20f * s, 19f * s), w, StrokeCap.Round)
        }
        Column(modifier = Modifier.padding(start = 12.dp)) {
            Text(OUTDATED_BOX_TITLE, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = VaultColors.Text)
            Text(text, style = MaterialTheme.typography.bodySmall, color = VaultColors.Dim)
        }
    }
}

/**
 * The agent health row (web `.agent`): check + "Healthy" + presence line, or
 * "Bypassing the cache" + the careful observation, with the explanation
 * behind a toggle (web: a closed `<details>`). A plain line, not a box
 * inside the card (web `.kit .ccard .agent`, DESIGN.md "One separator per
 * level"). The caller holds [open].
 */
@Composable
private fun AgentHealthRow(bypass: Boolean, head: String, text: String, open: Boolean, onToggle: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row {
            // kit.html draws "✓ Healthy"; the check is drawn, so it never
            // depends on the font having the glyph (web: an SVG).
            if (!bypass) {
                Canvas(Modifier.padding(top = 3.dp, end = 4.dp).size(12.dp).clearAndSetSemantics {}) {
                    val s = size.minDimension / 24f
                    val path = Path().apply {
                        moveTo(5f * s, 12.5f * s)
                        lineTo(10f * s, 17.5f * s)
                        lineTo(19f * s, 7f * s)
                    }
                    drawPath(path, VaultColors.StatusOk, style = Stroke(width = 3f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = if (bypass) VaultColors.StatusStale else VaultColors.StatusOk, fontWeight = FontWeight.Medium)) {
                        append(head)
                    }
                    append("  ")
                    append(text)
                },
                style = MaterialTheme.typography.bodySmall,
                color = VaultColors.Dim,
            )
        }
        if (bypass) {
            TextButton(onClick = onToggle, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
                Text(BYPASS_HINT_SUMMARY, style = MaterialTheme.typography.bodySmall)
            }
            if (open) {
                Text(stringResource(R.string.clients_bypass_explanation), style = MaterialTheme.typography.bodySmall, color = VaultColors.Dim)
            }
        }
    }
}

/** Zone 2's "now" box: raised with title, subline and speed while loading;
 * a dashed box with one line otherwise. */
@Composable
private fun NowBoxView(now: NowBox) {
    when (now) {
        is NowBox.Loading -> LoadingBox(now)
        is NowBox.Idle -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .dashedBorder()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(now.text, style = MaterialTheme.typography.bodyMedium, color = VaultColors.Dim)
        }
    }
}

/** Gap between the loading title and the speed beside it. */
private val NowSpeedGap = 12.dp

/** The width the layout reserves for the speed, so that it does not change
 * with the current value ("9.9 MB/s", "10.0 MB/s"). */
private const val NOW_WIDEST_SPEED = "1023 MB/s"

/** The speed stays beside the title while this many of the title's em are left for it. */
private const val NOW_TITLE_MIN_EM = 4

/**
 * What is loading, with its speed on the right. WP CCARD-LOADING-1: where a
 * speed (it never wraps) can leave the title less than [NOW_TITLE_MIN_EM],
 * as in the three-column card at font 2.0, it goes under the title instead.
 */
@Composable
private fun LoadingBox(now: NowBox.Loading) {
    val titleStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
    val speedStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontSize = 15.sp)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val text: @Composable () -> Unit = {
        Text(now.title, style = titleStyle, color = VaultColors.Text)
        Text(now.sub, style = MaterialTheme.typography.bodySmall, color = VaultColors.Dim)
    }
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().clip(BoxShape).background(VaultColors.Raised).padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        val speedWidth = with(density) { measurer.measure(NOW_WIDEST_SPEED, speedStyle, softWrap = false, maxLines = 1).size.width.toDp() }
        val titleRoom = maxWidth - speedWidth - NowSpeedGap
        val titleMinimum = with(density) { titleStyle.fontSize.toDp() } * NOW_TITLE_MIN_EM
        if (titleRoom < titleMinimum) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Column { text() }
                Text(now.speed, style = speedStyle, color = VaultColors.Accent)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) { text() }
                Text(now.speed, style = speedStyle, color = VaultColors.Accent, modifier = Modifier.padding(start = NowSpeedGap))
            }
        }
    }
}

/** Kit dashed outline (`border:1px dashed var(--line)`; the "+N more" chip's is --line-soft). */
private fun Modifier.dashedBorder(radius: Dp = VaultRadiusM, color: Color = VaultColors.Line): Modifier = drawBehind {
    val w = 1.dp.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(w / 2, w / 2),
        size = Size(size.width - w, size.height - w),
        cornerRadius = CornerRadius(minOf(radius.toPx(), size.minDimension / 2)),
        style = Stroke(width = w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
    )
}

/** Zone 2's three figures in one row (web `.stats`); the hit rate has a meter. */
@Composable
private fun StatGrid(stats: List<CardStat>) {
    if (stats.isEmpty()) return
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val room = (maxWidth - VaultClientCardStatGap * (stats.size - 1)) / stats.size
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(VaultClientCardStatGap)) {
            for (stat in stats) StatCell(stat, room, Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatCell(stat: CardStat, room: Dp, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(stat.label, style = VaultTileKeyStyle)
        FigureText(stat.value, stat.unit, VaultStatValueStyle, room, Modifier.padding(top = VaultStatValueTopGap))
        stat.meter?.let { Meter(it, Modifier.padding(top = VaultMeterTopGap)) }
    }
}

/** `value<small>unit</small>` in [room]; a number wider than that shrinks ([vaultFittingFigure]). */
@Composable
private fun FigureText(value: String, unit: String, style: TextStyle, room: Dp, modifier: Modifier = Modifier) {
    Text(
        buildAnnotatedString {
            append(value)
            if (unit.isNotEmpty()) {
                withStyle(VaultTileUnitStyle) { append(" $unit") }
            }
        },
        style = vaultFittingFigure(value, style, room),
        color = VaultColors.Text,
        modifier = modifier,
    )
}

/** Kit `.meter`: 4dp track, filled to [percent]; decoration (the figure says it). */
@Composable
private fun Meter(percent: Int, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(VaultColors.LineSoft)) {
        Box(Modifier.fillMaxWidth(percent.coerceIn(0, 100) / 100f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(VaultColors.StatusOk))
    }
}

/** Zone 3: "Recently loaded" with game chips and "+N more" (web `.gchip`). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentZone(model: ClientCardView) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel(RECENT_HEADING)
        val recent = model.recent
        when {
            recent == null -> HintText(NO_STATS_TEXT)
            recent.chips.isEmpty() -> HintText(model.noRecent)
            else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (chip in recent.chips) {
                    Text(
                        buildAnnotatedString {
                            append(chip.name)
                            chip.size?.let {
                                withStyle(SpanStyle(color = VaultColors.Dim2, fontFamily = FontFamily.Monospace, fontSize = 11.sp)) { append("  $it") }
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = VaultColors.Text,
                        modifier = Modifier.clip(ChipShape).background(VaultColors.Raised).border(1.dp, VaultColors.LineSoft, ChipShape).padding(ChipPadding),
                    )
                }
                if (recent.more > 0) {
                    Text(
                        moreChipText(recent.more),
                        style = MaterialTheme.typography.bodySmall,
                        color = VaultColors.Dim,
                        modifier = Modifier.dashedBorder(ChipRadius, VaultColors.LineSoft).padding(ChipPadding),
                    )
                }
            }
        }
    }
}

@Composable
private fun HintText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = VaultColors.Dim2)
}

/**
 * Footer (web `.cf`): last-active text (+ bytes not linked to a game) on
 * the left, Rename and Remove agent on the right in the same row -- no
 * band of its own under the text (ANDROID-GAPS-1 review nit). The
 * blocked-remove note and the remove error sit under it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardFooter(model: ClientCardView, onRename: (() -> Unit)?, onRemove: (() -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalDivider(color = VaultColors.LineSoft)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.Center,
        ) {
            val info = if (model.unlinked != null) "${model.lastActive} · ${model.unlinked}" else model.lastActive
            Text(
                info,
                style = MaterialTheme.typography.bodySmall,
                color = VaultColors.Dim,
                modifier = Modifier.align(Alignment.CenterVertically).padding(end = 8.dp),
            )
            val showRename = model.rename && onRename != null
            val showRemove = model.removeId != null && onRemove != null
            if (showRename || showRemove) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (showRename) RenameButton(model.name, onRename!!)
                    if (showRemove) RemoveAgentButton(model.removeId!!, onRemove!!)
                }
            }
        }
        if (model.removeBlocked) HintText(UNREMOVABLE_SLASH_NOTE)
        if (!model.removeError.isNullOrEmpty()) {
            Text(
                text = model.removeError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                // Its own node inside the merged card (review S3), so the
                // live region is announced on its own.
                modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
            )
        }
    }
}

/**
 * WP ANDROID-GAPS-1 (web D15-NAMES): the card's Rename action. A button is
 * its own TalkBack stop inside the merged card and reads "Rename <name>"
 * (web: the button text plus the card's name).
 */
@Composable
private fun RenameButton(name: String, onRename: () -> Unit) {
    val label = stringResource(R.string.clients_rename_button_cd, name)
    OutlinedButton(
        onClick = onRename,
        contentPadding = SmallButtonPadding,
        border = BorderStroke(1.dp, VaultColors.Line),
        modifier = Modifier.semantics { contentDescription = label },
    ) {
        Text(stringResource(R.string.clients_rename_button), style = MaterialTheme.typography.labelMedium, color = VaultColors.Text)
    }
}

/** WP ANDROID-REDESIGN-1a (web CLIENTS-4): "Remove agent" on the card,
 * TalkBack "Remove agent <id>"; opens the same confirm as the PCs sheet. */
@Composable
private fun RemoveAgentButton(clientId: String, onRemove: () -> Unit) {
    val label = stringResource(R.string.clients_remove_agent_button_cd, clientId)
    TextButton(onClick = onRemove, contentPadding = SmallButtonPadding, modifier = Modifier.semantics { contentDescription = label }) {
        Text(stringResource(R.string.clients_remove_agent_button), style = MaterialTheme.typography.labelMedium, color = VaultColors.Dim)
    }
}

/**
 * The page's four tiles (web `.sum`): two per row on a phone, four from
 * 600dp. Each tile reads as one TalkBack item; the outdated pill replaces
 * the Agents detail line when an agent is outdated.
 */
@Composable
internal fun SummaryTiles(tiles: List<SummaryTile>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val perRow = if (maxWidth >= 600.dp) 4 else 2
        val room = (maxWidth - 10.dp * (perRow - 1)) / perRow - VaultTilePadding.calculateLeftPadding(LayoutDirection.Ltr) * 2
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (row in tiles.chunked(perRow)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    for (tile in row) TileView(tile, room, Modifier.weight(1f))
                    repeat(perRow - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun TileView(tile: SummaryTile, room: Dp, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            // WP ANDROID-SHEET-BG-1: web `.kit .tile` / `.kit .tile.hi` (stale 55 % into Line).
            .clip(VaultTileShape)
            .background(VaultColors.Surface)
            .border(1.dp, vaultTileBorderColor(tile.hi), VaultTileShape)
            .padding(VaultTilePadding)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(VaultTileGap),
    ) {
        Text(tile.label, style = VaultTileKeyStyle)
        FigureText(tile.value, tile.unit, VaultTileValueStyle, room)
        tile.meter?.let { Meter(it, Modifier.padding(top = VaultMeterTopGap)) }
        val outdated = tile.outdated
        if (outdated != null && outdated > 0) {
            StatusPill(CardPill(outdatedAgentsPillText(outdated), PillLook.RUNNING), stale = true)
        } else {
            Text(tile.detail, style = VaultTileNoteStyle)
        }
    }
}
