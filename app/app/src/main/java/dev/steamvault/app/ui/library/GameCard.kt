package dev.steamvault.app.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.steamvault.app.R
import dev.steamvault.app.ui.library.logic.GameCardModel
import dev.steamvault.app.ui.library.logic.InstalledBadge
import dev.steamvault.app.ui.library.logic.StatusActionType
import dev.steamvault.app.ui.library.logic.capsulePillHasGround
import dev.steamvault.app.ui.library.logic.cardIconKind
import dev.steamvault.app.ui.library.logic.deletingWord
import dev.steamvault.app.ui.library.logic.showsUpdateBadge
import dev.steamvault.app.ui.library.logic.toolAppStateWordFor
import dev.steamvault.app.ui.status.StatusIcon
import dev.steamvault.app.ui.status.StatusIconSize
import dev.steamvault.app.ui.status.StatusKind
import dev.steamvault.app.ui.theme.VaultColors
import dev.steamvault.app.ui.theme.VaultCoverPillGround
import dev.steamvault.app.ui.theme.VaultCoverShape

/**
 * One grid cell (2/3-column layouts) — the mockup's capsule pill: status
 * icon + size, one tappable object over the artwork (docs/design/
 * vault-app-mockup-NOTES.md round 6, "The capsule pill"). See
 * `ui/library/logic/GameCardModel.kt`'s kdoc for why this composable is
 * skip-safe across a poll tick as long as [model] compares equal.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun GameCard(
    model: GameCardModel,
    selecting: Boolean,
    onOpen: (Int) -> Unit,
    onLongPress: (Int) -> Unit,
    onToggleSelect: (Int) -> Unit,
    onAction: (Int, StatusActionType) -> Unit,
    modifier: Modifier = Modifier,
    /** WP TOOL-APPS-2d: the narrow (3-column) grid -- the "Never played"
     * pill reads "Unplayed" there. */
    compact: Boolean = false,
) {
    // WP APP-FIX-CARD: the fallback tile's title keeps clear of the capsule
    // pill (bottom) and the update badge (top). Both are measured, not
    // guessed: their heights follow the font scale.
    val density = LocalDensity.current
    var pillHeight by remember { mutableStateOf(0.dp) }
    var badgeHeight by remember { mutableStateOf(0.dp) }
    val titleInsets = PaddingValues(
        top = if (showsUpdateBadge(model)) badgeHeight else 0.dp,
        bottom = pillHeight,
    )
    Column(
        modifier = modifier
            .combinedClickable(
                onClick = { if (selecting) onToggleSelect(model.appid) else onOpen(model.appid) },
                onLongClick = { onLongPress(model.appid) },
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(VaultCoverShape),
        ) {
            CoverArtImage(
                coverUrl = model.coverUrl,
                cachedCoverUrl = model.cachedCoverUrl,
                name = model.name,
                fallbackHues = model.fallbackHues,
                shape = VaultCoverShape,
                fallbackTitleInsets = titleInsets,
                fallbackTitleMaxLines = FALLBACK_TITLE_MAX_LINES,
                // WP API-FIX-4: a Steam tool app is shown muted, not hidden
                // (web `.card.tool .cap`).
                modifier = Modifier.fillMaxSize().alpha(if (model.toolApp) TOOL_APP_COVER_ALPHA else 1f),
            )

            if (selecting) {
                Checkbox(
                    checked = model.selected,
                    onCheckedChange = { onToggleSelect(model.appid) },
                    modifier = Modifier.align(Alignment.TopStart),
                )
            }

            // WP UPD-3: top END -- the selection checkbox owns top start,
            // and the start padding keeps the badge's width clear of it.
            // WP UPD-6: only where the status word does not already say it.
            if (showsUpdateBadge(model)) {
                UpdateAvailableBadge(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .onSizeChanged { badgeHeight = with(density) { it.height.toDp() } }
                        .padding(start = UPDATE_BADGE_START_CLEARANCE, top = 6.dp, end = 6.dp),
                )
            }

            // WP TOOL-APPS-2d: the status pill, then the "Never played"
            // pill to its right (web `.capbadges`). A FlowRow: where even
            // "Unplayed" does not fit beside the status pill (3-column grid,
            // large font) it moves onto its own line instead of being
            // ellipsized. The block's height is what the fallback title
            // keeps clear of.
            FlowRow(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .onSizeChanged { pillHeight = with(density) { it.height.toDp() } }
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CapsulePill(model = model, onAction = onAction, selecting = selecting)
                if (model.neverPlayed) NeverPlayedPill(compact = compact)
            }
        }
        Text(
            text = model.name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
        )
        // Mockup round 6: "the grids got the status word back" -- the pill
        // carries icon + size, the meta row underneath carries the word, so
        // nothing in the roomier layouts is said only once via colour/shape.
        // WP CACHE-COMPLETE-1c: the 3-column grid uses the compact
        // completeness word ("Partial 42%", web `.grid.cols3 .stcompact`).
        Text(
            text = cardStatusWord(model, compact = compact),
            style = MaterialTheme.typography.labelSmall,
            color = cardStatusWordColor(model),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        // WP TOOL-APPS-2d: "+N content packages · N failed" on a group card.
        GroupPackagesLine(model)
        // WP AG-3: nothing rendered at all for InstalledBadge.NoSignal --
        // "no fresh signal" is not the same claim as "not installed
        // anywhere" (ui/library/logic/InstalledState.kt's copy rule).
        // ANDROID-INSTALLED-NITS-1: spoken like web `installedAriaFragment`
        // (and the list row): every client by name, and no second "not
        // cached" after a "Not cached" status word. No visual change.
        val installedSpoken = installedBadgeSpokenText(model.installedBadge, model.kind, model.installedNames)
        installedBadgeText(model.installedBadge)?.let { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = if (model.installedBadge is InstalledBadge.InstalledNotCached) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { if (installedSpoken != null) contentDescription = installedSpoken },
            )
        }
    }
}

