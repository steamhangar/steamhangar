package dev.steamvault.app.ui.library.logic

/**
 * What the Library says before the first `GET /v1/games` answer (WP
 * STATE-TRUTH-1-ANDROID, twin of web `views/library.js` `gamesUnknownText`
 * and `COUNT_LOADING_TEXT`): loading or the error, never "nothing here" and
 * never a count of 0. Literals are the web's, pinned in
 * `LibraryLoadStateTest` and `StateTruthWiringTest`. Pure: no Compose.
 */
const val LIBRARY_LOADING_TEXT = "Loading library…"
const val LIBRARY_ERROR_TEXT = "Could not load the library"

/** A chip's count while it is not known. */
const val COUNT_LOADING_TEXT = "…"

/** What stands in for the cards while no games answer is in; `null` once one is. */
fun libraryUnknownText(known: Boolean, error: String?): String? = when {
    known -> null
    error != null -> "$LIBRARY_ERROR_TEXT: $error"
    else -> LIBRARY_LOADING_TEXT
}

/** A filter chip's count: an unknown count is not zero. */
fun chipCountText(count: Int, known: Boolean): String = if (known) count.toString() else COUNT_LOADING_TEXT
