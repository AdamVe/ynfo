// Desktop discovery backed by com.yubico.yubikit:desktop (PCSC + HID).
package dev.adamve.ynfo.device.desktop

import com.yubico.yubikit.core.Transport
import com.yubico.yubikit.core.YubiKeyConnection
import com.yubico.yubikit.core.fido.FidoConnection
import com.yubico.yubikit.core.otp.OtpConnection
import com.yubico.yubikit.core.smartcard.SmartCardConnection
import com.yubico.yubikit.desktop.DesktopDeviceRecord
import com.yubico.yubikit.desktop.YubiKitManager
import dev.adamve.ynfo.device.api.DeviceListItem
import dev.adamve.ynfo.device.api.DeviceSource
import dev.adamve.ynfo.device.jvm.DeviceEntry
import dev.adamve.ynfo.device.jvm.DeviceLookup
import dev.adamve.ynfo.device.jvm.displayName
import dev.adamve.ynfo.domain.TransportType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Call once at startup before using PCSC on macOS. */
fun prepareDesktopEnvironment() {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    if (os.contains("mac")) {
        System.setProperty(
            "sun.security.smartcardio.library",
            "/System/Library/Frameworks/PCSC.framework/Versions/Current/PCSC",
        )
    }
}

/** Thread-safe id -> merged device faces map shared between source and reader. */
class DesktopRegistry : DeviceLookup {
    private val entries = ConcurrentHashMap<String, DeviceEntry>()

    fun replaceAll(newEntries: Map<String, DeviceEntry>) {
        entries.keys.retainAll(newEntries.keys)
        entries.putAll(newEntries)
    }

    override fun resolve(id: String): DeviceEntry? = entries[id]
}

class DesktopDeviceSource(
    private val manager: YubiKitManager = YubiKitManager(),
    private val registry: DesktopRegistry = DesktopRegistry(),
) : DeviceSource {
    val lookup: DeviceLookup get() = registry

    private val _devices = MutableStateFlow<List<DeviceListItem>>(emptyList())
    override val devices: StateFlow<List<DeviceListItem>> = _devices.asStateFlow()

    override suspend fun refresh() =
        withContext(Dispatchers.IO) {
            // Enumerate CCID first on purpose: the library eagerly resolves the
            // first face it sees and derives every record's identity from it, and
            // the default connection-type set iterates in per-JVM-run random
            // order. CCID carries the richest readInfo (real serial/version even
            // on pre-4.1 firmware via applet probing); letting FIDO-HID win the
            // race used to degrade legacy-key identities to baseline placeholders.
            val records =
                runCatching {
                    manager.listDeviceRecords(
                        linkedSetOf<Class<out YubiKeyConnection>>(
                            SmartCardConnection::class.java,
                            OtpConnection::class.java,
                            FidoConnection::class.java,
                        ),
                    )
                }.getOrElse {
                    registry.replaceAll(emptyMap())
                    _devices.value = emptyList()
                    return@withContext
                }

            // Merge the separate PCSC / OTP-HID / FIDO-HID faces of one key.
            val grouped = LinkedHashMap<String, MutableList<DesktopDeviceRecord>>()
            for (record in records) {
                val key = mergeKey(record)
                grouped.getOrPut(key) { mutableListOf() } += record
            }

            val items =
                grouped.map { (id, faces) ->
                    val transport =
                        when {
                            faces.any { it.device.transport == Transport.NFC } -> TransportType.NFC
                            else -> TransportType.USB
                        }
                    DeviceListItem(
                        id = id,
                        label = label(faces),
                        transport = transport,
                        serialNumber = faces.firstNotNullOfOrNull { it.info.serialNumber },
                    )
                }

            registry.replaceAll(
                grouped.entries.associate { (id, faces) ->
                    id to
                        DeviceEntry(
                            smartCard = faces.supporting(SmartCardConnection::class.java)?.device,
                            fido = faces.supporting(FidoConnection::class.java)?.device,
                            otp = faces.supporting(OtpConnection::class.java)?.device,
                            transport =
                                when {
                                    faces.any { it.device.transport == Transport.NFC } -> TransportType.NFC
                                    else -> TransportType.USB
                                },
                            // The library already ran DeviceUtil.readInfo per record over
                            // whichever face enumerated; reuse it instead of re-reading.
                            info = faces.firstNotNullOfOrNull { runCatching { it.info }.getOrNull() },
                        )
                },
            )
            _devices.value = items
        }

    private fun mergeKey(record: DesktopDeviceRecord): String {
        val serial = record.info.serialNumber
        if (serial != null) return "serial:$serial"
        val fingerprint = runCatching { record.selector.fingerprint }.getOrNull()
        return "face:${fingerprint ?: record.device.hashCode()}"
    }

    private fun label(faces: List<DesktopDeviceRecord>): String {
        val info = faces.firstNotNullOfOrNull { runCatching { it.info }.getOrNull() }
        // Same naming the identity panel shows; legacy keys report no name,
        // so one is derived from version/capabilities instead.
        val base = displayName(info) ?: "Security key"
        val serial = faces.firstNotNullOfOrNull { it.info.serialNumber }
        val transport = if (faces.any { it.device.transport == Transport.NFC }) "NFC" else "USB"
        return buildString {
            append(base)
            if (serial != null) append(" · #$serial")
            append(" · $transport")
        }
    }

    private fun List<DesktopDeviceRecord>.supporting(type: Class<out YubiKeyConnection>): DesktopDeviceRecord? =
        firstOrNull { it.device.supportsConnection(type) }
}
