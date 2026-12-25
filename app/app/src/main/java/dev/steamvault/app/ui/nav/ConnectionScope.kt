package dev.steamvault.app.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key

/**
 * Another connection is another screen instance (WP SERVER-SWITCH-1):
 * everything remembered below [content] is dropped when [generation]
 * changes, so no controller keeps polling the server it was built for.
 *
 * [generation] is a number, not the client object: the key becomes part of
 * the key `rememberSaveable` stores its value under. An object's identity
 * hash is new after every Activity recreation, so a rotation would lose the
 * scroll position and the open Filters panel. The caller restores the number.
 */
@Composable
fun ConnectionScope(generation: Int, content: @Composable () -> Unit) {
    key(generation) { content() }
}
