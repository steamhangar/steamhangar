package dev.steamvault.app.ui.library

import dev.steamvault.app.net.error.VaultApiError
import dev.steamvault.app.net.model.CacheDeletionOut
import dev.steamvault.app.net.model.DeletedDepotOut
import dev.steamvault.app.net.model.FailedDepotOut
import dev.steamvault.app.net.model.SkippedSharedDepotOut
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

/** Shared by the DELETE-BG-1b tests, `testDebug` included. */
internal const val GIB = 1_073_741_824L

/** An owner no delete is ever started on. */
internal fun idleDeletes() = CacheDeletes(
    CacheDeleteSource(delete = { error("no delete expected") }, games = { error("no games read expected") }),
    CoroutineScope(SupervisorJob()),
)

/** The owner's own scope (it outlives a screen, so not the test's), on the
 * test's clock. */
internal fun TestScope.processScope() = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())

internal fun deletedOut(appid: Int, gib: Long, failedDepots: Int = 0) = CacheDeletionOut(
    appid = appid,
    deleted_depots = listOf(DeletedDepotOut(depotid = appid + 1, size_bytes_freed = gib * GIB)),
    failed = List(failedDepots) { FailedDepotOut(depotid = 900 + it, error = "busy") },
    total_bytes_freed = gib * GIB,
)

internal fun keptOut(appid: Int) = CacheDeletionOut(
    appid = appid,
    skipped_shared = listOf(SkippedSharedDepotOut(depotid = 7, shared_with = listOf(99))),
    total_bytes_freed = 0L,
)

internal fun deleteError(status: Int, detail: String?) = VaultApiError.forHttpStatus(status, "DELETE", "/v1/cache/1", detail)

/** The 409 "members differ" as the client hands it over: `detail` as JSON text. */
internal fun membersChanged() =
    deleteError(409, """{"message":"differ","server_members":[20,21],"confirmed_members":[20]}""")
