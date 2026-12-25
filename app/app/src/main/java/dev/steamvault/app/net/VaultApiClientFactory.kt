package dev.steamvault.app.net

import dev.steamvault.app.net.profile.buildConnectivityProfile
import dev.steamvault.app.storage.CredentialStore
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * The client for the stored connection, or `null` when none is complete
 * (WP SERVER-SWITCH-1). The one place the app and the background poll pair
 * an address with a key.
 *
 * Address and key are read together once and stay together: a client that
 * outlives a switch to another server (a request still running, a screen
 * not yet replaced) keeps asking its own server with that server's key.
 * Reading the key fresh on every call would send the new server's key to
 * the old address. Whoever writes a connection builds a new client.
 *
 * The key is read twice, around the address: the background poll runs on
 * its own thread, and `OnboardingController.finish` may replace the whole
 * connection (`CredentialStore.setConnection`, one write) between two reads.
 * The same key before and after belongs to the address read between;
 * otherwise `null`.
 */
fun buildVaultApiClient(store: CredentialStore): VaultApiClient? {
    val apiKey = store.getApiKey()?.takeIf { it.isNotBlank() } ?: return null
    val profile = buildConnectivityProfile(store) ?: return null
    if (store.getApiKey() != apiKey) return null
    return VaultApiClient(profile, apiKeyProvider = { apiKey })
}

/**
 * Which server a base URL means (WP NOTIFY-SWITCH-1): scheme, host and port,
 * normalised, so two spellings of one address are equal. Everything else is
 * dropped: [VaultApiClient] replaces the path, and user info or a query could
 * hold a secret, while this value is stored in plain preferences.
 */
fun serverAddressOf(baseUrl: String): String =
    baseUrl.toHttpUrl().newBuilder()
        .username("")
        .password("")
        .encodedPath("/")
        .query(null)
        .fragment(null)
        .build()
        .toString()

/** [serverAddressOf] the connection stored right now, or `null` without one. */
fun storedServerAddress(store: CredentialStore): String? =
    buildConnectivityProfile(store)?.let { serverAddressOf(it.baseUrl) }
