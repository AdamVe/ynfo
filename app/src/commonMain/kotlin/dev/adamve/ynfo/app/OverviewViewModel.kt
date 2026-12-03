// Single screen-state holder for the key overview.
package dev.adamve.ynfo.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.adamve.ynfo.app.data.RuleStore
import dev.adamve.ynfo.device.api.DeviceListItem
import dev.adamve.ynfo.device.api.DeviceRef
import dev.adamve.ynfo.device.api.DeviceSource
import dev.adamve.ynfo.device.api.KeyReader
import dev.adamve.ynfo.domain.AppletStatus
import dev.adamve.ynfo.domain.AppletType
import dev.adamve.ynfo.domain.Finding
import dev.adamve.ynfo.domain.KeySnapshot
import dev.adamve.ynfo.domain.WeaknessEvaluator
import dev.adamve.ynfo.domain.WeaknessRules
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

data class UiState(
    val devices: List<DeviceListItem> = emptyList(),
    val selectedId: String? = null,
    val snapshot: KeySnapshot? = null,
    val findings: List<Finding> = emptyList(),
    val rules: WeaknessRules = WeaknessRules(),
    val reading: Boolean = false,
    /** Applet currently showing the PIN/password dialog. */
    val unlockingFor: AppletType? = null,
    /** Last authentication failure shown inside the unlock dialog. */
    val unlockError: String? = null,
    val showSettings: Boolean = false,
    val statusLine: String = "STANDBY",
)

