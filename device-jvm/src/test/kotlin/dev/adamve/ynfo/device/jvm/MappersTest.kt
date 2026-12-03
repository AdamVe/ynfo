package dev.adamve.ynfo.device.jvm

import com.yubico.yubikit.fido.webauthn.PublicKeyCredentialParameters
import java.security.KeyPairGenerator
import java.security.NoSuchAlgorithmException
import java.security.PublicKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.security.spec.RSAKeyGenParameterSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MappersTest {
    // ---- OATH LIST parsing ----

    private fun tlv(
        tag: Int,
        value: ByteArray,
    ): ByteArray = byteArrayOf(tag.toByte(), value.size.toByte()) + value

    @Test
    fun parsesTotpSha1AndHotpSha256Entries() {
        val response =
            tlv(0x72, byteArrayOf(0x21) + "github:octocat".toByteArray()) +
                tlv(0x71, byteArrayOf(0x12) + "legacy-account".toByteArray())
        val entries = parseOathList(response)
        assertEquals(2, entries.size)
        assertEquals("github:octocat", entries[0].name)
        assertEquals(dev.adamve.ynfo.domain.OathCredentialType.TOTP, entries[0].type)
        assertEquals(dev.adamve.ynfo.domain.OathAlgorithm.SHA1, entries[0].algorithm)
        assertEquals(dev.adamve.ynfo.domain.OathCredentialType.HOTP, entries[1].type)
        assertEquals(dev.adamve.ynfo.domain.OathAlgorithm.SHA256, entries[1].algorithm)
    }

    @Test
    fun ignoresUnknownTags() {
        val response = tlv(0x78, byteArrayOf(0x01)) + tlv(0x72, byteArrayOf(0x23) + "x".toByteArray())
        val entries = parseOathList(response)
        assertEquals(1, entries.size)
        assertEquals(dev.adamve.ynfo.domain.OathAlgorithm.SHA512, entries[0].algorithm)
    }

    // ---- curve normalization ----

    @Test
    fun normalizesJcaCurveNames() {
        assertEquals("P-256", canonicalCurveName("secp256r1"))
        assertEquals("P-256", canonicalCurveName("prime256v1"))
        assertEquals("P-256", canonicalCurveName("P-256"))
        assertEquals("P-384", canonicalCurveName("secp384r1"))
        assertEquals("P-521", canonicalCurveName("secp521r1"))
        assertEquals("SECP256K1", canonicalCurveName("secp256k1"))
        assertEquals("ED25519", canonicalCurveName("Ed25519"))
        assertNull(canonicalCurveName(null))
    }

    @Test
    fun normalizesKnownOids() {
        assertEquals("P-256", oidToCanonicalCurve("2a8648ce3d030107"))
        assertEquals("P-384", oidToCanonicalCurve("2b81040022"))
        assertEquals("ED25519", oidToCanonicalCurve("2b6570"))
        assertNull(oidToCanonicalCurve("ff00"))
    }

    // ---- public key mapping (real JDK keys) ----

    @Test
    fun mapsRsaPublicKeyBits() {
        val kp =
            KeyPairGenerator
                .getInstance("RSA")
                .apply { initialize(RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4)) }
                .generateKeyPair()
        val algo = publicKeyToAlgo(kp.public)!!
        assertEquals(dev.adamve.ynfo.domain.KeyAlgorithmKind.RSA, algo.kind)
        assertEquals(2048, algo.bits)
    }

    @Test
    fun mapsEcPublicKeyCurve() {
        val kp =
            KeyPairGenerator
                .getInstance("EC")
                .apply { initialize(ECGenParameterSpec("secp384r1")) }
                .generateKeyPair()
        val algo = publicKeyToAlgo(kp.public)!!
        assertEquals(dev.adamve.ynfo.domain.KeyAlgorithmKind.ECDSA, algo.kind)
        assertEquals("P-384", algo.curve)
    }

    @Test
    fun mapsEd25519PublicKey() {
        val kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val algo = publicKeyToAlgo(kp.public)!!
        assertEquals(dev.adamve.ynfo.domain.KeyAlgorithmKind.EDDSA, algo.kind)
        assertEquals("ED25519", algo.curve)
    }

    // ---- post-quantum certificate naming ----

    @Test
    fun namesRealMldsaPivCertBySignatureOid() {
        // Self-signed ML-DSA-87 PIV cert from a PQC beta key.
        val der = requireNotNull(javaClass.getResourceAsStream("/mldsa-cert.der")).readBytes()
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate
        assertEquals("2.16.840.1.101.3.4.3.19", cert.sigAlgOID)
        val algo = certAlgo(cert.sigAlgOID) { cert.publicKey }!!
        assertEquals(dev.adamve.ynfo.domain.KeyAlgorithmKind.MLDSA, algo.kind)
        assertEquals("ML-DSA-87", algo.curve)
    }

    @Test
    fun mldsaNamingSurvivesUndecodableKeys() {
        // Runtimes without ML-DSA support throw from getPublicKey(); the OID
        // must still name the certificate.
        val algo =
            certAlgo("2.16.840.1.101.3.4.3.18") {
                throw NoSuchAlgorithmException("ML-DSA not supported")
            }!!
        assertEquals(dev.adamve.ynfo.domain.KeyAlgorithmKind.MLDSA, algo.kind)
        assertEquals("ML-DSA-65", algo.curve)
    }

    @Test
    fun certAlgoFallsBackToPublicKeyClass() {
        val kp =
            KeyPairGenerator
                .getInstance("EC")
                .apply { initialize(ECGenParameterSpec("secp384r1")) }
                .generateKeyPair()
        val algo = certAlgo("1.2.840.10045.4.3.2") { kp.public }!!
        assertEquals(dev.adamve.ynfo.domain.KeyAlgorithmKind.ECDSA, algo.kind)
        assertEquals("P-384", algo.curve)
    }

    @Test
    fun mapsMldsaSignatureOids() {
        assertEquals("ML-DSA-44", mldsaCurveForOid("2.16.840.1.101.3.4.3.17"))
        assertEquals("ML-DSA-65", mldsaCurveForOid("2.16.840.1.101.3.4.3.18"))
        assertEquals("ML-DSA-87", mldsaCurveForOid("2.16.840.1.101.3.4.3.19"))
        assertNull(mldsaCurveForOid("1.2.840.10045.4.3.2"))
        assertNull(mldsaCurveForOid(null))
    }

    @Test
    fun recognizesExplicitAndGenericMldsaKeyNames() {
        assertEquals("ML-DSA-65", publicKeyToAlgo(StubPublicKey("ML-DSA-65", ByteArray(4)))!!.curve)
        // Generic "ML-DSA" (what JDK 21/25 hand back for NamedX509Key):
        // the encoded size disambiguates the parameter set.
        assertEquals("ML-DSA-44", publicKeyToAlgo(StubPublicKey("ML-DSA", ByteArray(1334)))!!.curve)
        assertEquals("ML-DSA-65", publicKeyToAlgo(StubPublicKey("ML-DSA", ByteArray(1974)))!!.curve)
        assertEquals("ML-DSA-87", publicKeyToAlgo(StubPublicKey("ML-DSA", ByteArray(2614)))!!.curve)
        // Unknown size still names the family instead of falling to UNKNOWN.
        assertEquals("ML-DSA", publicKeyToAlgo(StubPublicKey("ML-DSA", ByteArray(9)))!!.curve)
    }

    @Test
    fun unrecognizedKeyKindsStillMapToUnknown() {
        val algo = publicKeyToAlgo(StubPublicKey("SomeFutureAlg", ByteArray(4)))!!
        assertEquals(dev.adamve.ynfo.domain.KeyAlgorithmKind.UNKNOWN, algo.kind)
    }

    // ---- OpenPGP algorithms DO ----

    @Test
    fun parsesRsaAndEcAlgorithmAttributes() {
        // 7F49 { 91 {01 0800 0011 00} RSA-2048, 92 {12 OID P-256 ff} ECDH-P256 }
        val rsaEntry = byteArrayOf(0x01, 0x08.toByte(), 0x00, 0x00, 0x11, 0x00)
        val ecEntry =
            byteArrayOf(
                0x12,
                0x06,
                0x08,
                0x2A,
                0x86.toByte(),
                0x48,
                0xCE.toByte(),
                0x3D,
                0x03,
                0x01,
                0x07,
                0xFF.toByte(),
            )
        val inner = tlv(0x91, rsaEntry) + tlv(0x92, ecEntry)
        val result = parseOpenPgpAlgorithms(inner)

        val sig = result[PgpKeyRefIndex.SIG]!!
        assertEquals(dev.adamve.ynfo.domain.KeyAlgorithmKind.RSA, sig.kind)
        assertEquals(2048, sig.bits)

        val dec = result[PgpKeyRefIndex.DEC]!!
        assertEquals("P-256", dec.curve)
    }

    // ---- COSE ----

    @Test
    fun mapsCoseAlgorithmIds() {
        assertEquals("P-256", coseAlgToPublicKeyAlgo(-7)?.curve)
        assertEquals("ED25519", coseAlgToPublicKeyAlgo(-8)?.curve)
        assertEquals(dev.adamve.ynfo.domain.KeyAlgorithmKind.RSA, coseAlgToPublicKeyAlgo(-257)?.kind)
        // RFC 9964 post-quantum parameter sets.
        assertEquals(dev.adamve.ynfo.domain.KeyAlgorithmKind.MLDSA, coseAlgToPublicKeyAlgo(-48)?.kind)
        assertEquals("ML-DSA-44", coseAlgToPublicKeyAlgo(-48)?.curve)
        assertEquals("ML-DSA-65", coseAlgToPublicKeyAlgo(-49)?.curve)
        assertEquals("ML-DSA-87", coseAlgToPublicKeyAlgo(-50)?.curve)
        assertNull(coseAlgToPublicKeyAlgo(999))
    }

    @Test
    fun parsesAdvertisedAlgorithmsFromRawCborMaps() {
        // yubikit 3.3.0 hands back raw maps here (InfoData.fromData never converts
        // elements); CBOR integers may arrive as Integer or Long. Junk is dropped.
        val raw =
            listOf(
                mapOf("type" to "public-key", "alg" to -8),
                mapOf("alg" to -49L),
                mapOf("alg" to 999),
                "junk",
                null,
            )
        val algs = advertisedAlgorithms(raw)
        assertEquals(listOf("ED25519", "ML-DSA-65"), algs.map { it.curve })
        assertTrue(advertisedAlgorithms(null).isEmpty())
    }

    @Test
    fun parsesAdvertisedAlgorithmsFromTypedEntries() {
        // Should the library ever convert the entries properly, keep working.
        val typed = listOf(PublicKeyCredentialParameters("public-key", -7))
        assertEquals(listOf("P-256"), advertisedAlgorithms(typed).map { it.curve })
    }

    // ---- CN extraction ----

    @Test
    fun extractsCommonName() {
        val principal =
            javax.security.auth.x500
                .X500Principal("CN=adam, OU=dev, O=acme")
        assertEquals("adam", commonName(principal))
        assertNull(
            commonName(
                javax.security.auth.x500
                    .X500Principal("OU=dev"),
            ),
        )
    }

    @Test
    fun hexEncodingIsLowercasePadded() {
        assertEquals("0aff", byteArrayOf(0x0A, 0xFF.toByte()).toHexStringLower())
    }
}

/** Minimal [PublicKey] for exercising algorithm-name mapping without a real key. */
private class StubPublicKey(
    private val alg: String,
    private val encoded: ByteArray,
) : PublicKey {
    override fun getAlgorithm(): String = alg

    override fun getFormat(): String = "X.509"

    override fun getEncoded(): ByteArray = encoded
}
