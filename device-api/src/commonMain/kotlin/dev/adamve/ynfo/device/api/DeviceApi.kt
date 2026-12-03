// Platform-neutral contract between the UI layer and platform transports.
package dev.adamve.ynfo.device.api

import dev.adamve.ynfo.domain.AppletType
import dev.adamve.ynfo.domain.KeySnapshot
import dev.adamve.ynfo.domain.TransportType
import kotlinx.coroutines.flow.StateFlow

/** One connected security key as presented to the user in the device switcher. */
data class DeviceListItem(
    /** Stable identifier for the current connection session. */
    val id: String,
    /** Display label */
    val label: String,
    val transport: TransportType,
    val serialNumber: Int? = null,
)

/** Opaque reference passed from [DeviceSource] to [KeyReader]. */
data class DeviceRef(
    val id: String,
)

/** Discovers connected security keys. Implementations are platform-specific. */
interface DeviceSource {
    /** Currently attached devices; updated by [refresh]. */
    val devices: StateFlow<List<DeviceListItem>>

    /** Re-enumerate hardware. Safe to call repeatedly (polling). */
    suspend fun refresh()
}

/** Reads an inspection snapshot from one device. */
interface KeyReader {
    /**
     * Inspect the device. Secrets supplied by the user (per applet) unlock
     * protected content; missing entries leave protected applets LOCKED.
     * When [probeDefaults] is true the reader may try factory-default PINs to
     * detect unmodified credentials (costs PIN retry counters on failure).
     */
    suspend fun read(
        ref: DeviceRef,
        secrets: Map<AppletType, String> = emptyMap(),
        probeDefaults: Boolean = false,
    ): KeySnapshot
}
