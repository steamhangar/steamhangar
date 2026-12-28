package dev.steamvault.app.ui.library.logic

import dev.steamvault.app.net.error.VaultApiError
import dev.steamvault.app.net.model.DeleteMark
import dev.steamvault.app.net.model.GameSummary
import dev.steamvault.app.ui.library.bulkDeletableCards
import dev.steamvault.app.ui.library.deleteError
import dev.steamvault.app.ui.library.deletedOut
import dev.steamvault.app.ui.library.keptOut
import dev.steamvault.app.ui.library.membersChanged
import dev.steamvault.app.ui.status.StatusKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException

/** WP DELETE-BG-1b: texts, marks and result entries, with the expected
 * values of `web/tests/cache-delete.test.js`. */
class CacheDeleteTest {

    private fun item(appid: Int, name: String = "Game $appid") = DeleteItem(appid, name)

    private fun ok(appid: Int, gib: Long, failed: Int = 0) = DeleteOutcome(item(appid), result = deletedOut(appid, gib, failed))

    private fun kept(appid: Int) = DeleteOutcome(item(appid), result = keptOut(appid))

    private fun failed(appid: Int, error: Throwable = deleteError(500, "disk error")) = DeleteOutcome(item(appid), error = error)

    private fun entries(outcomes: List<DeleteOutcome>): List<DeleteEvent> {
        val report = DeleteRunReport()
        return outcomes.flatMap { report.settled(it) } + report.finish()
    }

    // ---- texts ----------------------------------------------------------

    @Test
    fun `start texts`() {
        assertEquals("Deleting Emberreach…", deletingText(listOf(item(1, "Emberreach"))))
        assertEquals("Deleting 12 games…", deletingText((1..12).map { item(it) }))
        assertEquals("Delete queued: Emberreach", deletingText(listOf(item(1, "Emberreach")), queued = true))
        assertEquals("Delete queued: 2 games", deletingText(listOf(item(1), item(2)), queued = true))
        assertEquals("Deleting…", deletingWord(DeleteMark.RUNNING))
        assertEquals("Delete queued", deletingWord(DeleteMark.QUEUED))
    }

    @Test
    fun `MUTATION PIN -- no answer is not a failure, and a raw body is never shown`() {
        val noAnswer = "No answer from the server. It may still finish the delete; the Library shows the result."
        val cases = listOf(
            VaultApiError.network("DELETE", "/v1/cache/1", SocketTimeoutException("timeout")),
            // The answer's body is read outside the client's own mapping.
            IOException("unexpected end of stream"),
            deleteError(502, "<html><body>Bad Gateway</body></html>"),
            deleteError(504, "<html><body>Gateway Timeout</body></html>"),
        )
        for (error in cases) {
            val event = outcomeEvent(failed(1, error))
            assertEquals("$error", DeleteEventType.NO_ANSWER, event.type)
            assertEquals("$error", noAnswer, event.text)
        }
        assertEquals("disk error", deleteErrorText(deleteError(500, "disk error")))
        assertEquals("DELETE /v1/cache/1 failed (500)", deleteErrorText(deleteError(500, "<html>boom</html>")))
        assertEquals("DELETE /v1/cache/1 failed (422)", deleteErrorText(deleteError(422, """[{"msg":"bad"}]""")))
        assertEquals("DELETE /v1/cache/1 failed (500)", deleteErrorText(deleteError(500, null)))
        assertEquals("Request failed", deleteErrorText(IllegalStateException()))
    }

    @Test
    fun `MUTATION PIN -- a changed package list says so and leads to the game, a job conflict keeps the server's reason`() {
        val changed = outcomeEvent(DeleteOutcome(DeleteItem(20, "Starfall", listOf(20, 21)), error = membersChanged()))
        assertEquals(DeleteEventType.FAILED, changed.type)
        assertEquals(
            "The list of content packages changed, so nothing was deleted. Open the game to check the list and confirm again.",
            changed.text,
        )
        assertEquals(20, changed.appid)
        assertEquals("a prefill job is running", outcomeEvent(failed(1, deleteError(409, "a prefill job is running"))).text)
    }

    @Test
    fun `one game, the freed space is the server's figure`() {
        assertEquals(DeleteEvent(DeleteEventType.FINISHED, "Game 1", "Freed 2.0 GB.", 1, 2 * 1_073_741_824L), outcomeEvent(ok(1, 2)))
        val partial = outcomeEvent(ok(1, 1, failed = 1))
        assertEquals(DeleteEventType.PARTIAL, partial.type)
        assertEquals("Freed 1.0 GB. 1 depot could not be deleted completely.", partial.text)
        assertEquals("Freed 0 GB. 2 depots could not be deleted completely.", outcomeEvent(ok(1, 0, failed = 2)).text)
        val none = outcomeEvent(kept(1))
        assertEquals(DeleteEventType.KEPT, none.type)
        assertEquals("Nothing deleted, other games still use its files.", none.text)
    }

