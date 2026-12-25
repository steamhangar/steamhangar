package dev.steamvault.app.net

import dev.steamvault.app.storage.CredentialStore
import dev.steamvault.app.storage.InMemoryCredentialStore
import dev.steamvault.app.storage.ProfileKind
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** WP SERVER-SWITCH-1: a key only ever goes to the server it was stored for. */
class VaultApiClientFactoryTest {
    private lateinit var old: MockWebServer
    private lateinit var new: MockWebServer

    @Before
    fun setUp() {
        old = MockWebServer()
        new = MockWebServer()
        old.start()
        new.start()
    }

    @After
    fun tearDown() {
        old.shutdown()
        new.shutdown()
    }

    private fun CredentialStore.connect(server: MockWebServer, key: String) {
        setConnection(server.url("/").toString().trimEnd('/'), ProfileKind.SYSTEM_VPN, key)
    }

    @Test
    fun `MUTATION PIN -- after a switch the old client keeps its own key, the new client uses the new one`() = runTest {
        old.enqueue(MockResponse().setBody("[]"))
        new.enqueue(MockResponse().setBody("[]"))
        val store = InMemoryCredentialStore()
        store.connect(old, "old-key")
        val oldClient = checkNotNull(buildVaultApiClient(store))
        store.connect(new, "new-key")
        val newClient = checkNotNull(buildVaultApiClient(store))

        oldClient.games()
        newClient.games()
        assertEquals("old-key", old.takeRequest().getHeader("X-Api-Key"))
        assertEquals("new-key", new.takeRequest().getHeader("X-Api-Key"))
    }

    @Test
    fun `no client without a complete connection`() {
        val store = InMemoryCredentialStore()
        assertNull(buildVaultApiClient(store))
        store.connect(old, " ")
        assertNull("a blank key", buildVaultApiClient(store))
        store.setApiKey("k")
        assertNotNull(buildVaultApiClient(store))
        store.setBaseUrl(null)
        assertNull("no address", buildVaultApiClient(store))
    }

    @Test
    fun `MUTATION PIN -- a connection replaced while it is read gives no client`() {
        val base = InMemoryCredentialStore()
        base.connect(old, "old-key")
        val store = object : CredentialStore by base {
            override fun getBaseUrl(): String? {
                base.connect(new, "new-key")
                return base.getBaseUrl()
            }
        }
        assertNull(buildVaultApiClient(store))
    }

    @Test
    fun `serverAddressOf names one server the same way and holds no credentials (NOTIFY-SWITCH-1)`() {
        assertEquals("http://10.0.0.50:8080/", serverAddressOf("http://10.0.0.50:8080"))
        assertEquals("http://10.0.0.50:8080/", serverAddressOf("http://10.0.0.50:8080/"))
        assertEquals("https://vault.example.org/", serverAddressOf("https://user:secret@Vault.Example.org:443/x?key=secret#y"))
        assertNotEquals(serverAddressOf("http://10.0.0.50:8080"), serverAddressOf("http://10.0.0.50:8081"))
    }

    @Test
    fun `storedServerAddress follows the stored connection (NOTIFY-SWITCH-1)`() {
        val store = InMemoryCredentialStore()
        assertNull(storedServerAddress(store))
        store.connect(old, "old-key")
        assertEquals(checkNotNull(buildVaultApiClient(store)).serverAddress, storedServerAddress(store))
        store.clear()
        assertNull(storedServerAddress(store))
    }
}
