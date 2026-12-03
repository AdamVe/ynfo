package dev.adamve.ynfo.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WeaknessEvaluatorTest {
    private val evaluator = WeaknessEvaluator()
    private val defaultRules = WeaknessRules()

    private fun snapshot(
        oath: OathReport? = null,
        openPgp: OpenPgpReport? = null,
        piv: PivReport? = null,
        fido: FidoReport? = null,
    ) = KeySnapshot(deviceId = "test", oath = oath, openPgp = openPgp, piv = piv, fido = fido)

    private fun ruleIds(findings: List<Finding>) = findings.map { it.ruleId }.toSet()

    // ---- RSA sizes ----

    @Test
    fun rsa2048FlaggedByDefault() {
        val snap =
            snapshot(
                piv =
                    PivReport(
                        status = AppletStatus.OK,
                        certificates = listOf(PivCertEntry("9a", "PIV Authentication", PublicKeyAlgo.rsa(2048))),
                    ),
            )
        val findings = evaluator.evaluate(snap, defaultRules)
        assertTrue(RuleIds.ALGO_RSA_WEAK in ruleIds(findings))
        assertEquals(Severity.WARNING, findings.single { it.ruleId == RuleIds.ALGO_RSA_WEAK }.severity)
    }

    @Test
    fun rsa1024IsCritical() {
        val snap =
            snapshot(
                openPgp =
                    OpenPgpReport(
                        status = AppletStatus.OK,
                        keys = listOf(PgpKeyEntry(PgpSlot.SIGNATURE, PublicKeyAlgo.rsa(1024))),
                    ),
            )
        val finding =
            evaluator
                .evaluate(snap, defaultRules)
                .single { it.ruleId == RuleIds.ALGO_RSA_WEAK }
        assertEquals(Severity.CRITICAL, finding.severity)
    }

    @Test
    fun rsa3072NotFlaggedByDefault() {
        val snap =
            snapshot(
                piv =
                    PivReport(
                        status = AppletStatus.OK,
                        certificates = listOf(PivCertEntry("9a", "auth", PublicKeyAlgo.rsa(3072))),
                    ),
            )
        assertFalse(RuleIds.ALGO_RSA_WEAK in ruleIds(evaluator.evaluate(snap, defaultRules)))
    }

    @Test
    fun rsaSelectionIsConfigurable() {
        val snap =
            snapshot(
                piv =
                    PivReport(
                        status = AppletStatus.OK,
                        certificates = listOf(PivCertEntry("9a", "auth", PublicKeyAlgo.rsa(2048))),
                    ),
            )
        // Only RSA-1024 selected as weak -> RSA-2048 passes.
        val relaxed = WeaknessRules(weakRsaBits = listOf(1024))
        assertFalse(RuleIds.ALGO_RSA_WEAK in ruleIds(evaluator.evaluate(snap, relaxed)))
        // ...and selecting 2048 flags it again.
        val strict = WeaknessRules(weakRsaBits = listOf(1024, 2048))
        assertTrue(RuleIds.ALGO_RSA_WEAK in ruleIds(evaluator.evaluate(snap, strict)))
    }

    // ---- ECC curves ----

    @Test
    fun p256FlaggedAsWeakCurve() {
        val snap =
            snapshot(
                piv =
                    PivReport(
                        status = AppletStatus.OK,
                        certificates = listOf(PivCertEntry("9a", "auth", PublicKeyAlgo.ecdsa("P-256"))),
                    ),
            )
        assertTrue(RuleIds.ALGO_ECC_CURVE in ruleIds(evaluator.evaluate(snap, defaultRules)))
    }

    @Test
    fun curveMatchingIgnoresCaseAndAliases() {
        val snap =
            snapshot(
                piv =
                    PivReport(
                        status = AppletStatus.OK,
                        certificates = listOf(PivCertEntry("9a", "auth", PublicKeyAlgo.ecdsa("prime256v1"))),
                    ),
            )
        assertTrue(RuleIds.ALGO_ECC_CURVE in ruleIds(evaluator.evaluate(snap, defaultRules)))
    }

    @Test
    fun ed25519AndP384AreClean() {
        val snap =
            snapshot(
                piv =
                    PivReport(
                        status = AppletStatus.OK,
                        certificates =
                            listOf(
                                PivCertEntry("9a", "auth", PublicKeyAlgo.edwards("ED25519")),
                                PivCertEntry("9c", "sig", PublicKeyAlgo.ecdsa("P-384")),
                            ),
                    ),
            )
        assertTrue(evaluator.evaluate(snap, defaultRules).isEmpty())
    }

    // ---- Post-quantum (ML-DSA) ----

    @Test
    fun mldsaKeysStaySilentUnlessCurveListedAsWeak() {
        val snap =
            snapshot(
                piv =
                    PivReport(
                        status = AppletStatus.OK,
                        certificates = listOf(PivCertEntry("9a", "auth", PublicKeyAlgo.mldsa("ML-DSA-65"))),
                    ),
            )
        assertTrue(evaluator.evaluate(snap, defaultRules).isEmpty())
        // The picker can list ML-DSA parameter sets as weak; the evaluator must honour it.
        val strict = WeaknessRules(weakCurves = listOf("ML-DSA-65"))
        assertTrue(RuleIds.ALGO_ECC_CURVE in ruleIds(evaluator.evaluate(snap, strict)))
    }

    // ---- OpenPGP slots ----

    @Test
    fun everyPgpSlotIsNamedInItsFinding() {
        PgpSlot.values().forEach { slot ->
            val snap =
                snapshot(
                    openPgp =
                        OpenPgpReport(
                            status = AppletStatus.OK,
                            keys = listOf(PgpKeyEntry(slot, PublicKeyAlgo.rsa(1024))),
                        ),
                )
            val finding =
                evaluator
                    .evaluate(snap, defaultRules)
                    .single { it.ruleId == RuleIds.ALGO_RSA_WEAK }
            assertTrue(finding.message.contains(slot.name.lowercase()), finding.message)
        }
    }

    // ---- PIN rules ----

    @Test
    fun missingOathPasswordFlagged() {
        val snap = snapshot(oath = OathReport(status = AppletStatus.OK, passwordSet = false))
        val finding =
            evaluator
                .evaluate(snap, defaultRules)
                .single { it.ruleId == RuleIds.PIN_MISSING }
        assertEquals(AppletType.OATH, finding.applet)
    }

    @Test
    fun missingFidoPinFlagged() {
        val snap =
            snapshot(
                fido =
                    FidoReport(
                        status = AppletStatus.OK,
                        supportsCtap2 = true,
                        clientPinConfigured = false,
                    ),
            )
        assertTrue(RuleIds.PIN_MISSING in ruleIds(evaluator.evaluate(snap, defaultRules)))
    }

    @Test
    fun confirmedDefaultPinsAreCritical() {
        val snap =
            snapshot(
                openPgp = OpenPgpReport(status = AppletStatus.OK, defaultPinConfirmed = true),
                piv = PivReport(status = AppletStatus.OK, defaultPinConfirmed = true),
            )
        val defaults =
            evaluator
                .evaluate(snap, defaultRules)
                .filter { it.ruleId == RuleIds.PIN_DEFAULT }
        assertEquals(2, defaults.size)
        assertTrue(defaults.all { it.severity == Severity.CRITICAL })
    }

    @Test
    fun pivMetadataDefaultsFlaggedWithoutProbing() {
        // Firmware 5.3+ reports default state directly - no 123456 guess needed.
        val snap =
            snapshot(
                piv =
                    PivReport(
                        status = AppletStatus.OK,
                        defaultPin = true,
                        defaultPuk = true,
                        defaultManagementKey = true,
                    ),
            )
        val defaults =
            evaluator
                .evaluate(snap, defaultRules)
                .filter { it.ruleId == RuleIds.PIN_DEFAULT }
        assertEquals(3, defaults.size)
        assertTrue(defaults.any { it.message.contains("PUK") })
        assertTrue(defaults.any { it.message.contains("management key") })
        assertTrue(defaults.all { it.severity == Severity.CRITICAL })
    }

    @Test
    fun pivNonDefaultMetadataStaysSilent() {
        val snap =
            snapshot(
                piv =
                    PivReport(
                        status = AppletStatus.OK,
                        defaultPin = false,
                        defaultPuk = false,
                        defaultManagementKey = false,
                    ),
            )
        assertTrue(evaluator.evaluate(snap, defaultRules).isEmpty())
    }

    @Test
    fun unknownPinStateProducesNoPinFindings() {
        val snap =
            snapshot(
                oath = OathReport(status = AppletStatus.LOCKED, passwordSet = null),
                piv = PivReport(status = AppletStatus.LOCKED),
            )
        assertTrue(evaluator.evaluate(snap, defaultRules).isEmpty())
    }

    @Test
    fun pinRulesCanBeDisabled() {
        val snap = snapshot(oath = OathReport(status = AppletStatus.OK, passwordSet = false))
        val rules = WeaknessRules(flagMissingPin = false)
        assertTrue(evaluator.evaluate(snap, rules).isEmpty())
    }

    // ---- OATH algorithm ----

    @Test
    fun oathSha1CredentialsFlaggedWithLabels() {
        val snap =
            snapshot(
                oath =
                    OathReport(
                        status = AppletStatus.OK,
                        passwordSet = true,
                        credentials =
                            listOf(
                                OathCredential("github", OathCredentialType.TOTP, OathAlgorithm.SHA1),
                                OathCredential("aws", OathCredentialType.TOTP, OathAlgorithm.SHA256),
                                OathCredential("old-mail", OathCredentialType.HOTP, OathAlgorithm.SHA1),
                            ),
                    ),
            )
        val finding =
            evaluator
                .evaluate(snap, defaultRules)
                .single { it.ruleId == RuleIds.OATH_SHA1 }
        assertTrue("github" in finding.message && "old-mail" in finding.message)
        assertFalse("aws" in finding.message)
    }

    @Test
    fun oathSha512AndUnknownCredentialsStaySilent() {
        val snap =
            snapshot(
                oath =
                    OathReport(
                        status = AppletStatus.OK,
                        passwordSet = true,
                        credentials =
                            listOf(
                                OathCredential("strong", OathCredentialType.TOTP, OathAlgorithm.SHA512),
                                OathCredential("mystery", OathCredentialType.HOTP, OathAlgorithm.UNKNOWN),
                            ),
                    ),
            )
        assertTrue(evaluator.evaluate(snap, defaultRules).isEmpty())
    }

    @Test
    fun unknownAlgorithmKindProducesNoFindings() {
        val snap =
            snapshot(
                piv =
                    PivReport(
                        status = AppletStatus.OK,
                        certificates = listOf(PivCertEntry("9a", "auth", PublicKeyAlgo(KeyAlgorithmKind.UNKNOWN))),
                    ),
            )
        assertTrue(evaluator.evaluate(snap, defaultRules).isEmpty())
    }

    // ---- FIDO ----

    @Test
    fun u2fOnlyFlaggedWhenEnabled() {
        val snap =
            snapshot(
                fido =
                    FidoReport(
                        status = AppletStatus.OK,
                        versions = listOf("U2F_V2"),
                        supportsCtap2 = false,
                    ),
            )
        assertTrue(RuleIds.FIDO_U2F_ONLY in ruleIds(evaluator.evaluate(snap, defaultRules)))
        val off = WeaknessRules(flagFidoU2fOnly = false)
        assertFalse(RuleIds.FIDO_U2F_ONLY in ruleIds(evaluator.evaluate(snap, off)))
    }

    @Test
    fun advertisedWeakAlgorithmsNotFlagged() {
        // Advertised algorithms are capabilities for *new* passkeys, not stored
        // credentials - every FIDO2 key advertises P-256, so flagging them would
        // fire on every key. Only resident credentials produce findings.
        val snap =
            snapshot(
                fido =
                    FidoReport(
                        status = AppletStatus.OK,
                        supportsCtap2 = true,
                        clientPinConfigured = true,
                        passkeyAlgorithms = listOf(PublicKeyAlgo.rsa(2048), PublicKeyAlgo.ecdsa("P-256")),
                    ),
            )
        val passkeys =
            evaluator
                .evaluate(snap, defaultRules)
                .filter { it.ruleId == RuleIds.PASSKEY_ALGO }
        assertEquals(0, passkeys.size)
    }

    @Test
    fun ed25519FlaggedWhenListedAsWeak() {
        // The rules file can list any canonical name; a resident EdDSA passkey
        // must be flagged once "ED25519" appears in weakCurves.
        val rules = WeaknessRules(weakCurves = listOf("ED25519"))
        val snap =
            snapshot(
                fido =
                    FidoReport(
                        status = AppletStatus.OK,
                        supportsCtap2 = true,
                        residentCredentials =
                            listOf(
                                FidoResidentCredential("ed.example", "adam", PublicKeyAlgo.edwards("ED25519")),
                                FidoResidentCredential("ec.example", "eve", PublicKeyAlgo.ecdsa("P-384")),
                            ),
                    ),
            )
        val passkeys =
            evaluator
                .evaluate(snap, rules)
                .filter { it.ruleId == RuleIds.PASSKEY_ALGO }
        assertEquals(1, passkeys.size)
        assertTrue(passkeys[0].message.contains("ED25519"))
    }

    @Test
    fun residentCredentialWeakAlgorithmsFlagged() {
        val snap =
            snapshot(
                fido =
                    FidoReport(
                        status = AppletStatus.OK,
                        supportsCtap2 = true,
                        clientPinConfigured = true,
                        residentCredentials =
                            listOf(
                                FidoResidentCredential("example.com", "adam", PublicKeyAlgo.ecdsa("P-256")),
                                FidoResidentCredential("strong.example", "eve", PublicKeyAlgo.ecdsa("P-384")),
                                FidoResidentCredential("anon.example", null, null),
                            ),
                    ),
            )
        val passkeys =
            evaluator
                .evaluate(snap, defaultRules)
                .filter { it.ruleId == RuleIds.PASSKEY_ALGO }
        assertEquals(1, passkeys.size)
        assertTrue(passkeys[0].message.contains("example.com"))
    }

    // ---- availability & empties ----

    @Test
    fun unavailableAppletsProduceNothing() {
        val snap =
            snapshot(
                oath = OathReport(status = AppletStatus.UNAVAILABLE),
                piv = PivReport(status = AppletStatus.UNAVAILABLE, defaultPinConfirmed = true),
                fido = FidoReport(status = AppletStatus.UNAVAILABLE, supportsCtap2 = false),
            )
        assertTrue(evaluator.evaluate(snap, defaultRules).isEmpty())
    }

    @Test
    fun emptyAppletsOnlyFlaggedWhenRequested() {
        val snap = snapshot(oath = OathReport(status = AppletStatus.OK, passwordSet = true))
        assertTrue(evaluator.evaluate(snap, defaultRules).isEmpty())
        val withEmpties = evaluator.evaluate(snap, WeaknessRules(flagEmptyApplets = true))
        assertEquals(listOf(RuleIds.APPLET_EMPTY), withEmpties.map { it.ruleId })
    }
}
