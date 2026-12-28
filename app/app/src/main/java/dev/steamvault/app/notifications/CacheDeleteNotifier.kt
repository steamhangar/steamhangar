package dev.steamvault.app.notifications

import android.content.Context
import dev.steamvault.app.ui.library.logic.DeleteEvent

/** A cache delete's result as a system notification (WP DELETE-BG-1b). A
 * game has one entry, the newest (web key `delete:<appid>`); a summary of
 * several games is an entry per run, told apart by [at]. */
fun cacheDeleteNotification(event: DeleteEvent, at: Long): NotificationEvent.CacheDeleteResult =
    NotificationEvent.CacheDeleteResult(
        key = if (event.appid != null) "delete:${event.appid}" else "delete:${event.type.name}:$at",
        title = "${event.type.word}: ${event.who}",
        text = event.text,
        appid = event.appid,
    )

/** Posts every result, also while the app is on screen (see
 * [AndroidNotificationPoster]'s kdoc). Holds the application context only:
 * the deletes outlive the Activity. */
fun cacheDeleteNotifier(context: Context): (DeleteEvent) -> Unit {
    val app = context.applicationContext
    val poster = AndroidNotificationPoster(app, AndroidNotificationStrings(app.resources))
    return { event ->
        poster.post(cacheDeleteNotification(event, System.currentTimeMillis()), foregroundActive = false)
    }
}
