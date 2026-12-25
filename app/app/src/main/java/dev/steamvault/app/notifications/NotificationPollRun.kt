package dev.steamvault.app.notifications

import android.content.Context
import dev.steamvault.app.net.VaultApiClient
import dev.steamvault.app.net.error.VaultApiError
import dev.steamvault.app.net.storedServerAddress
import dev.steamvault.app.storage.CredentialStore

/**
 * One background poll, without Android (WP NOTIFY-SWITCH-1 moved it out of
 * [NotificationPollWorker] so it can be tested): fetch, compare, post,
 * persist, in that order (see [NotificationPollLogic]'s kdoc).
 *
 * [client] stays bound to its own server for its whole life
 * ([dev.steamvault.app.net.buildVaultApiClient]), while the user can switch
 * or disconnect on another thread at any moment. Two checks of the stored
 * address keep an outdated poll from leaving anything behind:
 *
 * - after the fetch: another server, or none, is stored now. The answers are
 *   dropped, nothing is posted or saved.
 * - after the save: the change came while posting or saving. What this poll
 *   posted and saved is removed again. Disconnect clears the credentials
 *   first and the snapshot second, so either this check sees the missing
 *   connection or that clear runs after this save; no lock is needed.
 *
 * When the stored snapshot names another server, the notifications of that
 * server are taken down: a tap would open the new server's screens, and a
 * new job with the same id would replace the old entry without a sound
 * (`setOnlyAlertOnce`). A snapshot without an address does not do this, as
 * after an app update the server is most likely the same.
 */
internal suspend fun runNotificationPoll(
    client: VaultApiClient,
    credentialStore: CredentialStore,
    snapshotStore: NotificationSnapshotStore,
    poster: NotificationPoster,
    isForeground: () -> Boolean,
) {
    val server = client.serverAddress
    val (jobs, games, clients) = try {
        Triple(client.jobs(), client.games(), client.clients())
    } catch (_: VaultApiError) {
        return
    }
    if (storedServerAddress(credentialStore) != server) return

    val prevSnapshot = snapshotStore.load()
    val result = NotificationPollLogic.evaluate(prevSnapshot, server, jobs, games, clients)
    if (prevSnapshot?.server != null && prevSnapshot.server != server) poster.cancelAll()

    val foregroundActive = isForeground()
    for (event in result.events) poster.post(event, foregroundActive)
    snapshotStore.save(result.snapshotToPersist)

    if (storedServerAddress(credentialStore) != server) forgetNotifiedServer(snapshotStore, poster)
}

/** Drops the snapshot and everything shown for it. */
internal fun forgetNotifiedServer(snapshotStore: NotificationSnapshotStore, poster: NotificationPoster) {
    snapshotStore.clear()
    poster.cancelAll()
}

/** [forgetNotifiedServer] on the real stores, for Settings' Disconnect. Call
 * it after the credentials are cleared, see [runNotificationPoll]. */
fun forgetNotifiedServer(context: Context) {
    forgetNotifiedServer(
        SharedPreferencesNotificationSnapshotStore(context),
        AndroidNotificationPoster(context, AndroidNotificationStrings(context.resources)),
    )
}
