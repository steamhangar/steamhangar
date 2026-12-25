package dev.steamvault.app.ui.downloads.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        assertEquals("Loading history…", emptyHistoryBoxText("all", loaded = false, error = null, banner = null))
        assertEquals("Could not load history: boom", emptyHistoryBoxText("all", loaded = false, error = "boom", banner = null))
        assertEquals("another cause", "Could not load history: boom", emptyHistoryBoxText("all", loaded = false, error = "boom", banner = "bang"))
        assertEquals("the banner has the cause", "Not loaded.", emptyHistoryBoxText("all", loaded = false, error = "boom", banner = "boom"))
        assertEquals("Nothing finished yet.", emptyHistoryBoxText("all", loaded = true, error = null, banner = null))
        assertEquals("Nothing finished in the last 7 days.", emptyHistoryBoxText("7d", loaded = true, error = "boom", banner = "boom"))
    }

    @Test
    fun `the partial line shows only while the range's own rows are missing after an error`() {
        assertEquals("Could not load the full history: boom", partialHistoryText(loaded = false, error = "boom", banner = null))
        assertEquals("Could not load the full history.", partialHistoryText(loaded = false, error = "boom", banner = "boom"))
        assertNull("still loading", partialHistoryText(loaded = false, error = null, banner = null))
        assertNull("older full rows are on screen", partialHistoryText(loaded = true, error = "boom", banner = null))
        assertNull(partialHistoryText(loaded = true, error = null, banner = null))
    }

    @Test
    fun `the same cause is recognised on another route, another cause is not`() {
        assertTrue(sameCause("GET /v1/jobs failed: timeout", "GET /v1/throughput failed: timeout"))
        assertTrue(sameCause("GET /v1/jobs failed (500)", "GET /v1/throughput failed (500)"))
        assertFalse(sameCause("GET /v1/jobs failed (500)", "GET /v1/jobs failed (401)"))
        assertFalse(sameCause("GET /v1/jobs failed (500)", "database is locked"))
        assertFalse("no error is not a cause", sameCause(null, null))
        assertFalse(sameCause("boom", null))
    }

    @Test
    fun `the subline claims nothing before the first jobs answer`() {
        assertEquals("Loading downloads…", jobsUnknownSubtitle(known = false, error = null))
        assertEquals("Could not load downloads.", jobsUnknownSubtitle(known = false, error = "boom"))
        assertNull(jobsUnknownSubtitle(known = true, error = null))
        assertNull(jobsUnknownSubtitle(known = true, error = "boom"))
    }
}
