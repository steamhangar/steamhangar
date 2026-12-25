package dev.steamvault.app

import dev.steamvault.app.ui.downloads.logic.HISTORY_RETRY_MS
import dev.steamvault.app.ui.library.logic.COUNT_LOADING_TEXT
import dev.steamvault.app.ui.library.logic.LIBRARY_ERROR_TEXT
import dev.steamvault.app.ui.library.logic.LIBRARY_LOADING_TEXT
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * WP STATE-TRUTH-1-ANDROID, two halves:
 *  - Wiring (docs/LEARNINGS.md: pinning the model layer proves nothing about
 *    the pixels): each screen really asks "is an answer in?" before it says
 *    "empty". The texts are pinned in `DownloadsLoadStateTest`,
 *    `LibraryLoadStateTest` and `ClientsPageTest`.
 *  - Twin pins: the literals are still the web's. VALUE drift -> update
 *    `DownloadsLoadState.kt` / `LibraryLoadState.kt` / `OwnedLibrary.kt`;
 *    GRAMMAR drift (same rule, new spelling) -> adjust this test. Never edit
 *    the web literals to satisfy it.
 */
class StateTruthWiringTest {
    private fun read(path: String): String {
        val f = File(path)
        check(f.exists()) { "No file at ${f.absolutePath}: MOVED -> update this path; DELETED -> retire the pin deliberately." }
        return f.readText(Charsets.UTF_8)
    }

