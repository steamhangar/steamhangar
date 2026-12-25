package dev.steamvault.app.ui.downloads.logic

import dev.steamvault.app.ui.traffic.logic.emptyHistoryText

/**
 * What Downloads says while a list has no rows (WP STATE-TRUTH-1-ANDROID,
 * twin of web `views/downloads.js`, WP STATE-TRUTH-1): "nothing there" only
 * when an answer said so, "Loading ..." before the first answer, "Could not
 * load ..." after a failed one. Once an answer is in, a failed refresh
 * changes nothing here: the older data stays on screen.
 *
 * **Verbatim-port exception (app/README.md "String resources").** Every
 * literal is the web view's own, pinned by equality in
 * `DownloadsLoadStateTest` and against the web source in
 * `StateTruthWiringTest`. Pure: no Compose.
 */

/** A failed History fetch is asked again by a jobs poll, at most this often (web `HISTORY_RETRY_MS`). */
const val HISTORY_RETRY_MS = 15_000L

/** The line of an empty Active or Queue list (web `emptyJobsText`); [what] is "downloads" or "the queue". */
fun emptyJobsText(what: String, emptyText: String, known: Boolean, error: String?): String = when {
    known -> emptyText
    error != null -> "Could not load $what: $error"
    else -> "Loading $what…"
}

/** The same for the History list, which has its own `?range=` fetch (web `emptyHistoryBoxText`). */
fun emptyHistoryBoxText(range: String, loaded: Boolean, error: String?): String = when {
    loaded -> emptyHistoryText(range)
    error != null -> "Could not load history: $error"
    else -> "Loading history…"
}

/** The line above rows that come only from the 20-job poll, because the
 * range's own fetch failed; `null` when there is nothing to say (web
 * `partialHistoryText`). */
fun partialHistoryText(loaded: Boolean, error: String?): String? =
    if (error != null && !loaded) "Could not load the full history: $error" else null

/** The subline while no jobs answer is in ("Idle" would be a claim about
 * jobs nobody has seen yet); `null` once one is (web `subtitleText`). */
fun jobsUnknownSubtitle(known: Boolean, error: String?): String? = when {
    known -> null
    error != null -> "Could not load downloads."
    else -> "Loading downloads…"
}
