package dev.adamve.ynfo.app

import dev.adamve.ynfo.app.data.RuleStore
import dev.adamve.ynfo.device.api.DeviceListItem
import dev.adamve.ynfo.device.api.DeviceRef
import dev.adamve.ynfo.device.api.DeviceSource
import dev.adamve.ynfo.device.api.KeyReader
import dev.adamve.ynfo.domain.AppletStatus
import dev.adamve.ynfo.domain.AppletType
import dev.adamve.ynfo.domain.KeySnapshot
import dev.adamve.ynfo.domain.OathReport
import dev.adamve.ynfo.domain.PivCertEntry
import dev.adamve.ynfo.domain.PivReport
import dev.adamve.ynfo.domain.PublicKeyAlgo
import dev.adamve.ynfo.domain.RuleIds
import dev.adamve.ynfo.domain.TransportType
import dev.adamve.ynfo.domain.WeaknessEvaluator
import dev.adamve.ynfo.domain.WeaknessRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okio.Path.Companion.toPath
import okio.buffer
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class OverviewViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    private companion object {
        /** Mirrors OverviewViewModel.POLL_INTERVAL_MS. */
        const val POLL_INTERVAL = 2_000L
    }

    private class FakeDeviceSource(
        items: List<DeviceListItem>,
    ) : DeviceSource {
        private val flow = MutableStateFlow(items)
        override val devices: StateFlow<List<DeviceListItem>> = flow.asStateFlow()
        var refreshCount = 0

        fun setDevices(items: List<DeviceListItem>) {
            flow.value = items
        }

        override suspend fun refresh() {
            refreshCount++
        }
    }

    private class FakeKeyReader : KeyReader {
        var lastSecrets: Map<AppletType, String> = emptyMap()
        var readCount = 0
        var oathLocked = false

        override suspend fun read(
            ref: DeviceRef,
            secrets: Map<AppletType, String>,
            probeDefaults: Boolean,
        ): KeySnapshot {
            readCount++
            lastSecrets = secrets
            return KeySnapshot(
                deviceId = ref.id,
                oath =
                    if (oathLocked && !secrets.containsKey(AppletType.OATH)) {
                        OathReport(AppletStatus.LOCKED, passwordSet = true)
                    } else if (oathLocked) {
                        OathReport(AppletStatus.LOCKED, passwordSet = true, note = "wrong password")
                    } else {
                        OathReport(AppletStatus.OK)
                    },
                piv =
                    PivReport(
                        status = AppletStatus.OK,
                        certificates = listOf(PivCertEntry("9a", "AUTHENTICATION", PublicKeyAlgo.rsa(2048))),
                    ),
            )
        }
    }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun fixture() =
        run {
            val fs = okio.fakefilesystem.FakeFileSystem()
            val store = RuleStore(fs = fs, dirProvider = { "/config" })
            val source = FakeDeviceSource(listOf(DeviceListItem("k1", "Security key #1", TransportType.USB)))
            val reader = FakeKeyReader()
            OverviewViewModel(source, reader, store, WeaknessEvaluator()) to (source to reader)
        }

    @Test
    fun pollsDevicesAndReadsSelectedKey() =
        runTest(dispatcher) {
            val [viewModel, pair] = fixture()
            val reader = pair.second
            try {
                advanceTimeBy(100.milliseconds)
                runCurrent()

                val state = viewModel.state.value
                assertEquals("k1", state.selectedId)
                assertNotNull(state.snapshot)
                assertEquals(1, reader.readCount)
                assertTrue(state.findings.any { it.ruleId == RuleIds.ALGO_RSA_WEAK })
            } finally {
                // Cancels the polling loop; runTest would drain it forever otherwise.
                viewModel.stopPolling()
            }
        }

    @Test
    fun statusLineUsesDeviceLabelNotRawId() =
        runTest(dispatcher) {
            val fs = okio.fakefilesystem.FakeFileSystem()
            val store = RuleStore(fs = fs, dirProvider = { "/config" })
            // Android ids are raw USB paths - far too long for the status bar.
            val rawId = "usb:/dev/bus/usb/001/002"
            val source = FakeDeviceSource(listOf(DeviceListItem(rawId, "Security key #1", TransportType.USB)))
            val reader = FakeKeyReader()
            val viewModel = OverviewViewModel(source, reader, store, WeaknessEvaluator())
            try {
                advanceTimeBy(100.milliseconds)
                runCurrent()

                val status = viewModel.state.value.statusLine
                // No serial in the fake snapshot -> falls back to the label.
                assertTrue(status.contains("SECURITY KEY #1"), status)
                assertFalse(status.contains("DEV/BUS"), status)
            } finally {
                viewModel.stopPolling()
            }
        }

    @Test
    fun unlockSecretIsReusedOnRereads() =
        runTest(dispatcher) {
            val [viewModel, pair] = fixture()
            val reader = pair.second
            try {
                advanceTimeBy(100.milliseconds)
                runCurrent()

                viewModel.requestUnlock(AppletType.OATH)
                assertEquals(AppletType.OATH, viewModel.state.value.unlockingFor)

                viewModel.submitSecret(AppletType.OATH, "hunter2")
                advanceTimeBy(100.milliseconds)
                runCurrent()

                assertEquals(null, viewModel.state.value.unlockingFor)
                assertEquals("hunter2", reader.lastSecrets[AppletType.OATH])
            } finally {
                viewModel.stopPolling()
            }
        }

    @Test
    fun unpluggingDeviceWipesRememberedSecrets() =
        runTest(dispatcher) {
            val fs = okio.fakefilesystem.FakeFileSystem()
            val store = RuleStore(fs = fs, dirProvider = { "/config" })
            val source = FakeDeviceSource(listOf(DeviceListItem("k1", "Security key #1", TransportType.USB)))
            val reader = FakeKeyReader()
            val viewModel = OverviewViewModel(source, reader, store, WeaknessEvaluator())
            try {
                advanceTimeBy(100.milliseconds)
                runCurrent()

                // Remember an OATH secret for k1.
                viewModel.requestUnlock(AppletType.OATH)
                viewModel.submitSecret(AppletType.OATH, "hunter2")
                advanceTimeBy(100.milliseconds)
                runCurrent()
                assertEquals("hunter2", reader.lastSecrets[AppletType.OATH])

                // Unplug: selection clears and the secret is dropped.
                source.setDevices(emptyList())
                advanceTimeBy((POLL_INTERVAL + 100).milliseconds)
                runCurrent()
                assertEquals(null, viewModel.state.value.selectedId)

                // Replug: the key is re-read without the remembered secret.
                source.setDevices(listOf(DeviceListItem("k1", "Security key #1", TransportType.USB)))
                advanceTimeBy((POLL_INTERVAL + 100).milliseconds)
                runCurrent()
                assertEquals("k1", viewModel.state.value.selectedId)
                assertTrue(reader.readCount >= 3, "expected a fresh read after replug")
                assertTrue(reader.lastSecrets.isEmpty(), "secret survived unplug: ${reader.lastSecrets}")
            } finally {
                viewModel.stopPolling()
            }
        }

    @Test
    fun failedUnlockReopensDialogAndDropsSecret() =
        runTest(dispatcher) {
            val [viewModel, pair] = fixture()
            val reader = pair.second
            reader.oathLocked = true
            try {
                advanceTimeBy(100.milliseconds)
                runCurrent()
                assertEquals(
                    AppletStatus.LOCKED,
                    viewModel.state.value.snapshot
                        ?.oath
                        ?.status,
                )

                viewModel.requestUnlock(AppletType.OATH)
                viewModel.submitSecret(AppletType.OATH, "bad-password")
                advanceTimeBy(100.milliseconds)
                runCurrent()

                val state = viewModel.state.value
                assertEquals(AppletType.OATH, state.unlockingFor)
                assertNotNull(state.unlockError)
                assertTrue(state.unlockError.contains("wrong"), state.unlockError)

                // The rejected secret must not linger into later scans.
                viewModel.rescanNow()
                advanceTimeBy(100.milliseconds)
                runCurrent()
                assertTrue(reader.lastSecrets.isEmpty())
            } finally {
                viewModel.stopPolling()
            }
        }

    @Test
    fun saveRulesPersistsTomlAndReapplies() =
        runTest(dispatcher) {
            val fs = okio.fakefilesystem.FakeFileSystem()
            val store = RuleStore(fs = fs, dirProvider = { "/config" })
            val source = FakeDeviceSource(listOf(DeviceListItem("k1", "Security key #1", TransportType.USB)))
            val viewModel = OverviewViewModel(source, FakeKeyReader(), store, WeaknessEvaluator())
            try {
                advanceTimeBy(100.milliseconds)
                runCurrent()
                assertTrue(
                    viewModel.state.value.findings
                        .isNotEmpty(),
                )

                viewModel.saveRules(WeaknessRules(weakRsaBits = listOf(1024)))
                // RSA-2048 no longer selected as weak -> finding gone
                assertTrue(
                    viewModel.state.value.findings
                        .none { it.ruleId == RuleIds.ALGO_RSA_WEAK },
                )

                // persisted as TOML on disk
                val file = "/config/ynfo/rules.toml".toPath()
                val text = fs.source(file).buffer().readUtf8()
                assertTrue(text.contains("weakRsaBits"), text)
                assertEquals(WeaknessRules(weakRsaBits = listOf(1024)), store.load())
            } finally {
                viewModel.stopPolling()
            }
        }
}
