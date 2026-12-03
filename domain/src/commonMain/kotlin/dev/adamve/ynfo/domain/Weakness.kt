// Evaluates a [KeySnapshot] against user-configurable [WeaknessRules].
package dev.adamve.ynfo.domain

import kotlinx.serialization.Serializable

enum class Severity {
    INFO,
    WARNING,
    CRITICAL,
}

/** A single weakness (or informational note) produced by the evaluator. */
@Serializable
data class Finding(
    val ruleId: String,
    val severity: Severity,
    /** Applet this finding relates to; null for key-wide findings. */
    val applet: AppletType? = null,
    val message: String,
)

object RuleIds {
    const val PIN_MISSING = "pin_missing"
    const val PIN_DEFAULT = "pin_default"
    const val ALGO_RSA_WEAK = "algo_rsa_weak"
    const val ALGO_ECC_CURVE = "algo_ecc_curve"
    const val OATH_SHA1 = "oath_sha1"
    const val FIDO_U2F_ONLY = "fido_u2f_only"
    const val PASSKEY_ALGO = "passkey_algo"
    const val APPLET_EMPTY = "applet_empty"
}

class WeaknessEvaluator {
    fun evaluate(
        snapshot: KeySnapshot,
        rules: WeaknessRules,
    ): List<Finding> {
        val findings = mutableListOf<Finding>()
        snapshot.oath?.let { evaluateOath(it, rules, findings) }
        snapshot.openPgp?.let { evaluateOpenPgp(it, rules, findings) }
        snapshot.piv?.let { evaluatePiv(it, rules, findings) }
        snapshot.fido?.let { evaluateFido(it, rules, findings) }
        return findings
    }

    private fun evaluateOath(
        oath: OathReport,
        rules: WeaknessRules,
        out: MutableList<Finding>,
    ) {
        if (oath.status == AppletStatus.UNAVAILABLE) return
        if (rules.flagMissingPin && oath.passwordSet == false) {
            out +=
                Finding(
                    RuleIds.PIN_MISSING,
                    Severity.WARNING,
                    AppletType.OATH,
                    "OATH applet has no access password - anyone with the key can list and use credentials",
                )
        }
        if (rules.flagOathSha1) {
            val sha1 = oath.credentials.filter { it.algorithm == OathAlgorithm.SHA1 }
            if (sha1.isNotEmpty()) {
                out +=
                    Finding(
                        RuleIds.OATH_SHA1,
                        Severity.WARNING,
                        AppletType.OATH,
                        "${sha1.size} OATH credential(s) use HMAC-SHA1: " +
                            sha1.joinToString(", ") { it.label },
                    )
            }
        }
        if (rules.flagEmptyApplets && oath.status == AppletStatus.OK && oath.credentials.isEmpty()) {
            out +=
                Finding(RuleIds.APPLET_EMPTY, Severity.INFO, AppletType.OATH, "OATH applet enabled but has no accounts")
        }
    }

    private fun evaluateOpenPgp(
        pgp: OpenPgpReport,
        rules: WeaknessRules,
        out: MutableList<Finding>,
    ) {
        if (pgp.status == AppletStatus.UNAVAILABLE) return
        if (rules.flagDefaultPin && pgp.defaultPinConfirmed == true) {
            out +=
                Finding(
                    RuleIds.PIN_DEFAULT,
                    Severity.CRITICAL,
                    AppletType.OPENPGP,
                    "OpenPGP PIN is still the factory default (123456)",
                )
        }
        pgp.keys.forEach { entry ->
            addAlgoFindings(
                entry.algorithm,
                rules,
                AppletType.OPENPGP,
                "OpenPGP ${entry.slot.name.lowercase()} key",
                out,
            )
        }
        if (rules.flagEmptyApplets && pgp.status == AppletStatus.OK && pgp.keys.none { it.algorithm != null }) {
            out +=
                Finding(
                    RuleIds.APPLET_EMPTY,
                    Severity.INFO,
                    AppletType.OPENPGP,
                    "OpenPGP applet enabled but no keys generated",
                )
        }
    }

