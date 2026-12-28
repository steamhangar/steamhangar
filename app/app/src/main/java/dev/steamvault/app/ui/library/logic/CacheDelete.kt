package dev.steamvault.app.ui.library.logic

import dev.steamvault.app.net.error.VaultApiError
import dev.steamvault.app.net.model.CacheDeletionOut
import dev.steamvault.app.net.model.DeleteMark
import dev.steamvault.app.net.model.GameSummary
import java.io.IOException

/**
 * Background cache deletes, the pure half (WP DELETE-BG-1b, twin of web
 * `lib/cache-delete.js`): the texts, the mark on the rows and the result
 * entries of one run. Who sends the requests, and in which order, is
 * `ui/library/CacheDeletes.kt`.
 *
 * **String-resource rule, exception recorded** (same as `BulkPlan.kt`): the
 * phrases below are a word-for-word port of the web module and stay Kotlin
 * literals; `CacheDeleteTest` compares them. The sentences that differ
 * on Android ("keep the app open", where the result shows up) are in
 * `strings.xml`.
 */

/** The state word of a game being deleted (card, sheet, package row). */
const val DELETING_WORD = "Deleting…"

/** The same while the game waits for another delete to finish. */
const val DELETE_QUEUED_WORD = "Delete queued"

/** Why a download or a second delete cannot be started meanwhile. */
const val BEING_DELETED_TEXT = "This game is being deleted from the cache. Try again when that is done."

const val MEMBERS_CHANGED_TEXT =
    "The list of content packages changed, so nothing was deleted. Open the game to check the list and confirm again."

const val NO_ANSWER_TEXT = "No answer from the server. It may still finish the delete; the Library shows the result."

/** This many problem games of one run get an entry of their own. */
const val PROBLEM_ENTRIES_MAX = 5

/** Names listed in the folded problem entry. */
private const val PROBLEM_NAMES_MAX = 3

/**
 * One confirmed delete.
 * @property name the display name, for the entries.
 * @property members a grouped delete's confirmed app ids (parent included),
 *   sent exactly as they are; null = a plain delete.
 */
data class DeleteItem(val appid: Int, val name: String, val members: List<Int>? = null) {
    /** Every app this delete touches. */
    val appids: Set<Int> get() = setOf(appid) + members.orEmpty()
}

/** The word of a marked row. */
fun deletingWord(mark: DeleteMark): String = if (mark == DeleteMark.QUEUED) DELETE_QUEUED_WORD else DELETING_WORD

private fun games(n: Int): String = "$n ${if (n == 1) "game" else "games"}"

private fun freed(bytes: Long): String = "Freed ${formatBytesGB(bytes) ?: "0 GB"}."

/** The start toast: "Deleting Emberreach…" / "Deleting 12 games…", or
 * "Delete queued: Emberreach" while another delete is out. */
fun deletingText(items: List<DeleteItem>, queued: Boolean = false): String {
    val what = items.singleOrNull()?.name ?: games(items.size)
    return if (queued) "$DELETE_QUEUED_WORD: $what" else "Deleting $what…"
}

/** [rows] with the mark of every app being deleted. Always derived from the
 * server's rows, so a refresh neither loses nor keeps a mark. */
fun markDeleting(rows: List<GameSummary>, marks: Map<Int, DeleteMark>): List<GameSummary> =
    if (marks.isEmpty()) rows else rows.map { g -> marks[g.appid]?.let { g.copy(deleteMark = it) } ?: g }

/** The mark of a card: set when any member is marked, "queued" only while
 * every marked member still waits. */
fun groupDeleteMark(members: List<GameSummary>): DeleteMark? {
    val marks = members.mapNotNull { it.deleteMark }
    return when {
        marks.isEmpty() -> null
        marks.all { it == DeleteMark.QUEUED } -> DeleteMark.QUEUED
        else -> DeleteMark.RUNNING
    }
}

/** No answer to the DELETE: the network failed, this client stopped waiting
 * (a timeout, also one while the answer is read), or the proxy in front of
 * the server gave up (502, 504). The server may still be deleting. */
private fun isNoAnswer(error: Throwable): Boolean = when (error) {
    is IOException -> true
    is VaultApiError -> error.kind == VaultApiError.KIND_NETWORK || error.status == 502 || error.status == 504
    else -> false
}

private const val MAX_DETAIL_CHARS = 300
private val WHITESPACE = Regex("\\s+")

/** The server's reason on one line and not longer than a notification can
 * hold, unless it is a page or an object: the client keeps a body it cannot
 * read as a reason as raw text. */
private fun plainDetail(error: VaultApiError): String? =
    error.detail?.trim()?.takeIf { it.isNotEmpty() && it.first() !in "<{[" }
        ?.replace(WHITESPACE, " ")
        ?.let { if (it.length > MAX_DETAIL_CHARS) it.take(MAX_DETAIL_CHARS - 1).trimEnd() + "…" else it }

/** Why a delete failed, as shown to the user. */
fun deleteErrorText(error: Throwable): String = when {
    error is VaultApiError && isMembersMismatch(error) -> MEMBERS_CHANGED_TEXT
    isNoAnswer(error) -> NO_ANSWER_TEXT
    else -> (error as? VaultApiError)?.let { plainDetail(it) } ?: error.message ?: "Request failed"
}