    @Test
    fun `status words`() {
        assertEquals(
            listOf("Deleted", "Partly deleted", "Delete failed", "No answer", "Files kept", "Deleted", "Files kept", "Delete failed"),
            DeleteEventType.entries.map { it.word },
        )
    }

    @Test
    fun `the sentence inside the app`() {
        assertEquals("Deleted Game 1. Freed 2.0 GB.", deleteNoticeText(outcomeEvent(ok(1, 2))))
        assertEquals("Game 1: Nothing deleted, other games still use its files.", deleteNoticeText(outcomeEvent(kept(1))))
        assertEquals("Game 1: disk error", deleteNoticeText(outcomeEvent(failed(1))))
        assertEquals("Deleted 2 games. Freed 3.0 GB.", deleteNoticeText(entries(listOf(ok(1, 1), ok(2, 2))).single()))
    }

    // ---- the entries of one run ---------------------------------------------

    @Test
    fun `successes come once, at the end`() {
        val report = DeleteRunReport()
        for (i in 1..30) assertEquals(emptyList<DeleteEvent>(), report.settled(ok(i, 1)))
        val only = report.finish().single()
        assertEquals(DeleteEventType.BULK_FINISHED, only.type)
        assertEquals("30 games", only.who)
        assertEquals("Freed 30.0 GB.", only.text)
        assertNull(only.appid)
    }

    @Test
    fun `kept games in a summary`() {
        assertEquals(
            "Freed 2.0 GB. 1 game freed nothing, other games still use its files.",
            entries(listOf(ok(1, 2), kept(2))).single().text,
        )
        assertEquals(
            "Freed 2.0 GB. 2 games freed nothing, other games still use their files.",
            entries(listOf(ok(1, 2), kept(2), kept(3))).single().text,
        )
        val all = entries(listOf(kept(1), kept(2))).single()
        assertEquals(DeleteEventType.BULK_KEPT, all.type)
        assertEquals("Nothing deleted, other games still use their files.", all.text)
    }

    @Test
    fun `MUTATION PIN -- the first five problems at once, the rest folded, successes last`() {
        val report = DeleteRunReport()
        for (i in 1..5) assertEquals("problem $i", i, report.settled(failed(i)).single().appid)
        for (i in 6..9) assertEquals("problem $i waits", emptyList<DeleteEvent>(), report.settled(failed(i)))
        report.settled(ok(10, 1))
        val end = report.finish()
        assertEquals(listOf(DeleteEventType.BULK_PROBLEMS, DeleteEventType.FINISHED), end.map { it.type })
        assertEquals("4 more games", end[0].who)
        assertEquals("Not deleted completely: Game 6, Game 7, Game 8 and 1 more. First problem: disk error", end[0].text)
    }

    @Test
    fun `a sixth problem keeps its own entry, seven fold the last two`() {
        assertEquals(listOf<Int?>(1, 2, 3, 4, 5, 6), entries((1..6).map { failed(it) }).map { it.appid })
        val seven = entries((1..7).map { failed(it) })
        assertEquals(6, seven.size)
        assertEquals("2 more games", seven.last().who)
        assertEquals("Not deleted completely: Game 6, Game 7. First problem: disk error", seven.last().text)
        assertEquals(6, entries((1..30).map { failed(it) }).size)
    }

    // ---- marks ----------------------------------------------------------------

    private fun row(appid: Int, status: String = "done", bytes: Long = 1_073_741_824L, parent: Int? = null, mark: DeleteMark? = null) =
        GameSummary(
            appid = appid, name = "Game $appid", status = status, depot_count = 1, size_bytes = bytes,
            last_prefill_at = "2026-01-01T00:00:00Z", parent_appid = parent, app_type = parent?.let { "dlc" }, deleteMark = mark,
        )

    @Test
    fun `rows are marked from the server's list, others stay the same`() {
        val rows = listOf(row(1), row(2))
        assertTrue(markDeleting(rows, emptyMap()) === rows)
        assertEquals(listOf(DeleteMark.RUNNING, null), markDeleting(rows, mapOf(1 to DeleteMark.RUNNING)).map { it.deleteMark })
    }