class OverviewViewModel(
    private val source: DeviceSource,
    private val reader: KeyReader,
    private val ruleStore: RuleStore,
    private val evaluator: WeaknessEvaluator,
) : ViewModel() {
    private val _state = MutableStateFlow(UiState(rules = ruleStore.load()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Secrets entered this session, per device, so re-reads stay unlocked. */
    private val secrets = mutableMapOf<String, MutableMap<AppletType, String>>()

    private var lastReadFor: String? = null

    init {
        viewModelScope.launch {
            while (isActive) {
                source.refresh()
                reconcileSelection()
                val current = _state.value
                if (current.selectedId != null && current.selectedId != lastReadFor && !current.reading) {
                    readSelected()
                }
                delay(POLL_INTERVAL_MS.milliseconds)
            }
        }
    }

    fun selectDevice(id: String) {
        if (_state.value.selectedId == id) return
        _state.update { it.copy(selectedId = id, snapshot = null, findings = emptyList()) }
        viewModelScope.launch { readSelected() }
    }

    /** Stops the device polling loop (used by tests; ViewModel.clear is internal here). */
    fun stopPolling() {
        viewModelScope.cancel()
    }

    fun requestUnlock(applet: AppletType) {
        _state.update { it.copy(unlockingFor = applet, unlockError = null) }
    }

    fun dismissUnlock() {
        _state.update { it.copy(unlockingFor = null, unlockError = null) }
    }

    /**
     * Stores the secret and re-reads; when the applet still reports a failure
     * the secret is dropped again and the dialog stays open with the reason.
     */
    fun submitSecret(
        applet: AppletType,
        secret: String,
    ) {
        val deviceId = _state.value.selectedId ?: return
        _state.update { it.copy(unlockError = null) }
        viewModelScope.launch {
            val deviceSecrets = secrets.getOrPut(deviceId) { mutableMapOf() }
            deviceSecrets[applet] = secret
            val snapshot = readSelected()
            val failure = authenticationFailure(snapshot, applet)
            if (failure != null) {
                deviceSecrets.remove(applet)
                _state.update { it.copy(unlockingFor = applet, unlockError = failure) }
            } else {
                _state.update { it.copy(unlockingFor = null, unlockError = null) }
            }
        }
    }

    /** Null when [applet] looks authenticated in [snapshot]; otherwise a display message. */
    private fun authenticationFailure(
        snapshot: KeySnapshot?,
        applet: AppletType,
    ): String? {
        snapshot ?: return "read failed - check the key connection"
        return when (applet) {
            AppletType.OATH -> {
                val r = snapshot.oath ?: return "no OATH data"
                when (r.status) {
                    AppletStatus.OK -> null
                    else -> r.note ?: "wrong OATH password"
                }
            }

            AppletType.PIV -> {
                val r = snapshot.piv ?: return "no PIV data"
                when {
                    r.status != AppletStatus.OK -> r.note ?: "PIV read failed"
                    r.pinVerified != true -> r.note ?: "wrong PIV PIN"
                    else -> null
                }
            }

            AppletType.OPENPGP -> {
                val r = snapshot.openPgp ?: return "no OpenPGP data"
                when {
                    r.status != AppletStatus.OK -> r.note ?: "OpenPGP read failed"
                    r.pinVerified != true -> r.note ?: "wrong OpenPGP PIN"
                    else -> null
                }
            }

            AppletType.FIDO -> {
                val r = snapshot.fido ?: return "no FIDO data"
                when {
                    r.status != AppletStatus.OK -> r.note ?: "FIDO read failed"
                    r.note != null -> r.note
                    else -> null
                }
            }

            AppletType.OTP -> {
                null
            }
        }
    }

    fun rescanNow() {
        viewModelScope.launch {
            source.refresh()
            readSelected()
        }
    }

    fun toggleSettings(show: Boolean) {
        _state.update { it.copy(showSettings = show) }
    }

    fun saveRules(rules: WeaknessRules) {
        ruleStore.save(rules)
        _state.update { it.copy(rules = rules) }
        recomputeFindings()
    }

    private fun reconcileSelection() {
        val devices = source.devices.value
        // Unplugging re-locks a key: drop any secrets remembered for
        // devices that are no longer present.
        val present = devices.map { it.id }.toSet()
        secrets.keys.retainAll(present)
        // A returning device must trigger a fresh read even with the same id.
        if (_state.value.selectedId !in present) lastReadFor = null
        _state.update { state ->
            when {
                devices.isEmpty() -> {
                    state.copy(devices = devices, selectedId = null, snapshot = null, findings = emptyList())
                }

                state.selectedId == null || state.selectedId !in devices.map { it.id } -> {
                    state.copy(devices = devices, selectedId = devices.first().id)
                }

                else -> {
                    state.copy(devices = devices)
                }
            }
        }
    }

    private suspend fun readSelected(): KeySnapshot? {
        val deviceId = _state.value.selectedId ?: return null
        val label = statusLabel(deviceId)
        _state.update { it.copy(reading = true, statusLine = "SCANNING ${label.uppercase()} ...") }
        val result =
            runCatching {
                reader.read(
                    ref = DeviceRef(deviceId),
                    secrets = secrets[deviceId].orEmpty(),
                    probeDefaults = _state.value.rules.probeDefaultPin,
                )
            }
        return result
            .onSuccess { snapshot ->
                lastReadFor = deviceId
                val serial = snapshot.identity?.serialNumber?.toString() ?: label
                _state.update {
                    it.copy(
                        snapshot = snapshot,
                        reading = false,
                        statusLine = "SCAN COMPLETE ${serial.uppercase()}",
                    )
                }
                recomputeFindings()
            }.onFailure { error ->
                lastReadFor = null
                _state.update {
                    it.copy(reading = false, statusLine = "SCAN FAILED: ${brief(error)}")
                }
            }.getOrNull()
    }

    private fun recomputeFindings() {
        val snapshot = _state.value.snapshot
        _state.update {
            it.copy(findings = snapshot?.let { s -> evaluator.evaluate(s, it.rules) }.orEmpty())
        }
    }

    private fun brief(t: Throwable): String = t.message?.take(80) ?: (t::class.simpleName ?: "error")

    /** Human-readable name for status lines; raw ids (USB paths) are the last resort. */
    private fun statusLabel(deviceId: String): String =
        _state.value.devices
            .firstOrNull { it.id == deviceId }
            ?.label ?: deviceId

    companion object {
        private const val POLL_INTERVAL_MS = 2_000L
    }
}
