package dev.steamvault.app.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.steamvault.app.net.model.CacheDeletionOut
import dev.steamvault.app.net.model.DeleteMark
import dev.steamvault.app.net.model.GameSummary
import dev.steamvault.app.polling.PollingIntervals
import dev.steamvault.app.repo.CacheRepository
import dev.steamvault.app.repo.GamesRepository
import dev.steamvault.app.ui.library.logic.BEING_DELETED_TEXT
import dev.steamvault.app.ui.library.logic.DeleteEvent
import dev.steamvault.app.ui.library.logic.DeleteItem
import dev.steamvault.app.ui.library.logic.DeleteOutcome
import dev.steamvault.app.ui.library.logic.DeleteRunReport
import dev.steamvault.app.ui.library.logic.deleteNoticeText
import dev.steamvault.app.ui.library.logic.deletingText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The two requests [CacheDeletes] makes. */
class CacheDeleteSource(
    val delete: suspend (DeleteItem) -> CacheDeletionOut,
    val games: suspend () -> List<GameSummary>,
)

/** [CacheDeleteSource] on the app's repositories, real or demo. A grouped
 * delete sends exactly the confirmed members. */
fun cacheDeleteSource(cache: CacheRepository, games: GamesRepository) = CacheDeleteSource(
    delete = { item ->
        val members = item.members
        if (members != null) cache.deleteWithPackages(item.appid, members) else cache.delete(item.appid)
    },
    games = { games.list() },
)

/** A result the user has not seen inside the app yet. */
data class DeleteNotice(val id: Long, val text: String, val warn: Boolean)

/**
 * The running and waiting cache deletes of one server (WP DELETE-BG-1b, twin
 * of web `createCacheDeletes` + `delete-singleton.js`). Owned by the process
 * ([CacheDeletesHolder]), not by a screen: leaving the Library, closing the
 * sheet or a rotation changes nothing.
 *
 * - One DELETE at a time, in the order confirmed; a failure does not block
 *   the next one. Two deletes at once could race on a depot both games use.
 * - [marks] says which apps are being deleted. A mark ends when a games list
 *   REQUESTED AFTER the answer has arrived, so a card never shows "Current"
 *   between "Deleting…" and the freed state. The app has no shared store, so
 *   this class reads that list itself and hands it to the screens
 *   ([onFreshGames]) in the same step that removes the mark.
 * - Results go to [onResult] (the system notification) and, until seen, to
 *   [notices] (the snackbar): the notification permission may be missing.
 *
 * Main thread only, like every controller. Nothing here outlives the
 * process: the request on its way is finished by the server, waiting ones
 * are lost with it.
 */