/** The entry types (web `DELETE_EVENT`) with the web's status word
 * (`notification-log.js`). [problem] = needs a look, shown as a warning. */
enum class DeleteEventType(val word: String, val problem: Boolean) {
    FINISHED("Deleted", false),
    PARTIAL("Partly deleted", true),
    FAILED("Delete failed", true),
    NO_ANSWER("No answer", true),
    KEPT("Files kept", false),
    BULK_FINISHED("Deleted", false),
    BULK_KEPT("Files kept", false),
    BULK_PROBLEMS("Delete failed", true),
}

/**
 * One result entry.
 * @property who the game's name, or "12 games" / "3 more games".
 * @property appid the game a tap opens; null for a summary (opens the Library).
 */
data class DeleteEvent(
    val type: DeleteEventType,
    val who: String,
    val text: String,
    val appid: Int? = null,
    val bytes: Long = 0,
)

/** How one request ended: exactly one of [result] and [error] is set. */
data class DeleteOutcome(val item: DeleteItem, val result: CacheDeletionOut? = null, val error: Throwable? = null)

/** Nothing was freed because every depot is shared with a cached game. */
private fun keptEverything(result: CacheDeletionOut): Boolean =
    result.total_bytes_freed == 0L && result.deleted_depots.isEmpty() && result.skipped_shared.isNotEmpty()

/** One settled delete as an entry; the freed space is the server's figure. */
internal fun outcomeEvent(outcome: DeleteOutcome): DeleteEvent {
    val item = outcome.item
    fun event(type: DeleteEventType, text: String, bytes: Long = 0) = DeleteEvent(type, item.name, text, item.appid, bytes)
    val result = outcome.result ?: run {
        val error = outcome.error ?: IllegalStateException("Request failed")
        return event(if (isNoAnswer(error)) DeleteEventType.NO_ANSWER else DeleteEventType.FAILED, deleteErrorText(error))
    }
    val bytes = result.total_bytes_freed
    val failed = result.failed.size
    return when {
        failed > 0 -> event(
            DeleteEventType.PARTIAL,
            "${freed(bytes)} ${if (failed == 1) "1 depot" else "$failed depots"} could not be deleted completely.",
            bytes,
        )
        keptEverything(result) -> event(DeleteEventType.KEPT, "Nothing deleted, other games still use its files.")
        else -> event(DeleteEventType.FINISHED, freed(bytes), bytes)
    }
}

/** The successes of a run as one entry (none, or the game's own, as is). */
private fun successEvents(done: List<DeleteEvent>): List<DeleteEvent> {
    if (done.size < 2) return done
    val kept = done.count { it.type == DeleteEventType.KEPT }
    val who = games(done.size)
    if (kept == done.size) {
        return listOf(DeleteEvent(DeleteEventType.BULK_KEPT, who, "Nothing deleted, other games still use their files."))
    }
    val keptText = if (kept == 0) {
        ""
    } else {
        " ${games(kept)} freed nothing, other games still use ${if (kept == 1) "its" else "their"} files."
    }
    return listOf(DeleteEvent(DeleteEventType.BULK_FINISHED, who, freed(done.sumOf { it.bytes }) + keptText))
}

/** The problems beyond the entries of their own, as one entry. */
private fun foldedProblems(rest: List<DeleteEvent>): List<DeleteEvent> {
    if (rest.size < 2) return rest
    val names = rest.take(PROBLEM_NAMES_MAX).joinToString(", ") { it.who }
    val more = rest.size - PROBLEM_NAMES_MAX
    return listOf(
        DeleteEvent(
            DeleteEventType.BULK_PROBLEMS,
            "${rest.size} more games",
            "Not deleted completely: $names${if (more > 0) " and $more more" else ""}. First problem: ${rest.first().text}",
        ),
    )
}

/** The entries of one confirmed run: a problem at once (the first
 * [PROBLEM_ENTRIES_MAX]), the rest and the successes at the end. */
class DeleteRunReport {
    private val done = mutableListOf<DeleteEvent>()
    private val rest = mutableListOf<DeleteEvent>()
    private var shown = 0

    /** The entries to show right after [outcome]. */
    fun settled(outcome: DeleteOutcome): List<DeleteEvent> {
        val event = outcomeEvent(outcome)
        when {
            !event.type.problem -> done.add(event)
            shown >= PROBLEM_ENTRIES_MAX -> rest.add(event)
            else -> {
                shown++
                return listOf(event)
            }
        }
        return emptyList()
    }

    /** The entries at the end of the run. */
    fun finish(): List<DeleteEvent> = foldedProblems(rest) + successEvents(done)
}

/** The entry as one sentence inside the app (web `deleteAnnouncement`; the
 * folded problems carry their whole text, the system tray may be off). */
fun deleteNoticeText(event: DeleteEvent): String = when (event.type) {
    DeleteEventType.FINISHED, DeleteEventType.BULK_FINISHED -> "Deleted ${event.who}. ${event.text}"
    else -> "${event.who}: ${event.text}"
}
