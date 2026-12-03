// Inspection engine for yubikit-android/:desktop based transports (JVM + Android).
package dev.adamve.ynfo.device.jvm

import com.yubico.yubikit.core.Transport
import com.yubico.yubikit.core.Version
import com.yubico.yubikit.core.YubiKeyDevice
import com.yubico.yubikit.core.fido.FidoConnection
import com.yubico.yubikit.core.otp.OtpConnection
import com.yubico.yubikit.core.smartcard.AppId
import com.yubico.yubikit.core.smartcard.SmartCardConnection
import com.yubico.yubikit.core.smartcard.SmartCardProtocol
import com.yubico.yubikit.fido.ctap.ClientPin
import com.yubico.yubikit.fido.ctap.CredentialManagement
import com.yubico.yubikit.fido.ctap.Ctap2Session
import com.yubico.yubikit.fido.ctap.PinUvAuthProtocol
import com.yubico.yubikit.fido.ctap.PinUvAuthProtocolV1
import com.yubico.yubikit.fido.ctap.PinUvAuthProtocolV2
import com.yubico.yubikit.management.Capability
import com.yubico.yubikit.management.DeviceInfo
import com.yubico.yubikit.management.ManagementSession
import com.yubico.yubikit.oath.OathSession
import com.yubico.yubikit.openpgp.KeyRef
import com.yubico.yubikit.openpgp.OpenPgpSession
import com.yubico.yubikit.piv.PivSession
import com.yubico.yubikit.piv.Slot
import com.yubico.yubikit.yubiotp.YubiOtpSession
import dev.adamve.ynfo.device.api.DeviceRef
import dev.adamve.ynfo.device.api.KeyReader
import dev.adamve.ynfo.domain.AppletStatus
import dev.adamve.ynfo.domain.AppletType
import dev.adamve.ynfo.domain.FidoReport
import dev.adamve.ynfo.domain.FidoResidentCredential
import dev.adamve.ynfo.domain.KeyIdentity
import dev.adamve.ynfo.domain.KeySnapshot
import dev.adamve.ynfo.domain.OathAlgorithm
import dev.adamve.ynfo.domain.OathCredential
import dev.adamve.ynfo.domain.OathCredentialType
import dev.adamve.ynfo.domain.OathReport
import dev.adamve.ynfo.domain.OpenPgpReport
import dev.adamve.ynfo.domain.OtpReport
import dev.adamve.ynfo.domain.PgpKeyEntry
import dev.adamve.ynfo.domain.PgpSlot
import dev.adamve.ynfo.domain.PivCertEntry
import dev.adamve.ynfo.domain.PivReport
import dev.adamve.ynfo.domain.PublicKeyAlgo
import dev.adamve.ynfo.domain.TransportType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The three interface "faces" of one physical key. Desktop/Android discovery
 * enumerates separate devices per USB interface; callers merge them by serial
 * or fingerprint so the UI shows one entry per physical key.
 */
data class DeviceEntry(
    val smartCard: YubiKeyDevice? = null,
    val fido: YubiKeyDevice? = null,
    val otp: YubiKeyDevice? = null,
    val transport: TransportType = TransportType.USB,
    /**
     * Identity computed during discovery when the platform layer can provide one (desktop:
     * yubikit reads it per record over whichever interface enumerated). Fallback for when no
     * live ManagementSession can answer - firmware before 4.1, or a CCID interface the OS
     * does not expose to PC/SC.
     */
    val info: DeviceInfo? = null,
)

/** Resolves a [DeviceRef] id to its merged device entry. */
fun interface DeviceLookup {
    fun resolve(id: String): DeviceEntry?
}

private const val OATH_LIST_INS = 0xA1
private const val OPENPGP_ALGORITHMS_DO = 0x7F49
private const val DEFAULT_PIN = "123456"
private const val MAX_ENUMERATED_RPS = 10
private const val MAX_ENUMERATED_CREDENTIALS = 15

/** Applet AIDs probed when synthesizing identity for pre-4.1 firmware (see below). */
private val LEGACY_APPLETS =
    listOf(
        AppId.OPENPGP to Capability.OPENPGP,
        AppId.OATH to Capability.OATH,
        AppId.PIV to Capability.PIV,
        AppId.FIDO to Capability.U2F,
        // Legacy U2F AID used by very old firmware.
        byteArrayOf(0xa0.toByte(), 0x00, 0x00, 0x05, 0x27, 0x10, 0x02) to Capability.U2F,
    )

