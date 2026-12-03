// Domain model for inspection results. All types are serializable so
// platform adapters (JVM sessions, iOS Swift bridge) can hand snapshots across
// boundaries as plain data or JSON.
package dev.adamve.ynfo.domain

import kotlinx.serialization.Serializable

/** Logical applets inspected on a security key. */
@Serializable
enum class AppletType {
    OATH,
    OTP,
    OPENPGP,
    PIV,
    FIDO,
}

@Serializable
enum class TransportType {
    USB,
    NFC,
}

/**
 * Result state of inspecting one applet.
 *
 * - [OK]: readable without further authentication.
 * - [LOCKED]: applet exists but needs a PIN/password to reveal details.
 * - [UNAVAILABLE]: applet disabled or not present on this key/transport.
 * - [ERROR]: communication failed or the applet responded unexpectedly.
 */
@Serializable
enum class AppletStatus {
    OK,
    LOCKED,
    UNAVAILABLE,
    ERROR,
}

/** Identity block read from the Management applet (or best effort fallback). */
@Serializable
data class KeyIdentity(
    /** Product name */
    val name: String? = null,
    val serialNumber: Int? = null,
    val firmwareVersion: String? = null,
    val formFactor: String? = null,
    val transport: TransportType,
    val configLocked: Boolean? = null,
    val isFips: Boolean? = null,
    val isSky: Boolean? = null,
    val partNumber: String? = null,
    val usbEnabledCapabilities: List<String> = emptyList(),
    val nfcEnabledCapabilities: List<String> = emptyList(),
)

/** Family of an asymmetric key algorithm. */
@Serializable
enum class KeyAlgorithmKind {
    RSA,
    ECDSA,
    EDDSA,
    DSA,

    /** Post-quantum lattice signatures (FIPS 204), e.g. on beta PQC keys. */
    MLDSA,
    UNKNOWN,
}

/**
 * Normalized description of an asymmetric key found on the device.
 *
 * [curve] should be set to a canonical name: "P-256", "P-384", "P-521",
 * "ED25519", "X25519", "CURVE25519", "SECP256K1", "BRAINPOOLP256R1", ...
 */
@Serializable
data class PublicKeyAlgo(
    val kind: KeyAlgorithmKind,
    val bits: Int? = null,
    val curve: String? = null,
) {
    companion object {
        fun rsa(bits: Int) = PublicKeyAlgo(KeyAlgorithmKind.RSA, bits = bits)

        fun ecdsa(
            curve: String,
            bits: Int? = null,
        ) = PublicKeyAlgo(KeyAlgorithmKind.ECDSA, bits = bits, curve = curve)

        fun edwards(curve: String) = PublicKeyAlgo(KeyAlgorithmKind.EDDSA, bits = 256, curve = curve)

        fun mldsa(curve: String) = PublicKeyAlgo(KeyAlgorithmKind.MLDSA, curve = curve)
    }
}

// ---------------------------------------------------------------------------
// OATH
// ---------------------------------------------------------------------------

@Serializable
enum class OathCredentialType {
    TOTP,
    HOTP,
}

@Serializable
enum class OathAlgorithm {
    SHA1,
    SHA256,
    SHA512,
    UNKNOWN,
}

@Serializable
data class OathCredential(
    val label: String,
    val type: OathCredentialType,
    val algorithm: OathAlgorithm,
    val digits: Int? = null,
    val periodSeconds: Int? = null,
)

@Serializable
data class OathReport(
    val status: AppletStatus,
    /** True when the OATH applet has an access password configured. */
    val passwordSet: Boolean? = null,
    val credentials: List<OathCredential> = emptyList(),
    /** Failure detail when [status] is ERROR. */
    val note: String? = null,
)

// ---------------------------------------------------------------------------
// OTP
// ---------------------------------------------------------------------------

@Serializable
data class OtpReport(
    val status: AppletStatus,
    /** Serial read over the OTP interface (requires challenge-response access). */
    val serialOverOtp: Int? = null,
    /** True when the OTP configuration could be read with the default transport key. */
    val configReadableWithDefaultKey: Boolean? = null,
    val note: String? = null,
)

