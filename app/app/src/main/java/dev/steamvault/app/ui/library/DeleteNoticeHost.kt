package dev.steamvault.app.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.steamvault.app.ui.theme.VaultSnackbar
import kotlinx.coroutines.delay

/** How long a delete result stays up (web: 6 s for a problem). */
private const val DELETE_NOTICE_MS = 6000L

/**
 * The oldest unseen delete result as a snackbar (WP DELETE-BG-1b). The time
 * runs only while the app is on screen, so a result that came in meanwhile
 * is there on return. [VaultSnackbar] announces it.
 */
@Composable
fun DeleteNoticeHost(deletes: CacheDeletes, modifier: Modifier = Modifier) {
    val notice = deletes.notices.firstOrNull() ?: return
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(notice.id, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            delay(DELETE_NOTICE_MS)
            deletes.dismissNotice(notice.id)
        }
    }
    VaultSnackbar(notice.text, modifier = modifier, warn = notice.warn)
}