    @Test
    fun `MUTATION PIN -- a marked card says so first and offers no action`() {
        val failedGame = row(1, status = "error", bytes = 0L)
        assertEquals(StatusActionType.RETRY, statusAction(failedGame, null, selecting = false)?.type)
        for ((mark, icon) in listOf(DeleteMark.RUNNING to StatusKind.VERIFY, DeleteMark.QUEUED to StatusKind.PAUSED)) {
            assertNull(statusAction(failedGame.copy(deleteMark = mark), null, selecting = false))
            val model = buildGameCardModel(row(1, mark = mark).copy(update_available = true), null, selected = false, selecting = false)
            assertEquals(mark, model.deleteMark)
            assertNull(model.action)
            assertEquals(icon, cardIconKind(model))
            assertEquals(icon, cardIconKind(row(1, mark = mark), StatusKind.CACHED))
            assertFalse("no second word on the card", showsUpdateBadge(model))
            assertEquals("the chips keep counting it", StatusKind.CACHED, model.kind)
        }
    }

    @Test
    fun `a group is marked with any member, queued only while all wait`() {
        fun groupMark(parent: DeleteMark?, pkg: DeleteMark?) =
            groupGames(listOf(row(20, mark = parent), row(21, parent = 20, mark = pkg))).rows.single().deleteMark
        assertNull(groupMark(null, null))
        assertEquals(DeleteMark.RUNNING, groupMark(null, DeleteMark.RUNNING))
        assertEquals(DeleteMark.QUEUED, groupMark(DeleteMark.QUEUED, null))
        assertEquals(DeleteMark.RUNNING, groupMark(DeleteMark.RUNNING, DeleteMark.QUEUED))
    }

    @Test
    fun `MUTATION PIN -- no second delete, download or package retry of a marked game`() {
        val marked = row(1, status = "error", mark = DeleteMark.QUEUED)
        assertEquals(emptyList<GameSummary>(), classifyBulkDeleteEligibility(listOf(marked), emptyList()))
        assertFalse(offersPackageRetry(marked, null, null))
        assertTrue(offersPackageRetry(marked.copy(deleteMark = null), null, null))

        val picked = listOf(marked, row(2, status = "idle", bytes = 0L), row(3, mark = DeleteMark.RUNNING))
        val classification = classifyBulkSelection(picked, emptyList())
        assertEquals(listOf(1, 3), classification.deleting.map { it.appid })
        val plan = buildBulkDownloadPlan(classification, picked.size)
        assertEquals(listOf(2), plan.primaryTargets)
        assertEquals("2 games being deleted.", plan.note)

        val only = buildBulkDownloadPlan(classifyBulkSelection(listOf(marked), emptyList()), 1)
        assertFalse(only.primaryEnabled)
        assertEquals("1 game being deleted.", only.note)
        assertEquals(emptyList<Int>(), only.secondaryTargets)
    }

    @Test
    fun `a group card with a marked package is not offered for deletion`() {
        val rows = listOf(row(20), row(21, parent = 20, mark = DeleteMark.RUNNING))
        val grouped = groupGames(rows)
        val classification = classifyBulkSelection(rows, emptyList())
        assertEquals(emptyList<GameSummary>(), bulkDeletableCards(listOf(rows[0]), grouped, emptyList(), classification))
    }

    // ---- web twin ---------------------------------------------------------------

    @Test
    fun `the constants are the web module's`() {
        val web = File("../../web/js/lib/cache-delete.js").also { check(it.isFile) { "missing ${it.absolutePath}" } }.readText()
        for (text in listOf(DELETING_WORD, DELETE_QUEUED_WORD, BEING_DELETED_TEXT, MEMBERS_CHANGED_TEXT, NO_ANSWER_TEXT)) {
            assertTrue("not in cache-delete.js: $text", web.contains("\"$text\""))
        }
        assertTrue(web.contains("PROBLEM_ENTRIES_MAX = $PROBLEM_ENTRIES_MAX;"))
        val log = File("../../web/js/lib/notification-log.js").readText()
        for (type in DeleteEventType.entries) {
            val key = "delete_" + type.name.lowercase()
            assertTrue("$key: ${type.word}", Regex("""$key: Object\.freeze\(\{[^}]*word: "${type.word}"""").containsMatchIn(log))
        }
    }

    @Test
    fun `a long or broken reason becomes one short line`() {
        assertEquals("disk error on data", deleteErrorText(deleteError(500, "disk error\r\n\n  on\tdata\n")))
        assertEquals("x".repeat(300), deleteErrorText(deleteError(500, "x".repeat(300))))
        assertEquals("x".repeat(299) + "…", deleteErrorText(deleteError(500, "x".repeat(5000))))
    }
}