class JvmKeyReader(
    private val lookup: DeviceLookup,
) : KeyReader {
    override suspend fun read(
        ref: DeviceRef,
        secrets: Map<AppletType, String>,
        probeDefaults: Boolean,
    ): KeySnapshot =
        withContext(Dispatchers.IO) {
            val entry = lookup.resolve(ref.id)
            if (entry == null) {
                return@withContext KeySnapshot(
                    deviceId = ref.id,
                    oath = OathReport(AppletStatus.ERROR),
                    otp = OtpReport(AppletStatus.ERROR, note = "device disconnected"),
                    openPgp = OpenPgpReport(AppletStatus.ERROR),
                    piv = PivReport(AppletStatus.ERROR),
                    fido = FidoReport(AppletStatus.ERROR),
                    readTimestampMs = System.currentTimeMillis(),
                )
            }

            // One Management pass up front: identity + capability gating.
            val deviceInfo = runCatching { fetchDeviceInfo(entry) }.getOrNull()

            KeySnapshot(
                deviceId = ref.id,
                identity =
                    deviceInfo?.let {
                        runCatching { mapIdentity(it, entry) }.getOrElse { logIt("identity", it) }
                    },
                oath =
                    runCatching {
                        if (isDisabled(deviceInfo, Capability.OATH)) {
                            OathReport(AppletStatus.UNAVAILABLE)
                        } else {
                            readOath(entry, secrets[AppletType.OATH])
                        }
                    }.getOrElse { OathReport(AppletStatus.ERROR, note = brief(it)) },
                otp = runCatching { readOtp(entry) }.getOrElse { OtpReport(AppletStatus.ERROR, note = brief(it)) },
                openPgp =
                    runCatching {
                        if (isDisabled(deviceInfo, Capability.OPENPGP)) {
                            OpenPgpReport(AppletStatus.UNAVAILABLE)
                        } else {
                            readOpenPgp(entry, secrets[AppletType.OPENPGP], probeDefaults)
                        }
                    }.getOrElse { OpenPgpReport(AppletStatus.ERROR, note = brief(it)) },
                piv =
                    runCatching {
                        if (isDisabled(deviceInfo, Capability.PIV)) {
                            PivReport(AppletStatus.UNAVAILABLE)
                        } else {
                            readPiv(entry, secrets[AppletType.PIV], probeDefaults)
                        }
                    }.getOrElse { PivReport(AppletStatus.ERROR, note = brief(it)) },
                fido =
                    runCatching {
                        if (isDisabled(deviceInfo, Capability.FIDO2, Capability.U2F)) {
                            FidoReport(AppletStatus.UNAVAILABLE)
                        } else {
                            readFido(entry, secrets[AppletType.FIDO])
                        }
                    }.getOrElse { FidoReport(AppletStatus.ERROR, note = brief(it)) },
                readTimestampMs = System.currentTimeMillis(),
            )
        }

    /** True when device info is known and NONE of [capabilities] is enabled on any transport. */
    private fun isDisabled(
        info: DeviceInfo?,
        vararg capabilities: Capability,
    ): Boolean {
        info ?: return false
        return Transport.entries.all { transport ->
            if (!info.hasTransport(transport)) {
                true
            } else {
                val supported = info.getSupportedCapabilities(transport)
                val enabled = runCatching { info.config.getEnabledCapabilities(transport) }.getOrNull() ?: supported
                capabilities.none { cap -> supported and cap.bit != 0 && enabled and cap.bit != 0 }
            }
        }
    }

    // -- identity ----------------------------------------------------------

    private fun fetchDeviceInfo(entry: DeviceEntry): DeviceInfo? {
        var info: DeviceInfo? = null

        entry.smartCard?.let { dev ->
            runCatching {
                openSmartCard(dev)?.use { conn ->
                    info = ManagementSession(conn).deviceInfo
                }
            }
        }
        if (info == null) {
            entry.otp?.let { dev ->
                runCatching {
                    dev.openConnection(OtpConnection::class.java).use { conn ->
                        info = ManagementSession(conn).deviceInfo
                    }
                }
            }
        }
        if (info == null) {
            entry.fido?.let { dev ->
                runCatching {
                    dev.openConnection(FidoConnection::class.java).use { conn ->
                        info = ManagementSession(conn).deviceInfo
                    }
                }
            }
        }
        if (info == null) {
            // Discovery may already carry an identity: yubikit-desktop computes one per
            // record over whichever interface enumerated (OTP-HID included), which matters
            // for firmware before 4.1 and for systems where PC/SC does not expose CCID.
            info = entry.info
        }
        if (info == null) {
            // Last resort: synthesize the identity from the CCID applets (see below).
            entry.smartCard?.let { dev ->
                runCatching {
                    openSmartCard(dev)?.use { conn ->
                        info = synthesizeLegacyDeviceInfo(conn)
                    }
                }
            }
        }
        return info
    }

    private fun mapIdentity(
        di: DeviceInfo,
        entry: DeviceEntry,
    ): KeyIdentity =
        KeyIdentity(
            name = displayName(di),
            serialNumber = di.serialNumber,
            firmwareVersion = di.version.toString(),
            formFactor = runCatching { di.formFactor.toString() }.getOrNull(),
            transport = entry.transport,
            configLocked = runCatching { di.isLocked }.getOrNull(),
            isFips = runCatching { di.isFips }.getOrNull(),
            isSky = runCatching { di.isSky }.getOrNull(),
            // Baseline/synthesized infos carry an empty-string part number; render nothing.
            partNumber = runCatching { di.partNumber }.getOrNull()?.takeIf { it.isNotBlank() },
            usbEnabledCapabilities = capabilities(di, Transport.USB),
            nfcEnabledCapabilities = capabilities(di, Transport.NFC),
        )

    private fun capabilities(
        info: DeviceInfo,
        transport: Transport,
    ): List<String> {
        if (!info.hasTransport(transport)) return emptyList()
        val supported = info.getSupportedCapabilities(transport)
        val enabled =
            runCatching {
                info.config.getEnabledCapabilities(transport)
            }.getOrNull() ?: supported
        return Capability.entries
            .filter { (supported and it.bit) != 0 }
            .map { cap ->
                if ((enabled and cap.bit) != 0) cap.name else "${cap.name} (disabled)"
            }
    }

    // -- OATH ----------------------------------------------------------------

    private fun readOath(
        entry: DeviceEntry,
        password: String?,
    ): OathReport {
        val dev = entry.smartCard ?: return OathReport(AppletStatus.UNAVAILABLE)
        val conn = openSmartCard(dev) ?: return OathReport(AppletStatus.UNAVAILABLE)
        conn.use { card ->
            val session = OathSession(card)
            var locked = session.isLocked
            var unlockedByUs = false
            if (locked && password != null) {
                val ok = runCatching { session.unlock(password.toCharArray()) }.getOrDefault(false)
                if (ok) {
                    locked = false
                    unlockedByUs = true
                }
            }
            if (locked) {
                return OathReport(status = AppletStatus.LOCKED, passwordSet = true)
            }

            // Preferred path: raw LIST response carries the hash algorithm per
            // credential. Fall back to the library's parsed list (UNKNOWN algo).
            val credentials: List<OathCredential> =
                runCatching {
                    parseOathList(oathList(card)).map { e ->
                        OathCredential(label = e.name, type = e.type, algorithm = e.algorithm)
                    }
                }.getOrElse {
                    runCatching {
                        session.credentials.map { c ->
                            val label = listOfNotNull(c.issuer, c.accountName).joinToString(":")
                            OathCredential(
                                label = label,
                                type =
                                    if (c.oathType.name ==
                                        "HOTP"
                                    ) {
                                        OathCredentialType.HOTP
                                    } else {
                                        OathCredentialType.TOTP
                                    },
                                algorithm = OathAlgorithm.UNKNOWN,
                            )
                        }
                    }.getOrElse { inner ->
                        return OathReport(
                            status = AppletStatus.ERROR,
                            passwordSet = session.isAccessKeySet,
                            note = brief(inner),
                        )
                    }
                }

            return OathReport(
                status = AppletStatus.OK,
                passwordSet = if (unlockedByUs) true else session.isAccessKeySet,
                credentials = credentials,
            )
        }
    }

    // -- YubiOTP -------------------------------------------------------------

    private fun readOtp(entry: DeviceEntry): OtpReport {
        if (entry.otp == null) return OtpReport(AppletStatus.UNAVAILABLE)
        return OtpReport(
            status = AppletStatus.OK,
            note = "Slot state is shown under device capabilities.",
        )
    }

    // -- OpenPGP ---------------------------------------------------------------

    private fun readOpenPgp(
        entry: DeviceEntry,
        pin: String?,
        probeDefaults: Boolean,
    ): OpenPgpReport {
        val dev = entry.smartCard ?: return OpenPgpReport(AppletStatus.UNAVAILABLE)
        val conn = openSmartCard(dev) ?: return OpenPgpReport(AppletStatus.UNAVAILABLE)
        conn.use { card ->
            val session = OpenPgpSession(card)
            val disc = session.applicationRelatedData.discretionary

            val algorithms =
                runCatching {
                    parseOpenPgpAlgorithms(session.getData(OPENPGP_ALGORITHMS_DO))
                }.getOrDefault(emptyMap())

            val slots =
                listOf(
                    KeyRef.SIG to PgpSlot.SIGNATURE,
                    KeyRef.DEC to PgpSlot.RECIPIENT,
                    KeyRef.AUT to PgpSlot.AUTHENTICATION,
                    KeyRef.ATT to PgpSlot.CARD_READER,
                )
            val keys =
                slots.map { (keyRef, slot) ->
                    PgpKeyEntry(
                        slot = slot,
                        algorithm = algorithms[PgpKeyRefIndex.valueOf(keyRef.name)],
                        fingerprintHex =
                            runCatching {
                                disc.getFingerprint(keyRef)?.toHexStringLower()
                            }.getOrNull(),
                    )
                }

            val attempts = runCatching { session.pinStatus.attemptsUser }.getOrNull()

            var pinVerified: Boolean? = null
            var defaultConfirmed: Boolean? = null
            var note: String? = null
            val effectivePin = pin ?: if (probeDefaults) DEFAULT_PIN else null
            if (effectivePin != null) {
                val verified =
                    runCatching {
                        session.verifyUserPin(effectivePin.toCharArray(), false)
                        true
                    }.getOrDefault(false)
                if (verified) {
                    pinVerified = true
                    if (pin == null) defaultConfirmed = true
                } else {
                    note = "PIN verification failed"
                }
            }

            return OpenPgpReport(
                status = AppletStatus.OK,
                pinAttemptsRemaining = attempts,
                pinVerified = pinVerified,
                defaultPinConfirmed = defaultConfirmed,
                keys = keys,
                note = note,
            )
        }
    }

    // -- PIV -------------------------------------------------------------------

    private fun readPiv(
        entry: DeviceEntry,
        pin: String?,
        probeDefaults: Boolean,
    ): PivReport {
        val dev = entry.smartCard ?: return PivReport(AppletStatus.UNAVAILABLE)
        val conn = openSmartCard(dev) ?: return PivReport(AppletStatus.UNAVAILABLE)
        conn.use { card ->
            val session = PivSession(card)
            val serial = runCatching { session.serialNumber }.getOrNull()
            val attempts = runCatching { session.pinAttempts }.getOrNull()
            // Firmware 5.3+ reports whether PIN/PUK/management key still hold
            // their factory values - a read-only metadata query, so unlike
            // guessing 123456 nothing is consumed on the retry counters.
            val pinMeta = runCatching { session.pinMetadata }.getOrNull()
            val pukMeta = runCatching { session.pukMetadata }.getOrNull()
            val mgmtMeta = runCatching { session.managementKeyMetadata }.getOrNull()

            val certs =
                listOf(
                    Slot.AUTHENTICATION,
                    Slot.SIGNATURE,
                    Slot.KEY_MANAGEMENT,
                    Slot.CARD_AUTH,
                ).mapNotNull { slot ->
                    runCatching { session.getCertificate(slot) }.getOrNull()?.let { cert ->
                        PivCertEntry(
                            slotAlias = slotAlias(slot),
                            slotName = slot.name,
                            algorithm = certAlgo(cert.sigAlgOID) { cert.publicKey },
                            subjectCommonName = commonName(cert.subjectX500Principal),
                        )
                    }
                }

            var pinVerified: Boolean? = null
            var defaultConfirmed: Boolean? = null
            var note: String? = null
            // Only fall back to guessing 123456 when the key cannot tell us
            // directly; a wrong guess costs one retry, so modern firmware never
            // probes.
            val effectivePin = pin ?: if (probeDefaults && pinMeta == null) DEFAULT_PIN else null
            if (effectivePin != null) {
                val ok =
                    runCatching {
                        session.verifyPin(effectivePin.toCharArray())
                        true
                    }.getOrDefault(false)
                if (ok) {
                    pinVerified = true
                    if (pin == null) defaultConfirmed = true
                } else {
                    note = "PIN verification failed"
                }
            }

            return PivReport(
                status = AppletStatus.OK,
                serialNumber = serial,
                pinVerified = pinVerified,
                pinAttemptsRemaining = attempts,
                defaultPinConfirmed = defaultConfirmed,
                defaultPin = pinMeta?.isDefaultValue,
                defaultPuk = pukMeta?.isDefaultValue,
                defaultManagementKey = mgmtMeta?.isDefaultValue,
                certificates = certs,
                note = note,
            )
        }
    }

    private fun slotAlias(slot: Slot): String =
        when (slot) {
            Slot.AUTHENTICATION -> "9a"
            Slot.SIGNATURE -> "9c"
            Slot.KEY_MANAGEMENT -> "9d"
            Slot.CARD_AUTH -> "9e"
            else -> slot.name.lowercase()
        }

    // -- FIDO --------------------------------------------------------------------

    private fun readFido(
        entry: DeviceEntry,
        pin: String?,
    ): FidoReport {
        val openCtap =
            try {
                when {
                    entry.fido != null &&
                        entry.fido.supportsConnection(FidoConnection::class.java) -> {
                        val conn = entry.fido.openConnection(FidoConnection::class.java)
                        Ctap2Session(conn) to conn
                    }

                    entry.smartCard != null -> {
                        val conn = openSmartCard(entry.smartCard) ?: return FidoReport(AppletStatus.UNAVAILABLE)
                        Ctap2Session(conn) to conn
                    }

                    else -> {
                        null
                    }
                }
            } catch (e: Exception) {
                // The FIDO interface could not be opened at all - nothing was
                // verified about the authenticator, so do not guess "U2F only"
                // (a Security Key whose FIDO face failed to resolve showed
                // exactly that wrong claim while the device panel listed FIDO
                // capabilities from discovery). Report the failure honestly.
                return FidoReport(
                    status = AppletStatus.ERROR,
                    note = "FIDO interface unreachable: ${brief(e)}",
                )
            } ?: return FidoReport(AppletStatus.UNAVAILABLE)

        val (ctap, connection) = openCtap
        connection.use {
            val info =
                runCatching { ctap.getInfo() }.getOrElse {
                    return FidoReport(AppletStatus.ERROR, note = brief(it))
                }

            val options = info.options
            var resident: List<FidoResidentCredential> = emptyList()
            var note: String? = null

            if (pin != null && CredentialManagement.isSupported(info)) {
                val result = runCatching { enumerateResidentCredentials(ctap, info, pin) }
                result
                    .onSuccess { resident = it }
                    .onFailure { note = "credential listing failed: ${brief(it)}" }
            }

            return FidoReport(
                status = AppletStatus.OK,
                versions = info.versions,
                supportsCtap2 = true,
                clientPinConfigured = options["clientPin"] as? Boolean,
                userVerificationConfigured = options["uvToken"] as? Boolean ?: options["uvConfig"] as? Boolean,
                supportsResidentKeys = options["rk"] as? Boolean,
                residentCredentialCount = runCatching { info.remainingDiscoverableCredentials }.getOrNull(),
                passkeyAlgorithms = coseAlgorithms(info),
                residentCredentials = resident,
                note = note,
            )
        }
    }

    private fun enumerateResidentCredentials(
        ctap: Ctap2Session,
        info: Ctap2Session.InfoData,
        pin: String,
    ): List<FidoResidentCredential> {
        val protocols = runCatching { info.pinUvAuthProtocols }.getOrNull().orEmpty()
        val pinUvAuth: PinUvAuthProtocol = if (protocols.contains(2)) PinUvAuthProtocolV2() else PinUvAuthProtocolV1()
        val clientPin = ClientPin(ctap, pinUvAuth)
        val pinToken = clientPin.getPinToken(pin.toCharArray(), ClientPin.PIN_PERMISSION_CM, null)
        val management = CredentialManagement(ctap, pinUvAuth, pinToken)

        val out = mutableListOf<FidoResidentCredential>()
        var total = 0
        for (rp in management.enumerateRps().take(MAX_ENUMERATED_RPS)) {
            val rpId = runCatching { rp.rp["id"] as? String }.getOrNull()
            val credentials = runCatching { management.enumerateCredentials(rp.rpIdHash) }.getOrNull().orEmpty()
            for (cred in credentials.take(MAX_ENUMERATED_CREDENTIALS - total)) {
                val userName =
                    runCatching { (cred.user["name"] ?: cred.user["displayName"]) as? String }.getOrNull()
                val algo = runCatching { coseAlgFromPublicKeyMap(cred.publicKey) }.getOrNull()
                out += FidoResidentCredential(rpId = rpId, userName = userName, algorithm = algo)
                total++
            }
        }
        return out
    }

    /** Extract a COSE alg id from a decoded COSE key map (int keys or "alg"). */
    private fun coseAlgFromPublicKeyMap(map: Map<*, *>): PublicKeyAlgo? {
        val direct =
            map["alg"] as? Int
                ?: map.entries
                    .firstOrNull { (_, v) ->
                        v is Int && v in KNOWN_COSE_ALGS
                    }?.value as? Int
        return direct?.let { coseAlgToPublicKeyAlgo(it) }
    }

    private fun coseAlgorithms(info: Ctap2Session.InfoData): List<PublicKeyAlgo> =
        // info.algorithms is passed as a star-projected list on purpose: the
        // declared element type lies (raw CBOR maps - see advertisedAlgorithms).
        advertisedAlgorithms(info.algorithms as List<*>?)

    // -- helpers ---------------------------------------------------------------------

    private fun openSmartCard(dev: YubiKeyDevice): SmartCardConnection? =
        if (dev.supportsConnection(SmartCardConnection::class.java)) {
            runCatching { dev.openConnection(SmartCardConnection::class.java) }.getOrNull()
        } else {
            null
        }

    /** Sends OATH LIST and drains any chained GET RESPONSE blocks. */
    private fun oathList(card: SmartCardConnection): ByteArray {
        var response = card.sendAndReceive(byteArrayOf(0x00, OATH_LIST_INS.toByte(), 0x00, 0x00))
        val out = java.io.ByteArrayOutputStream()
        var guard = 0
        while (guard++ < 16) {
            if (response.size < 2) break
            val sw =
                ((response[response.size - 2].toInt() and 0xFF) shl 8) or
                    (response[response.size - 1].toInt() and 0xFF)
            out.write(response, 0, response.size - 2)
            response =
                if (sw in 0x6100..0x61FF) {
                    card.sendAndReceive(byteArrayOf(0x00, 0xC0.toByte(), 0x00, 0x00, sw.toByte()))
                } else {
                    break
                }
        }
        return out.toByteArray()
    }

    private fun brief(t: Throwable): String = "${t.javaClass.simpleName}: ${t.message?.take(160) ?: "no message"}"

    private fun logIt(
        where: String,
        t: Throwable,
    ): KeyIdentity? {
        // Reader diagnostics stay opt-in so production runs never write to
        // stderr unprompted; set YNFO_READER_DEBUG to see failure context.
        if (System.getenv("YNFO_READER_DEBUG") != null) {
            System.err.println("[ynfo-reader] $where failed: ${brief(t)}")
        }
        return null
    }

    companion object {
        private val KNOWN_COSE_ALGS = setOf(-7, -35, -36, -8, -257, -256, -37, -38, -39, -48, -49, -50)
    }
}

