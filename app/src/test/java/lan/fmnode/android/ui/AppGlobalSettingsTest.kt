package lan.fmnode.android.ui

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import lan.fmnode.android.network.NetworkManager
import lan.fmnode.android.network.ProxyMode
import lan.fmnode.android.session.Session
import lan.fmnode.android.storage.AppDatabase
import lan.fmnode.android.storage.Vault
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Global settings (proxy, logs) must work without keys or a network (#69). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppGlobalSettingsTest {
    private lateinit var db: AppDatabase
    private lateinit var vault: Vault

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        vault = Vault(
            context,
            appDbFactory = { _, _ -> db },
            profileDbFactory = { _, _, _ -> error("profile database is not used in this test") },
        ).apply { attachForTests(db) }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        db.close()
    }

    private suspend fun settled(viewModel: AppViewModel): UiState = withTimeout(5_000) {
        viewModel.state.first { !it.autoUnlocking }
    }

    @Test
    fun `settings open while locked and back returns to unlock`() = runBlocking {
        vault.setExistsForTests(true)
        val viewModel = AppViewModel(NetworkManager(vault), Session())
        assertEquals(AppScreen.Unlock, settled(viewModel).screen)

        viewModel.openSettings()

        assertEquals(AppScreen.Settings, viewModel.state.value.screen)
        assertNull(viewModel.state.value.activeProfile)
        assertNull(viewModel.state.value.unlockError)

        viewModel.setProxyMode(ProxyMode.MANUAL)
        viewModel.setProxyHost("127.0.0.1")
        viewModel.setProxyPort("8080")
        viewModel.saveProxySettings()
        assertEquals(ProxyMode.MANUAL, viewModel.state.value.proxy.mode)
        assertEquals("127.0.0.1", viewModel.state.value.proxy.host)
        assertEquals("8080", viewModel.state.value.proxy.port)

        viewModel.closeSettings()
        assertEquals(AppScreen.Unlock, viewModel.state.value.screen)
    }

    @Test
    fun `settings open on a fresh install and back returns to networks`() = runBlocking {
        vault.setExistsForTests(false)
        val viewModel = AppViewModel(NetworkManager(vault), Session())
        assertEquals(AppScreen.Networks, settled(viewModel).screen)

        viewModel.openSettings()
        assertEquals(AppScreen.Settings, viewModel.state.value.screen)
        assertNull(viewModel.state.value.activeProfile)

        viewModel.closeSettings()
        assertEquals(AppScreen.Networks, viewModel.state.value.screen)
    }

    @Test
    fun `settings return to add-network without dropping its draft`() = runBlocking {
        vault.setExistsForTests(false)
        val viewModel = AppViewModel(NetworkManager(vault), Session())
        settled(viewModel)
        viewModel.openAddNetwork()
        viewModel.setAddUrl("https://node.example/app")

        viewModel.openSettings()
        assertEquals(AppScreen.Settings, viewModel.state.value.screen)
        viewModel.closeSettings()

        assertEquals(AppScreen.AddNetwork, viewModel.state.value.screen)
        assertEquals("https://node.example/app", viewModel.state.value.add.url)
    }
}
