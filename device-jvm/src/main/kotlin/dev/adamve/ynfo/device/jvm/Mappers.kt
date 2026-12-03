// Pure mapping helpers: yubikit / JDK crypto structures -> domain model.
package dev.adamve.ynfo.device.jvm

import com.yubico.yubikit.core.util.Tlvs
import com.yubico.yubikit.fido.webauthn.PublicKeyCredentialParameters
import com.yubico.yubikit.management.DeviceInfo
import com.yubico.yubikit.support.DeviceUtil
import dev.adamve.ynfo.domain.OathAlgorithm
import dev.adamve.ynfo.domain.OathCredentialType
import dev.adamve.ynfo.domain.PublicKeyAlgo
import java.security.AlgorithmParameters
import java.security.PublicKey
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.interfaces.EdECPublicKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.ECGenParameterSpec
import javax.security.auth.x500.X500Principal

/** Entry decoded from a raw OATH LIST response (INS 0xA1). */
data class OathListEntry(
    val name: String,
    val type: OathCredentialType,
    val algorithm: OathAlgorithm,
)

/**
 * Parse the credential list returned by the OATH applet.
 *
 * Each entry is a TLV with tag 0x71 (HOTP) or 0x72 (TOTP); the first value
 * byte packs the type in the upper nibble and the hash algorithm in the lower
 * nibble, followed by the UTF-8 credential name ("issuer:name").
 */
fun parseOathList(response: ByteArray): List<OathListEntry> {
    val entries = mutableListOf<OathListEntry>()
    for (tlv in Tlvs.decodeList(response)) {
        val value = tlv.value
        if ((tlv.tag == 0x71 || tlv.tag == 0x72) && value.isNotEmpty()) {
            val flags = value[0].toInt()
            val type =
                when (flags and 0xF0) {
                    0x10 -> OathCredentialType.HOTP
                    0x20 -> OathCredentialType.TOTP
                    else -> OathCredentialType.TOTP
                }
            val algorithm =
                when (flags and 0x0F) {
                    0x01 -> OathAlgorithm.SHA1
                    0x02 -> OathAlgorithm.SHA256
                    0x03 -> OathAlgorithm.SHA512
                    else -> OathAlgorithm.UNKNOWN
                }
            val name = String(value, 1, value.size - 1, Charsets.UTF_8)
            entries += OathListEntry(name, type, algorithm)
        }
    }
    return entries
}

/** Normalize JDK/JCA curve names (aliases or dotted OIDs) to canonical names used by WeaknessRules. */
fun canonicalCurveName(jcaName: String?): String? {
    val raw = jcaName ?: return null
    when (raw) {
        "1.2.840.10045.3.1.7" -> return "P-256"
        "1.3.132.0.34" -> return "P-384"
        "1.3.132.0.35" -> return "P-521"
        "1.3.132.0.10" -> return "SECP256K1"
        "1.3.101.112" -> return "ED25519"
        "1.3.101.110" -> return "X25519"
    }
    val n = raw.lowercase().replace("-", "")
    return when (n) {
        "secp256r1", "prime256v1", "p256", "nistp256" -> "P-256"
        "secp384r1", "p384", "nistp384" -> "P-384"
        "secp521r1", "p521", "nistp521" -> "P-521"
        "secp256k1" -> "SECP256K1"
        "ed25519", "eddsa" -> "ED25519"
        "x25519", "xdh" -> "X25519"
        "brainpoolp256r1" -> "BRAINPOOLP256R1"
        "brainpoolp384r1" -> "BRAINPOOLP384R1"
        "brainpoolp512r1" -> "BRAINPOOLP512R1"
        else -> jcaName.uppercase()
    }
}

/** Map a certificate's public key to our normalized algorithm description. */
fun publicKeyToAlgo(key: PublicKey?): PublicKeyAlgo? {
    key ?: return null
    return when (key) {
        is RSAPublicKey -> {
            PublicKeyAlgo.rsa(key.modulus.bitLength())
        }

        is EdECPublicKey -> {
            PublicKeyAlgo.edwards("ED25519")
        }

        is ECPublicKey -> {
            val named =
                runCatching {
                    val params = AlgorithmParameters.getInstance("EC")
                    params.init(key.params)
                    params.getParameterSpec(ECGenParameterSpec::class.java).name
                }.getOrNull()
            val curve =
                canonicalCurveName(named)
                    ?: when (key.params.order.bitLength()) {
                        // unnamed curve: fall back to field size hint only when unambiguous
                        521 -> "P-521"

                        384 -> "P-384"

                        else -> null
                    }
            PublicKeyAlgo.ecdsa(curve ?: "UNKNOWN", bits = key.params.order.bitLength())
        }

        else -> {
            pqcAlgoFromKey(key)
                ?: PublicKeyAlgo(kind = dev.adamve.ynfo.domain.KeyAlgorithmKind.UNKNOWN, bits = null, curve = null)
        }
    }
}

