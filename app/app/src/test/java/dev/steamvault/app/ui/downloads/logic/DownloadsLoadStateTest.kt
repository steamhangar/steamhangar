package dev.steamvault.app.ui.downloads.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** WP STATE-TRUTH-1-ANDROID: loading, an error without data and really
 * empty read differently (web `downloads-state-truth.test.js` wording). */
class DownloadsLoadStateTest {
    @Test
    fun `Active and Queue -- loading, error without data, empty, and data known survives an error`() {
        assertEquals("Loading downloads…", emptyJobsText("downloads", "Nothing.", known = false, error = null))
        assertEquals("Loading the queue…", emptyJobsText("the queue", "Nothing.", known = false, error = null))
        assertEquals("the banner has the cause", "Not loaded.", emptyJobsText("the queue", "Nothing.", known = false, error = "boom"))
        assertEquals("Nothing.", emptyJobsText("the queue", "Nothing.", known = true, error = null))
        assertEquals("Nothing.", emptyJobsText("the queue", "Nothing.", known = true, error = "boom"))
    }

    @Test
    fun `History -- loading, error without data, empty, and data known survives an error`() {
        assertEquals("Loading history…", emptyHistoryBoxText("all", loaded = false, error = null, pageFailed = false))
        assertEquals("still loading", "Loading history…", emptyHistoryBoxText("all", loaded = false, error = null, pageFailed = true))
        assertEquals("Could not load history: boom", emptyHistoryBoxText("all", loaded = false, error = "boom", pageFailed = false))
        assertEquals("the banner has the cause", "Not loaded.", emptyHistoryBoxText("all", loaded = false, error = "boom", pageFailed = true))
        assertEquals("Nothing finished yet.", emptyHistoryBoxText("all", loaded = true, error = null, pageFailed = false))
        assertEquals("Nothing finished in the last 7 days.", emptyHistoryBoxText("7d", loaded = true, error = "boom", pageFailed = true))
    }

    @Test
    fun `the partial line shows only while the range's own rows are missing after an error`() {
        assertEquals("Could not load the full history: boom", partialHistoryText(loaded = false, error = "boom"))
        assertNull("still loading", partialHistoryText(loaded = false, error = null))
        assertNull("older full rows are on screen", partialHistoryText(loaded = true, error = "boom"))
        assertNull(partialHistoryText(loaded = true, error = null))
    }

    @Test
    fun `the subline claims nothing before the first jobs answer`() {
        assertEquals("Loading downloads…", jobsUnknownSubtitle(known = false, error = null))
        assertEquals("Could not load downloads.", jobsUnknownSubtitle(known = false, error = "boom"))
        assertNull(jobsUnknownSubtitle(known = true, error = null))
        assertNull(jobsUnknownSubtitle(known = true, error = "boom"))
    }
}