// ---------------------------------------------------------------------------
// OpenPGP
// ---------------------------------------------------------------------------

@Serializable
enum class PgpSlot {
    SIGNATURE,
    RECIPIENT,
    AUTHENTICATION,
    CARD_READER,
}

@Serializable
data class PgpKeyEntry(
    val slot: PgpSlot,
    val algorithm: PublicKeyAlgo? = null,
    val fingerprintHex: String? = null,
)

@Serializable
data class OpenPgpReport(
    val status: AppletStatus,
    val appletVersion: String? = null,
    val pinAttemptsRemaining: Int? = null,
    /** True when a supplied PIN authenticated successfully during this read. */
    val pinVerified: Boolean? = null,
    /** Set when the current PIN was verified to equal the factory default. */
    val defaultPinConfirmed: Boolean? = null,
    val keys: List<PgpKeyEntry> = emptyList(),
    val note: String? = null,
)

// ---------------------------------------------------------------------------
// PIV
// ---------------------------------------------------------------------------

/** One certificate stored in a PIV slot, decoded just far enough to report it. */
@Serializable
data class PivCertEntry(
    /** Raw slot identifier, e.g. "9a", "9c", "82". */
    val slotAlias: String,
    /** Human friendly slot name, e.g. "PIV Authentication". */
    val slotName: String,
    val algorithm: PublicKeyAlgo? = null,
    val subjectCommonName: String? = null,
)

@Serializable
data class PivReport(
    val status: AppletStatus,
    val serialNumber: Int? = null,
    /** True when the supplied PIN authenticated successfully during this read. */
    val pinVerified: Boolean? = null,
    val pinAttemptsRemaining: Int? = null,
    /** Set when [WeaknessRules.probeDefaultPin] guessed 123456 successfully (pre-5.3 firmware). */
    val defaultPinConfirmed: Boolean? = null,
    /**
     * Factory-default state reported by the key itself via PIV metadata
     * (firmware 5.3+): no verification attempt needed, nothing consumed.
     * Null when the firmware does not support the metadata feature.
     */
    val defaultPin: Boolean? = null,
    val defaultPuk: Boolean? = null,
    val defaultManagementKey: Boolean? = null,
    val certificates: List<PivCertEntry> = emptyList(),
    val note: String? = null,
)

// ---------------------------------------------------------------------------
// FIDO
// ---------------------------------------------------------------------------

/** One resident ("discoverable") credential, e.g. a passkey stored on the key. */
@Serializable
data class FidoResidentCredential(
    val rpId: String?,
    val userName: String?,
    val algorithm: PublicKeyAlgo? = null,
)

@Serializable
data class FidoReport(
    val status: AppletStatus,
    /** CTAP versions advertised by the key, e.g. "U2F_V2", "FIDO_2_0". */
    val versions: List<String> = emptyList(),
    val supportsCtap2: Boolean? = null,
    val clientPinConfigured: Boolean? = null,
    val userVerificationConfigured: Boolean? = null,
    val supportsResidentKeys: Boolean? = null,
    val pinAttemptsRemaining: Int? = null,
    /** Number of resident credentials; only available after PIN/UV auth. */
    val residentCredentialCount: Int? = null,
    /** Algorithms advertised for discovered-resident credentials (passkeys). */
    val passkeyAlgorithms: List<PublicKeyAlgo> = emptyList(),
    /** Resident credentials enumerated with the FIDO PIN. */
    val residentCredentials: List<FidoResidentCredential> = emptyList(),
    val note: String? = null,
)

// ---------------------------------------------------------------------------
// Snapshot
// ---------------------------------------------------------------------------

/** Everything the app knows about one connected security key after an inspection pass. */
@Serializable
data class KeySnapshot(
    val deviceId: String,
    val identity: KeyIdentity? = null,
    val oath: OathReport? = null,
    val otp: OtpReport? = null,
    val openPgp: OpenPgpReport? = null,
    val piv: PivReport? = null,
    val fido: FidoReport? = null,
    val readTimestampMs: Long = 0L,
)