/** WP API-FIX-4: cover opacity of a Steam tool app's card (web `.card.tool
 * .cap{ opacity:.55 }`). */
internal const val TOOL_APP_COVER_ALPHA = 0.55f

/** Test tag of the capsule pill (its bounds, without the outer padding). */
internal const val CAPSULE_PILL_TAG = "capsule-pill"

/** The card/list-row status word: [TOOL_APP_STATE_WORD] while a Steam tool
 * app shows the NOTINUSE kind (WP API-FIX-4), otherwise the kind's own label
 * -- decided by [toolAppStateWordFor] from the computed kind, so a live job
 * reads "Downloading". */
@Composable
internal fun cardStatusWord(model: GameCardModel, compact: Boolean = false): String =
    // WP DELETE-BG-1b: "Deleting…" / "Delete queued" before anything else.
    model.deleteMark?.let { deletingWord(it) } ?: if (model.updateState) {
        // WP UPD-6: "Update available" instead of "Current".
        stringResource(R.string.library_update_available_badge)
    } else {
        // WP CACHE-COMPLETE-1c: "Partially cached N%" / "Cached · not
        // verified" (compact: "Partial N%" / "Not verified") instead of
        // "Current".
        model.completeness?.let { if (compact) it.compact else it.word }
            ?: toolAppStateWordFor(model.kind, model.notOwned)
            ?: stringResource(model.kind.labelRes)
    }

/** The card's status word colour, twin of web kit.css `.kit .stt .state`
 * (card word rule, operator decision 2026-11-21 Weg A, docs/design/rc20/
 * README.md): the alert and grey states take the tone of their pill and
 * disc -- orange for the update state (WP UPD-6, web `tx-stale`) and
 * "Partially cached" (`tx-partial`), red for Failed (`tx-error`), the
 * StatusNone grey for "Not cached" and "Cached · not verified" (WP
 * PILL-TONE-1, `tx-none` / `tx-unverified`, 5.63:1 on Surface); the muted
 * text colour for Current and the active states, whose dot carries the
 * tone. */
@Composable
internal fun cardStatusWordColor(model: GameCardModel): Color = when (cardIconKind(model)) {
    StatusKind.STALE, StatusKind.PARTIAL -> VaultColors.StatusStale
    StatusKind.ERROR -> VaultColors.StatusDanger
    StatusKind.NONE, StatusKind.UNVERIFIED -> VaultColors.StatusNone
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** The status icon + size pill riding on the cover art (round-6 "one object
 * instead of a colour dot plus a duplicate line"). Inert (no click target)
 * for kinds with no honest action, and always inert while multi-selecting
 * (a tap must toggle selection, mockup parity — `model.action` is already
 * `null` in that case, see `GameStatus.kt::statusAction`). */
@Composable
private fun CapsulePill(
    model: GameCardModel,
    onAction: (Int, StatusActionType) -> Unit,
    selecting: Boolean,
    modifier: Modifier = Modifier,
) {
    val action = model.action
    val clickableModifier = if (!selecting && action != null) {
        Modifier.clickable { onAction(model.appid, action.type) }
    } else {
        Modifier
    }
    // WP WEB-FIX-9: the ground only behind a number; an icon-only pill is
    // the bare status disc with symmetric padding (keeps the tap target).
    val hasGround = capsulePillHasGround(model)
    val groundModifier = if (hasGround) Modifier.background(VaultCoverPillGround) else Modifier
    Row(
        modifier = modifier
            .testTag(CAPSULE_PILL_TAG)
            .clip(RoundedCornerShape(50))
            .then(groundModifier)
            .then(clickableModifier)
            .padding(horizontal = if (hasGround) 6.dp else 3.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusIcon(kind = cardIconKind(model), size = StatusIconSize.SMALL, spokenLabel = cardStatusWord(model))
        if (hasGround && model.sizeLabel != null) {
            Text(
                text = model.sizeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = VaultColors.Text,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}
