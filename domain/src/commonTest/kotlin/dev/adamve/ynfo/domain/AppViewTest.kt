package dev.adamve.ynfo.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppViewTest {
    @Test
    fun missingReportsRenderUnavailable() {
        val snap = KeySnapshot(deviceId = "d")
        AppletType.entries.forEach { type ->
            assertEquals(AppletStatus.UNAVAILABLE, snap.reportFor(type).status)
        }
    }

    @Test
    fun lockedOathHidesContentAndRequestsUnlock() {
        val snap =
            KeySnapshot(
                deviceId = "d",
                oath = OathReport(status = AppletStatus.LOCKED, passwordSet = true),
            )
        val view = snap.reportFor(AppletType.OATH)
        assertTrue(view.lockedContentHidden)
        assertEquals(AppletType.OATH, view.type)
        assertTrue(view.items.isEmpty())
    }

    @Test
    fun unlockedOathListsAccountsAndAlgorithms() {
        val snap =
            KeySnapshot(
                deviceId = "d",
                oath =
                    OathReport(
                        status = AppletStatus.OK,
                        passwordSet = false,
                        credentials =
                            listOf(
                                OathCredential("github:me", OathCredentialType.TOTP, OathAlgorithm.SHA1),
                            ),
                    ),
            )
        val view = snap.reportFor(AppletType.OATH)
        assertEquals("1", view.lines.toMap()["ACCOUNTS"])
        assertEquals("none", view.lines.toMap()["PASSWORD"])
        val item = view.items.single()
        assertTrue(item.text.contains("totp sha1"))
        // Default rules flag HMAC-SHA1, so the row renders as a warning.
        assertTrue(item.weak)
    }

    @Test
    fun pivCertRowsIncludeSlotAndAlgorithm() {
        val snap =
            KeySnapshot(
                deviceId = "d",
                piv =
                    PivReport(
                        status = AppletStatus.OK,
                        certificates =
                            listOf(
                                PivCertEntry("9a", "AUTHENTICATION", PublicKeyAlgo.rsa(2048), "adam"),
                                PivCertEntry("9c", "SIGNATURE", PublicKeyAlgo.rsa(4096), "adam"),
                            ),
                    ),
            )
        val rows = snap.reportFor(AppletType.PIV).items
        val auth = rows.first { it.text.startsWith("9a") }
        assertTrue(auth.text.contains("RSA-2048") && auth.text.contains("adam"))
        // 2048 is in the default weakRsaBits; 4096 is not.
        assertTrue(auth.weak)
        assertFalse(rows.last().weak)
    }

    @Test
    fun pivOffersPinEntryUntilSessionVerified() {
        fun viewFor(pinVerified: Boolean?) =
            KeySnapshot(deviceId = "d", piv = PivReport(status = AppletStatus.OK, pinVerified = pinVerified))
                .reportFor(AppletType.PIV)

        // Not attempted yet, or verified-and-rejected: entry stays offered.
        assertTrue(viewFor(null).pinEntryAvailable)
        assertTrue(viewFor(false).pinEntryAvailable)
        // Verified session: nothing left to enter.
        assertFalse(viewFor(true).pinEntryAvailable)
    }

    @Test
    fun pivDefaultCredentialRowsRender() {
        val snap =
            KeySnapshot(
                deviceId = "d",
                piv =
                    PivReport(
                        status = AppletStatus.OK,
                        defaultPin = true,
                        defaultPuk = false,
                        // Management-key metadata unsupported -> row omitted.
                        defaultManagementKey = null,
                    ),
            )
        val rows = snap.reportFor(AppletType.PIV).lines.toMap()
        assertEquals("YES - CHANGE IT", rows["DEFAULT PIN"])
        assertEquals("no", rows["DEFAULT PUK"])
        assertFalse(rows.containsKey("DEFAULT MGMT KEY"))
    }
}