/** ML-DSA parameter sets by explicit algorithm name and by X.509-encoded size. */
private val MLDSA_BY_NAME =
    mapOf(
        "MLDSA44" to "ML-DSA-44",
        "MLDSA65" to "ML-DSA-65",
        "MLDSA87" to "ML-DSA-87",
    )

private val MLDSA_BY_SIZE =
    mapOf(
        1334 to "ML-DSA-44",
        1974 to "ML-DSA-65",
        2614 to "ML-DSA-87",
    )

/**
 * Recognize post-quantum public keys (currently ML-DSA, FIPS 204).
 *
 * JDKs spell the algorithm either explicitly ("ML-DSA-65") or generically
 * ("ML-DSA"), in which case the parameter set is only recoverable from the
 * X.509-encoded size: FIPS 204 fixes the raw public keys at 1312/1952/2592
 * bytes and the SubjectPublicKeyInfo wrapper adds a constant 22. Null for
 * anything not recognized, so callers keep their fallback.
 */
fun pqcAlgoFromKey(key: PublicKey): PublicKeyAlgo? {
    val alg = key.algorithm?.uppercase()?.replace("-", "") ?: return null
    if (alg !in MLDSA_BY_NAME && alg != "MLDSA") return null
    val name = MLDSA_BY_NAME[alg] ?: MLDSA_BY_SIZE[key.encoded?.size] ?: "ML-DSA"
    return PublicKeyAlgo.mldsa(name)
}

/** ML-DSA signature algorithm OIDs (id-ml-dsa-44/65/87), FIPS 204 / IANA. */
fun mldsaCurveForOid(oid: String?): String? =
    when (oid) {
        "2.16.840.1.101.3.4.3.17" -> "ML-DSA-44"
        "2.16.840.1.101.3.4.3.18" -> "ML-DSA-65"
        "2.16.840.1.101.3.4.3.19" -> "ML-DSA-87"
        else -> null
    }

/**
 * Map a stored PIV certificate to its algorithm.
 *
 * The signature OID is checked first: it is plain DER data, so post-quantum
 * certificates are named correctly even on runtimes whose key factory cannot
 * decode them (those throw from [X509Certificate.getPublicKey], which is why
 * the key is fetched lazily). The public key class is the fallback for
 * everything else.
 */
fun certAlgo(
    sigAlgOid: String?,
    publicKey: () -> PublicKey?,
): PublicKeyAlgo? =
    mldsaCurveForOid(sigAlgOid)?.let { PublicKeyAlgo.mldsa(it) }
        ?: runCatching { publicKeyToAlgo(publicKey()) }.getOrNull()

/** Extract the CN attribute from an X.500 principal, if present. */
fun commonName(principal: X500Principal?): String? =
    principal
        ?.name
        ?.split(',')
        ?.firstOrNull { it.trim().startsWith("CN=", ignoreCase = true) }
        ?.substringAfter('=')
        ?.trim()
        ?.removeSurrounding("\"")

/**
 * Map a COSE algorithm identifier (as advertised by CTAP2 getInfo) to a
 * normalized key description. RSA variants carry no modulus size here since
 * getInfo only advertises support, not stored key sizes. Unknown ids -> null.
 */
fun coseAlgToPublicKeyAlgo(algId: Int): PublicKeyAlgo? =
    when (algId) {
        -257, -256, -37, -38, -39 -> PublicKeyAlgo(kind = dev.adamve.ynfo.domain.KeyAlgorithmKind.RSA)

        -7 -> PublicKeyAlgo.ecdsa("P-256")

        -35 -> PublicKeyAlgo.ecdsa("P-384")

        -36 -> PublicKeyAlgo.ecdsa("P-521")

        -8 -> PublicKeyAlgo.edwards("ED25519")

        // ML-DSA parameter sets, RFC 9964 (FIPS 204 post-quantum signatures).
        -48 -> PublicKeyAlgo.mldsa("ML-DSA-44")

        -49 -> PublicKeyAlgo.mldsa("ML-DSA-65")

        -50 -> PublicKeyAlgo.mldsa("ML-DSA-87")

        else -> null
    }

/**
 * Maps the algorithms array of a CTAP2 getInfo response.
 *
 * yubikit 3.3.0 decodes the entries as raw CBOR maps: InfoData.fromData casts the
 * list to List&lt;PublicKeyCredentialParameters&gt; without converting elements, so
 * reading `.alg` off the declared type throws ClassCastException - which silently
 * emptied the advertised passkey algorithms. Accept both the raw-map shape and
 * properly typed entries (in case the library gets fixed); unknown ids are dropped.
 */
