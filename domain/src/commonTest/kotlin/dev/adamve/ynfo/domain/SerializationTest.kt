package dev.adamve.ynfo.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SerializationTest {
    @Test
    fun rulesSurviveTomlRoundTrip() {
        val rules =
            WeaknessRules(
                flagMissingPin = false,
                weakRsaBits = listOf(1024, 4096),
                weakCurves = listOf("P-256", "SECP384R1"),
                probeDefaultPin = true,
            )
        val toml = YnfoSerialization.encodeRulesToml(rules)
        assertEquals(rules, YnfoSerialization.decodeRulesToml(toml))
    }

    @Test
    fun handWrittenTomlDecodesWithDefaultsForMissingKeys() {
        val text =
            """
            weakRsaBits = [1024]
            flagOathSha1 = false
            """.trimIndent()
        val rules = YnfoSerialization.decodeRulesToml(text)
        assertEquals(listOf(1024), rules.weakRsaBits)
        assertEquals(false, rules.flagOathSha1)
        // untouched keys keep defaults
        assertEquals(true, rules.flagMissingPin)
        assertEquals(true, rules.flagFidoU2fOnly)
    }

    @Test
    fun multiLineArraysInHandWrittenTomlDecode() {
        // Users hand-edit rules.toml and format lists across lines; the decoder must accept it.
        val text =
            """
            weakRsaBits = [
                1024,
                2048
            ]
            weakCurves = [
                "P-256",
                "ED25519",
                "SECP256K1"
            ]
            flagOathSha1 = true
            """.trimIndent()
        val rules = YnfoSerialization.decodeRulesToml(text)
        assertEquals(listOf(1024, 2048), rules.weakRsaBits)
        assertEquals(listOf("P-256", "ED25519", "SECP256K1"), rules.weakCurves)
        assertEquals(true, rules.flagOathSha1)
    }

    @Test
    fun legacyAndUnknownKeysInTomlAreIgnored() {
        // Files written before the RSA toggles carry rsaBelowBits; decoding must not
        // choke on it (RuleStore would silently fall back to defaults otherwise).
        val text =
            """
            rsaBelowBits = 2048
            futureOption = "whatever"
            """.trimIndent()
        val rules = YnfoSerialization.decodeRulesToml(text)
        assertEquals(WeaknessRules().weakRsaBits, rules.weakRsaBits)
    }

    @Test
    fun fullSnapshotSurvivesJsonRoundTrip() {
        val snapshot =
            KeySnapshot(
                deviceId = "usb:1234",
                identity =
                    KeyIdentity(
                        serialNumber = 1234,
                        firmwareVersion = "5.7.1",
                        formFactor = "USB-A Keychain",
                        transport = TransportType.USB,
                        usbEnabledCapabilities = listOf("OTPG", "U2F", "FFA", "OPGP", "PIV", "HCO"),
                    ),
                oath =
                    OathReport(
                        status = AppletStatus.OK,
                        passwordSet = true,
                        credentials =
                            listOf(
                                OathCredential(
                                    "github",
                                    OathCredentialType.TOTP,
                                    OathAlgorithm.SHA1,
                                    digits = 6,
                                    periodSeconds = 30,
                                ),
                            ),
                    ),
                otp = OtpReport(status = AppletStatus.ERROR, note = "config nonce mismatch"),
                openPgp =
                    OpenPgpReport(
                        status = AppletStatus.OK,
                        keys = listOf(PgpKeyEntry(PgpSlot.SIGNATURE, PublicKeyAlgo.ecdsa("P-256"), "AABBCCDD")),
                    ),
                piv =
                    PivReport(
                        status = AppletStatus.LOCKED,
                        serialNumber = 1234,
                        certificates =
                            listOf(
                                PivCertEntry("9a", "PIV Authentication", PublicKeyAlgo.rsa(2048), "adam"),
                            ),
                    ),
                fido =
                    FidoReport(
                        status = AppletStatus.OK,
                        versions = listOf("U2F_V2", "FIDO_2_0"),
                        supportsCtap2 = true,
                        clientPinConfigured = false,
                    ),
                readTimestampMs = 1700000000000,
            )
        val decoded = YnfoSerialization.decodeSnapshotJson(YnfoSerialization.encodeSnapshotJson(snapshot))
        assertEquals(snapshot, decoded)
    }

    @Test
    fun evaluatorSeesThroughRoundTrippedSnapshot() {
        val snapshot =
            KeySnapshot(
                deviceId = "d",
                piv =
                    PivReport(
                        status = AppletStatus.OK,
                        certificates = listOf(PivCertEntry("9a", "auth", PublicKeyAlgo.rsa(2048))),
                    ),
            )
        val restored = YnfoSerialization.decodeSnapshotJson(YnfoSerialization.encodeSnapshotJson(snapshot))
        val findings = WeaknessEvaluator().evaluate(restored, WeaknessRules())
        assertTrue(findings.any { it.ruleId == RuleIds.ALGO_RSA_WEAK })
    }
}
