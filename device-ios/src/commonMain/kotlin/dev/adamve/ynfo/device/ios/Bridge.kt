// iOS bridge: Kotlin side of the Swift (yubikit-swift) integration.
//
// The Swift app implements [YnfoNativeBridge] and registers it in
// [IosBridgeHolder] at launch. Communication crosses the ObjC boundary as
// JSON strings serialized with YnfoSerialization, keeping the exported
// interface trivial for Swift/Codable to consume.
package dev.adamve.ynfo.device.ios

import dev.adamve.ynfo.device.api.DeviceListItem
import dev.adamve.ynfo.device.api.DeviceRef
import dev.adamve.ynfo.device.api.DeviceSource
import dev.adamve.ynfo.device.api.KeyReader
import dev.adamve.ynfo.domain.AppletType
import dev.adamve.ynfo.domain.KeySnapshot
import dev.adamve.ynfo.domain.TransportType
import dev.adamve.ynfo.domain.YnfoSerialization
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds

/** Callback-based contract implemented on the Swift side with YubiKit. */
interface YnfoNativeBridge {
    /** Invoke callback with a JSON array of [NativeDeviceDto]; null on failure. */
    fun listDevices(callback: (String?) -> Unit)

    /**
     * Invoke callback with a JSON [KeySnapshot] (see YnfoSerialization).
     * [secretsJson] is a JSON object mapping AppletType name -> PIN/password.
     */
    fun readKey(
        deviceId: String,
        secretsJson: String?,
        probeDefaults: Boolean,
        callback: (String?) -> Unit,
    )
}

@Serializable
data class NativeDeviceDto(
    val id: String,
    val label: String,
    val transport: String = "USB",
    val serialNumber: Int? = null,
)

/** Set exactly once from application didFinishLaunching. */
object IosBridgeHolder {
    var bridge: YnfoNativeBridge? = null
}

private const val BRIDGE_TIMEOUT_MS = 15_000L

class IosUnavailableException : Exception("iOS bridge not registered or timed out")

class IosDeviceSource : DeviceSource {
    private val _devices = MutableStateFlow<List<DeviceListItem>>(emptyList())
    override val devices: StateFlow<List<DeviceListItem>> = _devices.asStateFlow()

    override suspend fun refresh() {
        val bridge =
            IosBridgeHolder.bridge ?: run {
                _devices.value = emptyList()
                return
            }
        val json = requestJson(BRIDGE_TIMEOUT_MS) { cb -> bridge.listDevices(cb) }
        _devices.value = json?.let {
            runCatching {
                YnfoSerialization.json.decodeFromString<Array<NativeDeviceDto>>(it).map { dto ->
                    DeviceListItem(
                        id = dto.id,
                        label = dto.label,
                        transport =
                            runCatching { TransportType.valueOf(dto.transport) }
                                .getOrDefault(TransportType.NFC),
                        serialNumber = dto.serialNumber,
                    )
                }
            }.getOrDefault(emptyList())
        } ?: emptyList()
    }
}

class IosKeyReader : KeyReader {
    override suspend fun read(
        ref: DeviceRef,
        secrets: Map<AppletType, String>,
        probeDefaults: Boolean,
    ): KeySnapshot {
        val bridge = IosBridgeHolder.bridge ?: throw IosUnavailableException()
        val secretsJson =
            if (secrets.isEmpty()) {
                null
            } else {
                YnfoSerialization.json.encodeToString(secrets.mapKeys { it.key.name })
            }
        val json =
            requestJson(BRIDGE_TIMEOUT_MS) { cb ->
                bridge.readKey(ref.id, secretsJson, probeDefaults, cb)
            } ?: throw IosUnavailableException()
        return YnfoSerialization.decodeSnapshotJson(json)
    }
}

private suspend fun requestJson(
    timeoutMs: Long,
    call: ((String?) -> Unit) -> Unit,
): String? =
    withTimeoutOrNull(timeoutMs.milliseconds) {
        suspendCancellableCoroutine { cont ->
            call { result -> cont.resume(result) }
        }
    }