    private fun evaluatePiv(
        piv: PivReport,
        rules: WeaknessRules,
        out: MutableList<Finding>,
    ) {
        if (piv.status == AppletStatus.UNAVAILABLE) return
        if (rules.flagDefaultPin) {
            // Metadata (firmware 5.3+) is authoritative; the probe-confirmed
            // flag only exists on older keys where we had to guess 123456.
            if ((piv.defaultPin ?: piv.defaultPinConfirmed) == true) {
                out +=
                    Finding(
                        RuleIds.PIN_DEFAULT,
                        Severity.CRITICAL,
                        AppletType.PIV,
                        "PIV PIN is still the factory default (123456)",
                    )
            }
            if (piv.defaultPuk == true) {
                out +=
                    Finding(
                        RuleIds.PIN_DEFAULT,
                        Severity.CRITICAL,
                        AppletType.PIV,
                        "PIV PUK is still the factory default",
                    )
            }
            if (piv.defaultManagementKey == true) {
                out +=
                    Finding(
                        RuleIds.PIN_DEFAULT,
                        Severity.CRITICAL,
                        AppletType.PIV,
                        "PIV management key is still the factory default",
                    )
            }
        }
        piv.certificates.forEach { cert ->
            addAlgoFindings(cert.algorithm, rules, AppletType.PIV, "PIV slot ${cert.slotAlias} (${cert.slotName})", out)
        }
        if (rules.flagEmptyApplets && piv.status == AppletStatus.OK && piv.certificates.isEmpty()) {
            out +=
                Finding(
                    RuleIds.APPLET_EMPTY,
                    Severity.INFO,
                    AppletType.PIV,
                    "PIV applet enabled but no certificates stored",
                )
        }
    }

    private fun evaluateFido(
        fido: FidoReport,
        rules: WeaknessRules,
        out: MutableList<Finding>,
    ) {
        if (fido.status == AppletStatus.UNAVAILABLE) return
        if (rules.flagMissingPin && fido.clientPinConfigured == false) {
            out +=
                Finding(
                    RuleIds.PIN_MISSING,
                    Severity.WARNING,
                    AppletType.FIDO,
                    "FIDO applet has no PIN configured",
                )
        }
        if (rules.flagFidoU2fOnly && fido.supportsCtap2 == false) {
            out +=
                Finding(
                    RuleIds.FIDO_U2F_ONLY,
                    Severity.WARNING,
                    AppletType.FIDO,
                    "FIDO authenticator only supports U2F (no CTAP2 / passkeys)",
                )
        }
        if (rules.flagPasskeyWeakAlgo) {
            // Only credentials actually stored on the key count. The algorithms
            // a key advertises via getInfo are capabilities for *new* passkeys,
            // and every FIDO2 key advertises P-256 - flagging those fired on
            // every key regardless of what it holds. Non-resident passkeys live
            // on relying-party servers; the key cannot speak about them at all.
            fido.residentCredentials.forEach { cred ->
                val algo = cred.algorithm
                if (algo != null && rules.isAlgoWeak(algo)) {
                    val who = cred.rpId ?: cred.userName ?: "unknown relying party"
                    out +=
                        Finding(
                            RuleIds.PASSKEY_ALGO,
                            Severity.WARNING,
                            AppletType.FIDO,
                            "Resident passkey for $who uses weak algorithm ${describeAlgo(algo)}",
                        )
                }
            }
        }
        if (rules.flagEmptyApplets && fido.status == AppletStatus.OK && fido.residentCredentialCount == 0) {
            out +=
                Finding(
                    RuleIds.APPLET_EMPTY,
                    Severity.INFO,
                    AppletType.FIDO,
                    "FIDO applet enabled but no resident credentials",
                )
        }
    }

    private fun addAlgoFindings(
        algo: PublicKeyAlgo?,
        rules: WeaknessRules,
        applet: AppletType,
        where: String,
        out: MutableList<Finding>,
    ) {
        algo ?: return
        when {
            algo.kind == KeyAlgorithmKind.RSA && rules.isAlgoWeak(algo) -> {
                val bits = algo.bits ?: 0
                val severity = if (bits <= 1024) Severity.CRITICAL else Severity.WARNING
                out +=
                    Finding(
                        RuleIds.ALGO_RSA_WEAK,
                        severity,
                        applet,
                        "$where uses RSA $bits",
                    )
            }

            rules.isCurveWeak(algo.curve) -> {
                out +=
                    Finding(
                        RuleIds.ALGO_ECC_CURVE,
                        Severity.WARNING,
                        applet,
                        "$where uses ECC curve ${algo.curve}",
                    )
            }
        }
    }

    private fun describeAlgo(algo: PublicKeyAlgo): String =
        when (algo.kind) {
            KeyAlgorithmKind.RSA -> "RSA ${algo.bits}"
            KeyAlgorithmKind.ECDSA, KeyAlgorithmKind.EDDSA, KeyAlgorithmKind.MLDSA -> algo.curve ?: algo.kind.name
            else -> algo.kind.name
        }
}