/**
 * Synthesizes a [DeviceInfo] for legacy firmware.
 *
 * Last-resort path only - a live ManagementSession read or the identity computed during
 * discovery (which ends up in the same DeviceUtil semantics) is preferred, because this needs a
 * working CCID connection while discovery may have resolved over OTP-HID instead.
 */
internal fun synthesizeLegacyDeviceInfo(card: SmartCardConnection): DeviceInfo? {
    var version: Version? = null
    var serial: Int? = null
    var capabilities = 0
    runCatching {
        val otp = YubiOtpSession(card)
        version = otp.version
        serial = runCatching { otp.serialNumber }.getOrNull()
        capabilities = capabilities or Capability.OTP.bit
    }
    val protocol = SmartCardProtocol(card)
    LEGACY_APPLETS.forEach { (aid, capability) ->
        if (runCatching { protocol.select(aid) }.isSuccess) {
            capabilities = capabilities or capability.bit
        }
    }
    if (version == null && capabilities == 0) {
        return null // unidentifiable hardware
    }
    return DeviceInfo
        .Builder()
        .version(version ?: Version(3, 0, 0)) // same baseline DeviceUtil uses
        .serialNumber(serial)
        .supportedCapabilities(mapOf(Transport.USB to capabilities, Transport.NFC to capabilities))
        .build()
}
