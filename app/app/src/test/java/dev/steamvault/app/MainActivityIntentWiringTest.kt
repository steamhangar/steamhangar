package dev.steamvault.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Structural pins for WP APP-FIX-1's MainActivity wiring (review round 2,
 * B1). Same comment-stripped source-text-scan technique as
 * `DemoModeUiWiringTest`/`Ag3WiringTest`: a JVM unit test cannot build an
 * Activity (no emulator, no Robolectric -- `app/README.md`'s standing
 * constraint), and `SteamIdentityRepositoryTest`/`PendingLoginState` tests
 * prove the repository logic only. Without these pins, reverting any of
 * the three wirings below (process-scoped pending login state, stripping a
 * consumed OpenID callback, removing consumed notification extras) left
 * the whole suite green.
 */
class MainActivityIntentWiringTest {

    private fun read(path: String): String {
        val file = File(path)
        check(file.exists()) { "expected a source file at ${file.absolutePath}" }
        return file.readText(Charsets.UTF_8)
    }

    private fun stripComments(text: String): String =
        text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("//.*"), "")

    private val code: String = stripComments(read("src/main/java/dev/steamvault/app/MainActivity.kt"))

    /** Index of the bracket that closes the one opened at [openIdx]
     * (same bracket kind), counting nesting. */
    private fun matchingClose(text: String, openIdx: Int): Int {
        val openCh = text[openIdx]
        val closeCh = if (openCh == '(') ')' else '}'
        var depth = 0
        for (i in openIdx until text.length) {
            when (text[i]) {
                openCh -> depth++
                closeCh -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        error("unbalanced '$openCh' at index $openIdx in MainActivity.kt")
    }

    /** Same as [matchingClose], for a text already cut out of [code]. */
    private fun matchingCloseIn(text: String, openIdx: Int): Int {
        val openCh = text[openIdx]
        val closeCh = if (openCh == '(') ')' else '}'
        var depth = 0
        for (i in openIdx until text.length) {
            when (text[i]) {
                openCh -> depth++
                closeCh -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        error("unbalanced '$openCh' at index $openIdx")
    }

    /** The body text of the block (`{...}` or `(...)`) whose header is
     * [anchor] -- the first [opener] after the anchor up to its matching
     * close. */
    private fun block(anchor: String, opener: Char): String {
        val start = code.indexOf(anchor)
        check(start >= 0) { "expected to find `$anchor` in MainActivity.kt" }
        val openAt = code.indexOf(opener, start)
        check(openAt >= 0) { "expected a '$opener' after `$anchor` in MainActivity.kt" }
        return code.substring(openAt, matchingClose(code, openAt) + 1)
    }

    @Test
    fun `MUTATION PIN -- the identity repository is built with the process-scoped pending login state`() {
        val call = block("SteamIdentityRepositoryImpl(", '(')
        assertTrue(
            "SteamIdentityRepositoryImpl(...) in MainActivity must pass " +
                "`pendingLoginState = PROCESS_PENDING_LOGIN_STATE` (WP APP-FIX-1 P1) -- call:\n$call",
            call.contains("pendingLoginState = PROCESS_PENDING_LOGIN_STATE"),
        )
    }

    @Test
    fun `MUTATION PIN -- PROCESS_PENDING_LOGIN_STATE lives in the companion object`() {
        val companion = block("companion object", '{')
        assertTrue(
            "`private val PROCESS_PENDING_LOGIN_STATE = PendingLoginState()` must sit inside MainActivity's " +
                "companion object (process scope, WP APP-FIX-1 P1) -- companion:\n$companion",
            companion.contains("private val PROCESS_PENDING_LOGIN_STATE = PendingLoginState()"),
        )
    }

    @Test
    fun `MUTATION PIN -- handleIntent strips a consumed deep link after routing it and before handling it`() {
        // WP APP-PAIR-1 replaced the bare APP_LINK (formerly RETURN_TO) prefix check with
        // routeIncomingLink (whose OpenID branch is that same prefix check,
        // pinned in PairingLinkTest); the strip now covers both link kinds.
        val body = block("private fun handleIntent(", '{')
        val routeIdx = body.indexOf("val route = routeIncomingLink(data)")
        val noneIdx = body.indexOf("if (route == IncomingLinkRoute.NONE) return")
        val strip = body.indexOf("intent.data = null")
        val offer = body.indexOf("offerPairing(data)")
        val openId = body.indexOf("lifecycleScope.launch")
        assertTrue("expected the routing call inside handleIntent -- body:\n$body", routeIdx >= 0)
        assertTrue("expected the NONE early return after routing -- body:\n$body", noneIdx > routeIdx)
        assertTrue(
            "handleIntent must clear the consumed link (`intent.data = null`) AFTER the NONE check " +
                "(WP APP-FIX-1 S2, WP APP-PAIR-1) -- body:\n$body",
            strip > noneIdx,
        )
        assertTrue("the strip must precede offering a pairing link -- body:\n$body", offer > strip)
        assertTrue("the strip must precede the OpenID completion -- body:\n$body", openId > strip)
    }

    // ---- WP APP-PAIR-1 -----------------------------------------------------------

    @Test
    fun `MUTATION PIN -- a pairing link is offered only through the re-delivery guard`() {
        val body = block("private fun handleIntent(", '{')
        assertTrue(
            "handleIntent must offer a pairing link only behind shouldOfferPairing(...) -- body:\n$body",
            body.contains("if (shouldOfferPairing(restoredInstance, launchedFromHistory)) offerPairing(data)"),
        )
        assertTrue(
            "launchedFromHistory must come from FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY -- body:\n$body",
            body.contains("(intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0"),
        )
    }

    @Test
    fun `MUTATION PIN -- onCreate marks a restored instance, onNewIntent never does`() {
        val onCreate = block("override fun onCreate(", '{')
        assertTrue(
            "onCreate must pass `restoredInstance = savedInstanceState != null` -- body:\n$onCreate",
            onCreate.contains("handleIntent(intent, restoredInstance = savedInstanceState != null)"),
        )
        val onNewIntent = block("override fun onNewIntent(", '{')
        assertTrue(
            "onNewIntent must pass `restoredInstance = false` -- body:\n$onNewIntent",
            onNewIntent.contains("handleIntent(intent, restoredInstance = false)"),
        )
    }

    @Test
    fun `MUTATION PIN -- the pairing dialog is composed in setContent with the process-scoped controller`() {
        val content = block("setContent {", '{')
        val call = content.indexOf("PairingDialog(")
        assertTrue("setContent must compose PairingDialog(...) -- content:\n$content", call >= 0)
        val args = content.substring(call, matchingCloseIn(content, content.indexOf('(', call)) + 1)
        assertTrue("PairingDialog must get PROCESS_PAIRING -- call:\n$args", args.contains("controller = PROCESS_PAIRING"))
        assertTrue(
            "PairingDialog's onConfirm must run PROCESS_PAIRING.confirm with verifyAndApplyPairing -- call:\n$args",
            args.contains("PROCESS_PAIRING.confirm { request -> verifyAndApplyPairing(request) }"),
        )
        val companion = block("companion object", '{')
        assertTrue(
            "PROCESS_PAIRING must live in the companion object (process scope) -- companion:\n$companion",
            companion.contains("private val PROCESS_PAIRING = PairingController()"),
        )
    }

    @Test
    fun `MUTATION PIN -- pairing verifies first and stores only through the onboarding finish path`() {
        val body = block("private suspend fun verifyAndApplyPairing(", '{')
        val verify = body.indexOf("onboardingController.verifyConnection(choice, request.baseUrl, request.apiKey)")
        val bail = body.indexOf("if (failure != null) return failure")
        val firstApply = body.indexOf("applyVerifiedConnection(")
        assertTrue("expected the shared onboarding check -- body:\n$body", verify >= 0)
        assertTrue("a failed check must return before anything is applied -- body:\n$body", bail in (verify + 1) until firstApply)

        assertFalse(
            "pairing must not write the credential store itself (one storage path) -- body:\n$body",
            body.contains("credentialStore.set"),
        )
    }

    /** The `{...}` body of one `PairingContinuation.X -> { ... }` branch inside [body], cut at its own closing brace. */
    private fun continuationBranch(body: String, name: String): String {
        val arrow = body.indexOf("PairingContinuation.$name ->")
        check(arrow >= 0) { "expected a `PairingContinuation.$name ->` branch in verifyAndApplyPairing -- body:\n$body" }
        val open = body.indexOf('{', arrow)
        check(open >= 0) { "expected a block body for PairingContinuation.$name" }
        return body.substring(open, matchingCloseIn(body, open) + 1)
    }

    private val applyCall = "onboardingController.applyVerifiedConnection(choice, request.baseUrl, request.apiKey)"

    @Test
    fun `MUTATION PIN -- every pairing continuation branch applies the verified connection`() {
        val body = block("private suspend fun verifyAndApplyPairing(", '{')
        for (name in listOf("CONTINUE_ONBOARDING", "OPEN_ONBOARDING", "STORE_AND_GO_HOME")) {
            val branch = continuationBranch(body, name)
            assertTrue("branch $name must call `$applyCall` -- branch:\n$branch", branch.contains(applyCall))
        }
    }

    @Test
    fun `MUTATION PIN -- demo mode opens onboarding before applying`() {
        val branch = continuationBranch(block("private suspend fun verifyAndApplyPairing(", '{'), "OPEN_ONBOARDING")
        val open = branch.indexOf("openOnboarding(OnboardingMode.FIRST_RUN)")
        assertTrue("OPEN_ONBOARDING must call openOnboarding(FIRST_RUN) -- branch:\n$branch", open >= 0)
        assertTrue("openOnboarding must precede the apply -- branch:\n$branch", open < branch.indexOf(applyCall))
    }

    @Test
    fun `MUTATION PIN -- going home applies, then finishes, then rebuilds the client and shows the library`() {
        val branch = continuationBranch(block("private suspend fun verifyAndApplyPairing(", '{'), "STORE_AND_GO_HOME")
        val order = listOf(
            applyCall,
            "onboardingController.finish()",
            "refreshVaultApiClient()",
            "destination = Destination.LIBRARY",
        ).map { needle ->
            val idx = branch.indexOf(needle)
            assertTrue("STORE_AND_GO_HOME must call `$needle` -- branch:\n$branch", idx >= 0)
            idx
        }
        assertEquals("STORE_AND_GO_HOME must run apply, finish, refresh, home in this order -- branch:\n$branch", order.sorted(), order)
    }

    @Test
    fun `MUTATION PIN -- offerPairing compares against the stored connection`() {
        val call = block("private fun offerPairing(", '{')
        for (needle in listOf(
            "PROCESS_PAIRING.offer(",
            "rawLink = rawLink,",
            "existingBaseUrl = credentialStore.getBaseUrl(),",
            "hasExistingKey = !credentialStore.getApiKey().isNullOrBlank(),",
        )) {
            assertTrue("offerPairing must contain `$needle` -- body:\n$call", call.contains(needle))
        }
    }

    @Test
    fun `MUTATION PIN -- handleNotificationTap removes both consumed notification extras`() {
        val body = block("private fun handleNotificationTap(", '{')
        for (extra in listOf("EXTRA_DESTINATION", "EXTRA_OPEN_CLIENTS_SHEET", "EXTRA_OPEN_APPID")) {
            assertTrue(
                "handleNotificationTap must call `intent.removeExtra(NotificationRouting.$extra)` " +
                    "(WP APP-FIX-1 S2) -- body:\n$body",
                body.contains("intent.removeExtra(NotificationRouting.$extra)"),
            )
        }
    }

    @Test
    fun `MUTATION PIN -- every destination is composed under the connection's key (SERVER-SWITCH-1)`() {
        val keyed = block("ConnectionScope(connectionGeneration)", '{')
        for (name in listOf("Library", "Clients", "Downloads", "Settings")) {
            val call = "-> ${name}DestinationContent()"
            assertTrue("$call must sit inside ConnectionScope, or its controllers outlive a server switch -- block:\n$keyed", keyed.contains(call))
            assertEquals("$call must be composed once", 1, code.split(call).size - 1)
        }
    }

    @Test
    fun `MUTATION PIN -- the connection generation rises on every switch and survives a recreation (SERVER-SWITCH-1)`() {
        for (name in listOf("refreshVaultApiClient", "enterDemoMode")) {
            val body = block("private fun $name(", '{')
            assertTrue("$name must raise the generation -- body:\n$body", body.contains("connectionGeneration++"))
        }
        val save = block("override fun onSaveInstanceState(", '{')
        assertTrue("the generation must be saved -- body:\n$save", save.contains("outState.putInt(KEY_CONNECTION_GENERATION, connectionGeneration)"))

        val create = block("override fun onCreate(", '{')
        val restore = "connectionGeneration = savedInstanceState?.getInt(KEY_CONNECTION_GENERATION) ?: 0"
        val order = listOf("refreshVaultApiClient()", "enterDemoMode()", restore, "handleIntent(intent", "setContent {").map { create.indexOf(it) }
        assertFalse("onCreate misses one of the steps: $order", order.contains(-1))
        assertEquals("the restore must follow the first client and the demo restore, and precede a new pairing -- onCreate:\n$create", order.sorted(), order)
    }

    @Test
    fun `MUTATION PIN -- address and key are paired only by buildVaultApiClient (SERVER-SWITCH-1)`() {
        val worker = stripComments(read("src/main/java/dev/steamvault/app/notifications/NotificationPollWorker.kt"))
        for ((name, text) in listOf("MainActivity" to code, "NotificationPollWorker" to worker)) {
            assertTrue("$name must use buildVaultApiClient(credentialStore)", text.contains("buildVaultApiClient(credentialStore)"))
            assertFalse("$name must not build a client with its own key lambda", text.contains("apiKeyProvider"))
        }
    }

    @Test
    fun `MUTATION PIN -- Disconnect and the background poll use the tested functions (NOTIFY-SWITCH-1)`() {
        val refresh = block("private fun refreshVaultApiClient()", '{')
        assertTrue(
            "the real SettingsController must forget the server's notifications on Disconnect -- body:\n$refresh",
            refresh.contains("forgetServer = { forgetNotifiedServer(applicationContext) }"),
        )
        val worker = stripComments(read("src/main/java/dev/steamvault/app/notifications/NotificationPollWorker.kt"))
        assertTrue("the worker must run runNotificationPoll", worker.contains("runNotificationPoll("))
    }

    @Test
    fun `MUTATION PIN -- the cache deletes live in the process, one owner for the server and one for the demo (DELETE-BG-1b)`() {
        val companion = block("companion object", '{')
        assertTrue("PROCESS_DELETES must outlive the Activity", companion.contains("private val PROCESS_DELETES = CacheDeletesHolder()"))
        val refresh = block("private fun refreshVaultApiClient()", '{')
        for (needle in listOf("PROCESS_DELETES.disconnect()", "PROCESS_DELETES.connect(", "client.serverAddress,", "cacheDeleteNotifier(applicationContext),")) {
            assertTrue("refreshVaultApiClient must contain `$needle` -- body:\n$refresh", refresh.contains(needle))
        }
        val demo = block("private fun enterDemoMode()", '{')
        assertTrue("the demo deletes stay in the app -- body:\n$demo", demo.contains("PROCESS_DELETES.connectDemo("))
        assertTrue("no tapped result of the server before in the demo", demo.contains("pendingOpenAppid = null"))
        val otherServer = refresh.substringAfter("val otherServer = PROCESS_DELETES.connect(", "").substringAfter("if (otherServer) {", "").substringBefore("}")
        for (needle in listOf("pendingOpenAppid = null", "forgetNotifiedServer(applicationContext)")) {
            assertTrue("another server must run `$needle` -- body:\n$refresh", otherServer.contains(needle))
        }
        for (screen in listOf("LibraryDestinationContent", "DownloadsDestinationContent")) {
            val body = block("private fun $screen()", '{')
            assertEquals("$screen passes the owner in demo and real mode -- body:\n$body", 2, body.split("deletes = deletes,").size - 1)
        }
        val keyed = block("setContent {", '{')
        assertTrue("Clients and Settings show a delete result too", keyed.contains("DeleteNoticeHost("))
        val library = block("private fun LibraryDestinationContent()", '{')
        assertTrue("a tapped result opens its game", library.contains("openAppidRequest = pendingOpenAppid,"))
    }
}
