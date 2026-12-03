// Configurable policy describing what counts as a "weak" configuration on a key.
package dev.adamve.ynfo.domain

import kotlinx.serialization.Serializable

/**
 * User-configurable weakness policy. Serialized to/from TOML by the app layer;
 * defaults flag RSA-1024/2048 and P-256-class ECC.
 */
@Serializable
data class WeaknessRules(
    /** Flag applets that have no PIN/password protecting them. */
    val flagMissingPin: Boolean = true,
    /**
     * Flag applets whose PIN/password is still the factory default. On PIV
     * firmware 5.3+ the key reports PIN/PUK/management-key default state via
     * metadata (nothing consumed); [probeDefaultPin] remains the fallback for
     * older keys.
     */
    val flagDefaultPin: Boolean = true,
    /**
     * Actively try factory-default PINs while reading so [PivReport.defaultPinConfirmed]
     * / [OpenPgpReport.defaultPinConfirmed] can be filled in. Costs PIN retry counters
     * when the default is wrong, so it is opt-in.
     */
    val probeDefaultPin: Boolean = false,
    /**
     * RSA moduli (in bits) considered weak - exact sizes, toggled like [weakCurves];
     * see [RsaCatalog] for the offered set. Unusual sizes are only flagged when listed.
     */
    val weakRsaBits: List<Int> = listOf(1024, 2048),
    /** Canonical curve/scheme names considered weak (case-insensitive); see [AlgoCatalog]. */
    val weakCurves: List<String> = listOf("P-256", "PRIME256V1", "SECP256R1", "NISTP256", "SECP256K1"),
    /** Flag TOTP/HOTP credentials using HMAC-SHA1. */
    val flagOathSha1: Boolean = true,
    /** Flag FIDO authenticators that only speak U2F (no CTAP2). */
    val flagFidoU2fOnly: Boolean = true,
    /** Flag resident passkeys stored under weak algorithms (uses weakRsaBits/weakCurves). */
    val flagPasskeyWeakAlgo: Boolean = true,
    /** Flag enabled-but-empty applets as informational findings. */
    val flagEmptyApplets: Boolean = false,
) {
    fun isCurveWeak(curve: String?): Boolean = curve != null && weakCurves.any { it.equals(curve, ignoreCase = true) }

    fun isAlgoWeak(algo: PublicKeyAlgo): Boolean =
        when (algo.kind) {
            KeyAlgorithmKind.RSA -> algo.bits != null && algo.bits in weakRsaBits
            KeyAlgorithmKind.ECDSA, KeyAlgorithmKind.EDDSA, KeyAlgorithmKind.MLDSA -> isCurveWeak(algo.curve)
            else -> false
        }
}
