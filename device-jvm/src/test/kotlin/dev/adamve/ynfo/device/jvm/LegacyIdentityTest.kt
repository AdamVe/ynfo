package dev.adamve.ynfo.device.jvm

import com.yubico.yubikit.core.Transport
import com.yubico.yubikit.core.Version
import com.yubico.yubikit.core.YubiKeyConnection
import com.yubico.yubikit.core.YubiKeyDevice
import com.yubico.yubikit.core.smartcard.AppId
import com.yubico.yubikit.core.smartcard.SmartCardConnection
import com.yubico.yubikit.core.util.Callback
import com.yubico.yubikit.core.util.Result
import com.yubico.yubikit.management.Capability
import com.yubico.yubikit.management.DeviceInfo
import dev.adamve.ynfo.device.api.DeviceRef
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LegacyIdentityTest {
    /**
     * Stands in for a pre-4.1 CCID connection: answers SELECTs for [presentAids] and the OTP
     * serial command only when [serial] is set. Everything else gets FILE_NOT_FOUND.
     */
    private class FakeLegacyCard(
        private val presentAids: Set<ByteArray>,
        private val serial: Int?,
    ) : SmartCardConnection {
        override fun getTransport(): Transport = Transport.USB

        override fun isExtendedLengthApduSupported(): Boolean = false

        override fun getAtr(): ByteArray = byteArrayOf()

        override fun sendAndReceive(apdu: ByteArray): ByteArray {
            // GET SERIAL: 00 01 10 00
            if (apdu.size >= 3 && apdu[1] == 0x01.toByte() && apdu[2] == 0x10.toByte()) {
                return if (serial != null) {
                    byteArrayOf(
                        (serial shr 24).toByte(),
                        (serial shr 16).toByte(),
                        (serial shr 8).toByte(),
                        serial.toByte(),
                    ) + ok()
                } else {
                    fileNotFound()
                }
            }
            // SELECT AID: 00 A4 04 00 <lc> <aid...>
            if (apdu.size >= 6 && apdu[1] == 0xA4.toByte()) {
                val lc = apdu[4].toInt() and 0xFF
                val aid = apdu.copyOfRange(5, 5 + lc)
                if (presentAids.any { it.contentEquals(aid) }) {
                    return if (aid.contentEquals(AppId.OTP)) otpStatus() else ok()
                }
            }
            return fileNotFound()
        }

        /** Firmware 3.5.0 plus a config state marking both slots configured. */
        private fun otpStatus(): ByteArray =
            byteArrayOf(0x03, 0x05, 0x00, 0x00, 0x03, 0x00, 0x00, 0x00, 0x00, 0x00) + ok()

        private fun ok(): ByteArray = byteArrayOf(0x90.toByte(), 0x00)

        private fun fileNotFound(): ByteArray = byteArrayOf(0x6A, 0x82.toByte())

        override fun close() {}
    }

    @Test
    fun synthesizesVersionSerialAndCapabilities() {
        val card = FakeLegacyCard(presentAids = setOf(AppId.OTP, AppId.OATH, AppId.FIDO), serial = 1234567)
        val info = synthesizeLegacyDeviceInfo(card)
        assertNotNull(info)
        assertEquals("3.5.0", info.version.toString())
        assertEquals(1234567, info.serialNumber)
        val caps = info.getSupportedCapabilities(Transport.USB)
        assertTrue(caps and Capability.OTP.bit != 0)
        assertTrue(caps and Capability.OATH.bit != 0)
        assertTrue(caps and Capability.U2F.bit != 0)
        assertEquals(0, caps and Capability.PIV.bit)
        assertEquals(0, caps and Capability.OPENPGP.bit)
    }

    @Test
    fun hidesSerialWhenNotApiVisible() {
        val card = FakeLegacyCard(presentAids = setOf(AppId.OTP), serial = null)
        val info = synthesizeLegacyDeviceInfo(card)
        assertNotNull(info)
        assertEquals("3.5.0", info.version.toString())
        assertNull(info.serialNumber)
    }

    @Test
    fun returnsNullForUnidentifiableHardware() {
        val card = FakeLegacyCard(presentAids = emptySet(), serial = null)
        assertNull(synthesizeLegacyDeviceInfo(card))
    }

    @Test
    fun prefersDiscoveryInfoWhenNoConnectionCanOpen() {
        // The NEO situation: the PID table claims CCID support, but every open fails
        // (PC/SC does not expose the interface, firmware too old for a TLV read).
        // The identity computed during discovery must still reach the snapshot.
        val deadDevice =
            object : YubiKeyDevice {
                override fun getTransport(): Transport = Transport.USB

                override fun supportsConnection(connectionType: Class<out YubiKeyConnection>): Boolean = true

                override fun <T : YubiKeyConnection> openConnection(connectionType: Class<T>): T =
                    throw java.io.IOException("Could not open ${connectionType.simpleName}")

                override fun <T : YubiKeyConnection> requestConnection(
                    connectionType: Class<T>,
                    callback: Callback<Result<T, java.io.IOException>>,
                ) = Unit
            }
        val discoveryInfo =
            DeviceInfo
                .Builder()
                .version(Version(3, 5, 0))
                .serialNumber(112233)
                .supportedCapabilities(mapOf(Transport.USB to (Capability.OTP.bit or Capability.U2F.bit)))
                .build()
        val entry = DeviceEntry(smartCard = deadDevice, info = discoveryInfo)
        val reader = JvmKeyReader { id -> if (id == "k") entry else null }
        val snapshot = runBlocking { reader.read(DeviceRef("k"), emptyMap(), false) }
        assertEquals("3.5.0", snapshot.identity?.firmwareVersion)
        assertEquals(112233, snapshot.identity?.serialNumber)
    }
}
