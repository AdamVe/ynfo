// Android discovery backed by yubikit-android's YubiKitManager: callback-driven
// USB enumeration (the library registers its own receivers, replays attached
// keys and shows the system permission prompt) plus NFC reader-mode taps while
// the activity is in the foreground.
package dev.adamve.ynfo.device.android

import android.app.Activity
import android.content.Context
import com.yubico.yubikit.android.YubiKitManager
import com.yubico.yubikit.android.transport.nfc.NfcConfiguration
import com.yubico.yubikit.android.transport.nfc.NfcYubiKeyDevice
import com.yubico.yubikit.android.transport.usb.UsbConfiguration
import com.yubico.yubikit.android.transport.usb.UsbYubiKeyDevice
import com.yubico.yubikit.core.fido.FidoConnection
import com.yubico.yubikit.core.otp.OtpConnection
import com.yubico.yubikit.core.smartcard.SmartCardConnection
import dev.adamve.ynfo.device.api.DeviceListItem
import dev.adamve.ynfo.device.api.DeviceSource
import dev.adamve.ynfo.device.jvm.DeviceEntry
import dev.adamve.ynfo.device.jvm.DeviceLookup
import dev.adamve.ynfo.domain.TransportType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class AndroidDeviceSource(
    context: Context,
) : DeviceSource {
    private val manager = YubiKitManager(context)

    private val entries = ConcurrentHashMap<String, DeviceEntry>()
    private val labels = ConcurrentHashMap<String, String>()
    private val usbDiscoveryStarted = AtomicBoolean(false)

    val lookup: DeviceLookup get() = DeviceLookup { id -> entries[id] }

    private val _devices = MutableStateFlow<List<DeviceListItem>>(emptyList())
    override val devices: StateFlow<List<DeviceListItem>> = _devices.asStateFlow()

    /**
     * Starts USB discovery exactly once per process. The library replays keys that
     * are already attached and invokes the listener only after USB access has been
     * granted, so no permission plumbing is needed here. Deliberately never stopped:
     * re-registering would close and re-discover live devices mid-poll.
     */
    fun startUsbDiscovery() {
        if (!usbDiscoveryStarted.compareAndSet(false, true)) return
        manager.startUsbDiscovery(UsbConfiguration()) { device -> onUsbDevice(device) }
    }

    /**
     * Starts NFC reader mode; [activity] must be in the foreground. Silently does
     * nothing when the device has no NFC adapter or NFC is switched off.
     */
    fun startNfcDiscovery(activity: Activity) {
        runCatching {
            manager.startNfcDiscovery(NfcConfiguration().timeout(NFC_TIMEOUT_MS), activity) { device ->
                onNfcDevice(device)
            }
        }
    }

    /** Stops NFC reader mode; safe to call even if starting never succeeded. */
    fun stopNfcDiscovery(activity: Activity) {
        runCatching { manager.stopNfcDiscovery(activity) }
    }

    override suspend fun refresh() {
        // Discovery is push-based; republishing keeps the polling loop cheap.
        publish()
    }

    private fun onUsbDevice(device: UsbYubiKeyDevice) {
        // A USB attachment supersedes any lingering NFC entry: taps are ephemeral
        // (the tag leaves the field without a detach signal), so a surviving
        // "nfc:tapped" entry is either the same key now plugged in via USB or a
        // dead ghost that only fails its reads. Keeping both forced the user to
        // re-select the live key by hand.
        if (entries.remove(NFC_DEVICE_ID) != null) {
            labels.remove(NFC_DEVICE_ID)
        }
        val id = "usb:${device.usbDevice.deviceName}"
        entries[id] =
            DeviceEntry(
                smartCard = device.takeIf { it.supportsConnection(SmartCardConnection::class.java) },
                fido = device.takeIf { it.supportsConnection(FidoConnection::class.java) },
                otp = device.takeIf { it.supportsConnection(OtpConnection::class.java) },
            )
        labels[id] = label(device)
        // The manager closes detached devices; that hook is our detach signal.
        device.setOnClosed {
            entries.remove(id)
            labels.remove(id)
            publish()
        }
        publish()
    }

    private fun onNfcDevice(device: NfcYubiKeyDevice) {
        // A new tap replaces the previous one. The replaced device is only dropped
        // from the list; probing its dead tag would race the reader. A lingering
        // entry is cleaned up when a USB key attaches (see onUsbDevice).
        entries[NFC_DEVICE_ID] = DeviceEntry(smartCard = device, transport = TransportType.NFC)
        labels[NFC_DEVICE_ID] = "Security key · NFC tap"
        publish()
    }

    private fun publish() {
        _devices.value =
            entries.keys.sorted().map { id ->
                DeviceListItem(
                    id = id,
                    label = labels[id] ?: "Security key",
                    transport = entries.getValue(id).transport,
                )
            }
    }

    private fun label(device: UsbYubiKeyDevice): String {
        val base = device.usbDevice.productName?.takeIf { it.isNotBlank() } ?: "Security key"
        return if (device.hasPermission()) base else "$base · permission needed"
    }

    companion object {
        const val NFC_DEVICE_ID = "nfc:tapped"
        private const val NFC_TIMEOUT_MS = 15000
    }
}