class CacheDeletes(
    /** Swapped when the same server gets a new client (rotation, new key);
     * the next request uses it. */
    var source: CacheDeleteSource,
    private val scope: CoroutineScope,
    private val onResult: (DeleteEvent) -> Unit = {},
) {
    private class Run(var left: Int) {
        val report = DeleteRunReport()
    }

    private class Waiting(val item: DeleteItem, val run: Run)

    /** appid -> its delete waits or is out. Compose-observable. */
    var marks by mutableStateOf<Map<Int, DeleteMark>>(emptyMap())
        private set

    /** Results not shown inside the app yet, oldest first. */
    var notices by mutableStateOf<List<DeleteNotice>>(emptyList())
        private set

    private val queue = ArrayDeque<Waiting>()
    private var sending = false
    private var nextNoticeId = 0L
    private val freshListeners = LinkedHashSet<(List<GameSummary>) -> Unit>()

    /** Number of the last games list asked for, and of the newest one handed out. */
    private var asked = 0
    private var handedOut = 0

    fun isDeleting(appid: Int): Boolean = appid in marks

    /** Any delete running, waiting, or not yet seen in fresh data. */
    val hasActive: Boolean get() = marks.isNotEmpty()

    /**
     * Mark the games and queue their deletes; the first one goes out at once
     * when nothing else is on its way.
     * @return the accepted items: one with an app already being deleted is dropped.
     */
    fun start(items: List<DeleteItem>): List<DeleteItem> {
        val accepted = mutableListOf<DeleteItem>()
        for (item in items) {
            if (item.appids.any { it in marks }) continue
            mark(item, DeleteMark.QUEUED)
            accepted.add(item)
        }
        val run = Run(left = accepted.size)
        for (item in accepted) queue.addLast(Waiting(item, run))
        if (!sending) sendNext()
        return accepted
    }

    /** The toast after [start] accepted [accepted]. */
    fun startText(accepted: List<DeleteItem>): String = when {
        accepted.isEmpty() -> BEING_DELETED_TEXT
        else -> deletingText(accepted, queued = accepted.all { marks[it.appid] == DeleteMark.QUEUED })
    }

    private fun mark(item: DeleteItem, mark: DeleteMark) {
        marks = marks + item.appids.associateWith { mark }
    }

    private fun sendNext() {
        val next = queue.removeFirstOrNull()
        sending = next != null
        if (next == null) return
        mark(next.item, DeleteMark.RUNNING)
        scope.launch {
            val outcome = try {
                DeleteOutcome(next.item, result = source.delete(next.item))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DeleteOutcome(next.item, error = e)
            }
            scope.launch { release(next.item, failed = outcome.error != null) }
            report(next.run.report.settled(outcome))
            next.run.left--
            if (next.run.left == 0) report(next.run.report.finish())
            sendNext()
        }
    }

    private fun report(events: List<DeleteEvent>) {
        for (event in events) {
            notices = notices + DeleteNotice(nextNoticeId++, deleteNoticeText(event), warn = event.type.problem)
            // A notification that cannot be posted never stops the queue.
            runCatching { onResult(event) }
        }
    }

    /** End the mark once a games list requested from here on has arrived.
     * After a [failed] delete a failed read ends it too: nothing changed.
     * With the server gone it tries again [READ_RETRIES] times, each wait
     * twice as long as the one before, then ends the mark as well: the open
     * screen's own next refresh brings the new list. */
    private suspend fun release(item: DeleteItem, failed: Boolean) {
        var retries = if (failed) 0 else READ_RETRIES
        var wait = PollingIntervals.GAMES_MS
        while (true) {
            val number = ++asked
            val rows = try {
                source.games()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (rows != null) {
                // An answer older than one already handed out is not handed
                // out again: it would bring back a game deleted since.
                if (number > handedOut) {
                    handedOut = number
                    for (listener in freshListeners.toList()) listener(rows)
                }
                break
            }
            if (retries-- == 0) break
            delay(wait)
            wait *= 2
        }
        marks = marks - item.appids
    }

    /** [listener] gets every games list read here, before the mark it ends
     * is removed. @return unsubscribe. */
    fun onFreshGames(listener: (List<GameSummary>) -> Unit): () -> Unit {
        freshListeners.add(listener)
        return { freshListeners.remove(listener) }
    }

    fun dismissNotice(id: Long) {
        notices = notices.filterNot { it.id == id }
    }

    /** The connection is gone: what waits is dropped, the request on its way
     * is finished by its server without a report here. */
    fun shutdown() {
        scope.cancel()
        queue.clear()
        marks = emptyMap()
        notices = emptyList()
    }

    private companion object {
        /** 15 s to 4 min apart, just under 8 minutes together. */
        const val READ_RETRIES = 5
    }
}

/**
 * The process's one [CacheDeletes] (held by `MainActivity`'s companion).
 * The same server keeps it, also with a new client; another server,
 * Disconnect and every demo session start over.
 */
class CacheDeletesHolder(
    private val newScope: () -> CoroutineScope = { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) },
) {
    var current by mutableStateOf<CacheDeletes?>(null)
        private set
    private var server: String? = null

    /** The last real server, also while the demo runs; none after Disconnect. */
    private var lastServer: String? = null

    /** @return `true` when this replaced another server: its results may
     * still be in the tray. */
    fun connect(serverAddress: String, source: CacheDeleteSource, onResult: (DeleteEvent) -> Unit): Boolean {
        val otherServer = lastServer != null && lastServer != serverAddress
        lastServer = serverAddress
        val kept = current
        if (kept != null && server == serverAddress) {
            kept.source = source
        } else {
            replace(serverAddress, CacheDeletes(source, newScope(), onResult))
        }
        return otherServer
    }

    /** Demo mode: nothing leaves the app, no system notification either. */
    fun connectDemo(source: CacheDeleteSource) = replace(null, CacheDeletes(source, newScope()))

    fun disconnect() {
        lastServer = null
        replace(null, null)
    }

    private fun replace(serverAddress: String?, next: CacheDeletes?) {
        current?.shutdown()
        server = serverAddress
        current = next
    }
}
