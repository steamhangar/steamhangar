package dev.steamvault.app.ui.library.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** WP STATE-TRUTH-1-ANDROID: the Library before its first games answer (web `library-loading-state.test.js` wording). */
class LibraryLoadStateTest {
    @Test
    fun `loading and an error without data stand in for the cards, a known list does not`() {
        assertEquals("Loading library…", libraryUnknownText(known = false, error = null))
        assertEquals("Could not load the library: boom", libraryUnknownText(known = false, error = "boom"))
        assertNull(libraryUnknownText(known = true, error = null))
        assertNull("older games stay after a failed refresh", libraryUnknownText(known = true, error = "boom"))
    }

    @Test
    fun `an unknown chip count is not zero`() {
        assertEquals("…", chipCountText(0, known = false))
        assertEquals("…", chipCountText(3, known = false))
        assertEquals("0", chipCountText(0, known = true))
        assertEquals("12", chipCountText(12, known = true))
    }

    @Test
    fun `the owned-list error gets its full stop once`() {
        assertEquals("GET /v1/settings failed (500).", endSentence("GET /v1/settings failed (500)"))
        for (closed in listOf("Done.", "Really?", "No!", "Wait…")) assertEquals(closed, endSentence(closed))
    }
}