    private fun code(path: String): String =
        read("src/main/java/dev/steamvault/app/ui/$path")
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("//.*"), "")

    private fun squash(s: String) = s.replace(Regex("\\s+"), " ")

    private fun assertHas(text: String, needle: String, why: String) =
        assertTrue("$why: '$needle' is missing (deleted or changed)", squash(text).contains(squash(needle)))

    private fun assertWeb(path: String, fragments: List<String>) {
        val js = read("../../web/js/$path")
        for (f in fragments) assertTrue("DRIFT: web/js/$path no longer contains the fragment \"$f\"", js.contains(f))
    }

    @Test
    fun `MUTATION PIN -- Downloads asks for an answer before it says empty, idle or complete`() {
        val screen = code("downloads/DownloadsScreen.kt")
        assertHas(screen, "jobsUnknownSubtitle(controller.jobsKnown, controller.loadError) ?: historySubtitle(", "subline")
        assertHas(
            screen,
            "emptyJobsText(\"downloads\", stringResource(R.string.downloads_active_empty), controller.jobsKnown, controller.loadError)",
            "Active",
        )
        assertHas(
            screen,
            "emptyJobsText(\"the queue\", stringResource(R.string.downloads_queue_empty), controller.jobsKnown, controller.loadError)",
            "Queue",
        )
        assertHas(screen, "partialHistoryText(historyFilter.loaded, historyFilter.error)?.let { note ->", "partial History line")
        assertHas(screen, "controller.pollJobsForever(onAnswer = { historyFilter.retryIfDue(scope) })", "History retry")
        assertHas(screen, "historyFilter.clear() controller.refreshJobsOnce() historyFilter.load()", "deleted rows are forgotten first")
    }

    @Test
    fun `MUTATION PIN -- the Library shows no cards, no empty text and no counts before the first games answer`() {
        val screen = code("library/LibraryScreen.kt")
        assertHas(screen, "val unknownText = libraryUnknownText(controller.gamesKnown, controller.loadError)", "text")
        assertHas(screen, "if (unknownText != null) { CenteredNote(unknownText, isError = firstLoadFailed) } else if (cardModels.isEmpty()) {", "before cards and empty text")
        assertHas(screen, "known = controller.gamesKnown,", "chips get the flag")
        assertHas(screen, "append(chipCountText(chip.count, known))", "chip count")
        assertHas(screen, "stringResource(R.string.library_owned_failed, endSentence(detail))", "full stop")
    }

    @Test
    fun `MUTATION PIN -- the PCs sheet asks for an answer before it says that no client reported`() {
        assertHas(
            code("clients/ClientsSheet.kt"),
            "clientsSheetEmptyText(controller.loaded, controller.loadError, stringResource(R.string.clients_empty))",
            "empty text",
        )
    }

    /** WP STATE-TRUTH-NITS-2. The render side is `FirstFailureTest`. */
    @Test
    fun `MUTATION PIN -- a load error is stated once and is a polite live region`() {
        val polite = "semantics { liveRegion = LiveRegionMode.Polite }"
        // The `Text( ... )` call around the string, by its brackets.
        fun errorText(path: String, string: String): String {
            val source = squash(code(path))
            val at = source.indexOf("stringResource(R.string.$string,")
            assertTrue("$path no longer shows R.string.$string", at >= 0)
            val start = source.lastIndexOf(" Text(", at)
            assertTrue("$path: no Text call before R.string.$string", start >= 0)
            var depth = 0
            for (i in start until source.length) {
                if (source[i] == '(') depth++
                if (source[i] == ')') {
                    depth--
                    if (depth == 0) {
                        assertTrue("$path: R.string.$string is not inside a Text call", i > at)
                        return source.substring(start, i + 1)
                    }
                }
            }
            error("$path: the Text call of R.string.$string has no end")
        }
        for ((path, string) in listOf(
            "downloads/DownloadsScreen.kt" to "downloads_load_error",
            "library/LibraryScreen.kt" to "library_load_error",
            "clients/ClientsSheet.kt" to "clients_load_error",
            "detail/GameDetailSheet.kt" to "detail_load_error",
            "settings/SettingsScreen.kt" to "settings_load_error",
        )) assertTrue("$path: R.string.$string is not a polite live region", errorText(path, string).contains(polite))
        val library = code("library/LibraryScreen.kt")
        assertHas(library, "val firstLoadFailed = !controller.gamesKnown && controller.loadError != null", "first failure")
        assertHas(library, "controller.loadError?.takeIf { controller.gamesKnown }?.let { error ->", "banner only above older cards")
        assertHas(library, "if (controller.gamesKnown || ownedNoticeFor(ownedState) != OwnedNotice.FAILED) { OwnedNoticeRow(", "owned notice waits")
        assertHas(library, "semantics { if (isError) { liveRegion = LiveRegionMode.Polite } }", "the note announces the error")
        assertHas(code("downloads/DownloadsStats.kt"), "semantics { if (!inBanner) { liveRegion = LiveRegionMode.Polite } }", "statistics note")
    }

    @Test
    fun `the wording and the retry gap are the web's`() {
        assertWeb(
            "views/downloads.js",
            listOf(
                "return state.jobsError ? `Could not load \${what}: \${state.jobsError}` : `Loading \${what}…`;",
                "emptyJobsText(\"downloads\", \"No download running. Start one from the Library.\")",
                "emptyJobsText(\"the queue\", \"Nothing waiting.\")",
                "return history.error ? `Could not load history: \${history.error}` : \"Loading history…\";",
                "return history.error && !history.loaded ? `Could not load the full history: \${history.error}` : null;",
                "if (!state.jobsKnown) return state.jobsError ? \"Could not load downloads.\" : \"Loading downloads…\";",
                "export const HISTORY_RETRY_MS = $HISTORY_RETRY_MS;",
            ),
        )
        assertWeb(
            "views/library.js",
            listOf(
                "export const COUNT_LOADING_TEXT = \"$COUNT_LOADING_TEXT\";",
                "export const LIBRARY_LOADING_TEXT = \"$LIBRARY_LOADING_TEXT\";",
                "export const LIBRARY_ERROR_TEXT = \"$LIBRARY_ERROR_TEXT\";",
                "return state.gamesError ? `\${LIBRARY_ERROR_TEXT}: \${state.gamesError}` : LIBRARY_LOADING_TEXT;",
            ),
        )
        assertWeb("lib/owned-library.js", listOf("/[.!?…]\$/.test(owned.error) ? \"\" : \".\""))
    }
}
