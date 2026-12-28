package dev.steamvault.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** WP DELETE-BG-1b: the glue no JVM test runs (Compose screens, the system
 * notification), read from the source. */
class DeleteBg1bWiringTest {

    private fun code(path: String): String =
        File("src/main/java/dev/steamvault/app/$path").also { check(it.isFile) { "missing ${it.absolutePath}" } }.readText()
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("//.*"), "")

    private fun assertHas(path: String, vararg snippets: String) {
        val text = code(path)
        for (snippet in snippets) assertTrue("$path lacks `$snippet`", text.contains(snippet))
    }

    @Test
    fun `MUTATION PIN -- cards, sheet and bulk bar read the marked rows, and a finished delete replaces the list`() {
        assertHas(
            "ui/library/LibraryScreen.kt",
            "markDeleting(mergeLibrary(controller.games, ownedState.ownedGamesOrNull), deletes.marks)",
            "games = sheetGames,",
            "deletes.onFreshGames { controller.applyFreshGames(it) }",
            "onDispose { unsubscribe() }",
            "DeleteNoticeHost(deletes, modifier = Modifier.padding(VaultToastMargin))",
        )
        assertHas(
            "ui/library/LibraryBulkBar.kt",
            "none { it.appid in busy || it.deleteMark != null }",
            "stringResource(R.string.library_delete_keep_open)",
        )
        assertHas("ui/library/GameCard.kt", "model.deleteMark?.let { deletingWord(it) } ?: if (model.updateState) {")
    }

    @Test
    fun `MUTATION PIN -- the sheet offers nothing for a marked game, says so and reads again afterwards`() {
        val sheet = "ui/detail/GameDetailSheet.kt"
        assertHas(
            sheet,
            "val completenessShown = mark == null && completenessKnown",
            "} else if (mark == null) {",
            "DeletingBox(mark)\n                return",
            "controller.reloadAfterDelete(currentRow)",
            "DeleteNoticeHost(controller.deletes)",
        )
        val text = code(sheet)
        assertEquals("header and package row", 2, text.split("deletingWord(").size - 1)
    }

    @Test
    fun `MUTATION PIN -- Downloads offers no update, completion or retry of a marked game`() {
        val text = code("ui/downloads/DownloadsScreen.kt")
        assertEquals("updates and incomplete", 2, text.split(".filterNot { deletes.isDeleting(it.appid) }").size - 1)
        assertHas("ui/downloads/DownloadsScreen.kt", "isDeleting = deletes::isDeleting,", "deletes.onFreshGames { controller.applyFreshGames(it) }")
        assertHas("ui/downloads/DownloadsController.kt", "if (isDeleting(appid)) return showToast(BEING_DELETED_TEXT)")
    }

    @Test
    fun `MUTATION PIN -- a result reaches the tray also while the app is open, with its game and its whole text`() {
        assertHas("notifications/CacheDeleteNotifier.kt", "foregroundActive = false", "context.applicationContext")
        assertHas(
            "notifications/NotificationPoster.kt",
            "NotificationRouting.openAppidFor(event)?.let { putExtra(NotificationRouting.EXTRA_OPEN_APPID, it) }",
            "BigTextStyle().bigText(body)",
        )
    }
}
