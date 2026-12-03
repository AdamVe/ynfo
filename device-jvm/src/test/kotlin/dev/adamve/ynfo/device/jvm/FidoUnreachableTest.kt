package dev.adamve.ynfo.device.jvm

import com.yubico.yubikit.core.Transport
import com.yubico.yubikit.core.YubiKeyConnection
import com.yubico.yubikit.core.YubiKeyDevice
import com.yubico.yubikit.core.util.Callback
import com.yubico.yubikit.core.util.Result
import dev.adamve.ynfo.device.api.DeviceRef
import dev.adamve.ynfo.domain.AppletStatus
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Regression cover for the "Security Key shows U2F-only" bug: whenever the FIDO
 * interface could not be opened, the reader fabricated versions=`[U2F_V2]` /
 * supportsCtap2=false, wrongly flagging CTAP2-capable keys as U2F-only.
 */
class FidoUnreachableTest {
    /** Every connection open fails - like a key whose enumerated faces cannot be re-resolved. */
    private val deadDevice =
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

    @Test
    fun reportsErrorInsteadOfFabricatedU2fWhenInterfaceUnreachable() {
        val entry = DeviceEntry(smartCard = deadDevice, fido = deadDevice)
        val reader = JvmKeyReader { id -> if (id == "k") entry else null }
        val snapshot = runBlocking { reader.read(DeviceRef("k"), emptyMap(), false) }
        val fido = assertNotNull(snapshot.fido)
        assertEquals(AppletStatus.ERROR, fido.status)
        assertTrue(fido.versions.isEmpty(), "must not claim protocols it never verified")
        assertNull(fido.supportsCtap2)
        assertEquals(true, fido.note?.contains("unreachable"), "note should explain the failure: ${fido.note}")
    }
}