fun advertisedAlgorithms(entries: List<*>?): List<PublicKeyAlgo> =
    entries.orEmpty().mapNotNull { entry ->
        val algId =
            when (entry) {
                is PublicKeyCredentialParameters -> entry.alg
                is Map<*, *> -> (entry["alg"] as? Number)?.toInt()
                else -> null
            }
        algId?.let { coseAlgToPublicKeyAlgo(it) }
    }

/**
 * Product name for display: the name reported by the key itself when its firmware
 * provides one, otherwise derived from version/form-factor/capabilities (same
 * [DeviceUtil.getName] semantics the device selector labels use). Null when there
 * is no info at all, so callers keep their "unknown" rendering.
 */
fun displayName(info: DeviceInfo?): String? =
    info
        ?.let { runCatching { DeviceUtil.getName(it, null) }.getOrNull() }
        ?.takeIf { it.isNotBlank() }

/** OpenPGP key reference order as they appear inside the algorithms DO 7F49. */
enum class PgpKeyRefIndex { SIG, DEC, AUT, ATT }

/**
 * Parse the OpenPGP "algorithm attributes" data object (7F49).
 *
 * Layout: nested TLV with one child per key slot (tags 0x91..0x94); each value
 * is [algorithmId] followed by RSA lengths (nLen/eLen/importFormat) or an EC
 * curve OID (+ import format). Algorithm ids: 0x01 RSA, 0x12 ECDH, 0x13 DSA,
 * 0x16 ECDSA, 0x17 EdDSA (parsed leniently).
 */
fun parseOpenPgpAlgorithms(dof: ByteArray): Map<PgpKeyRefIndex, PublicKeyAlgo> {
    val result = mutableMapOf<PgpKeyRefIndex, PublicKeyAlgo>()
    val indices = PgpKeyRefIndex.entries.toList()
    var i = 0
    for (tlv in Tlvs.decodeList(dof)) {
        val value = tlv.value
        if (value.isEmpty() || i >= indices.size) {
            i++
            continue
        }
        val algoId = value[0].toInt() and 0xFF
        val algo =
            when (algoId) {
                0x01 -> {
                    if (value.size >= 3) {
                        // OpenPGP card spec stores the modulus length in bits
                        val nLen = ((value[1].toInt() and 0xFF) shl 8) or (value[2].toInt() and 0xFF)
                        PublicKeyAlgo.rsa(nLen)
                    } else {
                        PublicKeyAlgo(kind = dev.adamve.ynfo.domain.KeyAlgorithmKind.RSA)
                    }
                }

                0x12, 0x13, 0x16, 0x17 -> {
                    // remaining bytes before import format are a DER OID
                    val oidHex = extractOidHex(value, from = 1)
                    val curve = oidToCanonicalCurve(oidHex)
                    val kind =
                        when (algoId) {
                            0x12 -> dev.adamve.ynfo.domain.KeyAlgorithmKind.ECDSA

                            // ECDH reported as EC family
                            0x13 -> dev.adamve.ynfo.domain.KeyAlgorithmKind.DSA

                            0x17 -> dev.adamve.ynfo.domain.KeyAlgorithmKind.EDDSA

                            else -> dev.adamve.ynfo.domain.KeyAlgorithmKind.ECDSA
                        }
                    PublicKeyAlgo(kind = kind, curve = curve ?: "UNKNOWN")
                }

                else -> {
                    null
                }
            }
        algo?.let { result[indices[i]] = it }
        i++
    }
    return result
}

/** Extract a DER OBJECT IDENTIFIER body (without tag/len) as lowercase hex, if present. */
private fun extractOidHex(
    bytes: ByteArray,
    from: Int,
): String? {
    if (from >= bytes.size) return null
    return if (bytes[from].toInt() and 0xFF == 0x06 && from + 1 < bytes.size) {
        val len = bytes[from + 1].toInt() and 0xFF
        if (from + 2 + len <= bytes.size) bytes.copyOfRange(from + 2, from + 2 + len).toHexStringLower() else null
    } else {
        null
    }
}

/** Map known elliptic-curve OIDs (body hex) to canonical names. */
fun oidToCanonicalCurve(bodyHex: String?): String? =
    when (bodyHex) {
        "2a8648ce3d030107" -> "P-256"

        // prime256v1 / secp256r1
        "2b81040022" -> "P-384"

        // secp384r1
        "2b81040023" -> "P-521"

        // secp521r1
        "2b8104000a" -> "SECP256K1"

        "2b6570" -> "ED25519"

        // edwards25519
        "2b656e" -> "X25519"

        "2b2403020301020111" -> "BRAINPOOLP256R1"

        "2b2403020301020119" -> "BRAINPOOLP384R1"

        "2b240302030102011a" -> "BRAINPOOLP512R1"

        else -> null
    }

fun ByteArray.toHexStringLower(): String = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
