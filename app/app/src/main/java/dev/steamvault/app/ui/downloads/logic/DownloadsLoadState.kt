package dev.steamvault.app.ui.downloads.logic

import dev.steamvault.app.ui.traffic.logic.emptyHistoryText

/**
 * What Downloads says while a list has no rows (WP STATE-TRUTH-1-ANDROID,
 * twin of web `views/downloads.js`, WP STATE-TRUTH-1): "nothing there" only
 * when an answer said so, "Loading ..." before the first answer, "Could not
 * load ..." after a failed one. Once an answer is in, a failed refresh
 * changes nothing here: the older data stays on screen.
 *
 * WP STATE-TRUTH-NITS-2, deviation from the web: the page's error banner
 * states the cause once, so a list below it that failed for the same reason
 * says only [NOT_LOADED_TEXT] (still not "empty"). A list with a cause of
 * its own keeps its full sentence.
 *
 * **Verbatim-port exception (app/README.md "String resources").** Every
 * other literal is the web view's own, pinned by equality in
 * `DownloadsLoadStateTest` and against the web source in
 * `StateTruthWiringTest`. Pure: no Compose.
 */

/** A failed History fetch is asked again by a jobs poll, at most this often (web `HISTORY_RETRY_MS`). */
const val HISTORY_RETRY_MS = 15_000L

/** Instead of a cause the page's error banner already states. */
const val NOT_LOADED_TEXT = "Not loaded."

/** What a failed request's message starts with: "GET /v1/jobs failed". */
private val REQUEST_PREFIX = Regex("^[A-Z]+ \\S+ failed")

/** Whether two error texts name the same cause, whichever route each one asked. */
fun sameCause(a: String?, b: String?): Boolean =
    a != null && b != null && a.replace(REQUEST_PREFIX, "") == b.replace(REQUEST_PREFIX, "")

/** The line of an empty Active or Queue list (web `emptyJobsText`); [what] is
 * "downloads" or "the queue". [error] is the jobs poll's, which the banner shows. */
fun emptyJobsText(what: String, emptyText: String, known: Boolean, error: String?): String = when {
    known -> emptyText
    error != null -> NOT_LOADED_TEXT
    else -> "Loading $what…"
}

/** The same for the History list, which has its own `?range=` fetch (web
 * `emptyHistoryBoxText`); [banner] is the error the page's banner shows. */
fun emptyHistoryBoxText(range: String, loaded: Boolean, error: String?, banner: String?): String = when {
    loaded -> emptyHistoryText(range)
    sameCause(error, banner) -> NOT_LOADED_TEXT
    error != null -> "Could not load history: $error"
    else -> "Loading history…"
}

/** The line above rows that come only from the 20-job poll, because the
 * range's own fetch failed; `null` when there is nothing to say (web
 * `partialHistoryText`). Under a [banner] with the same cause it leaves the cause out. */
fun partialHistoryText(loaded: Boolean, error: String?, banner: String?): String? = when {
    error == null || loaded -> null
    sameCause(error, banner) -> "Could not load the full history."
    else -> "Could not load the full history: $error"
}

/** The subline while no jobs answer is in ("Idle" would be a claim about
 * jobs nobody has seen yet); `null` once one is (web `subtitleText`). */
fun jobsUnknownSubtitle(known: Boolean, error: String?): String? = when {
    known -> null
    error != null -> "Could not load downloads."
    else -> "Loading downloads…"
}
