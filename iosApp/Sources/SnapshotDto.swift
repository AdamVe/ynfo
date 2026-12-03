// Encodable mirrors of the Kotlin domain model (dev.adamve.ynfo.domain).
// Field names must stay aligned with the @Serializable Kotlin classes -
// they are consumed verbatim by YnfoSerialization.decodeSnapshotJson.
import Foundation

enum AppletStatusDto: String, Encodable { case ok = "OK", locked = "LOCKED", unavailable = "UNAVAILABLE", error = "ERROR" }
enum TransportDto: String, Encodable { case usb = "USB", nfc = "NFC" }

struct PublicKeyAlgoDto: Encodable {
    enum Kind: String, Encodable { case rsa = "RSA", ecdsa = "ECDSA", eddsa = "EDDSA", dsa = "DSA", mldsa = "MLDSA", unknown = "UNKNOWN" }
    var kind: Kind
    var bits: Int?
    var curve: String?
}

struct KeyIdentityDto: Encodable {
    var name: String?
    var serialNumber: Int?
    var firmwareVersion: String?
    var formFactor: String?
    var transport: TransportDto
    var configLocked: Bool?
    var isFips: Bool?
    var isSky: Bool?
    var partNumber: String?
    var usbEnabledCapabilities: [String] = []
    var nfcEnabledCapabilities: [String] = []
}

struct OathCredentialDto: Encodable {
    enum CredType: String, Encodable { case totp = "TOTP", hotp = "HOTP" }
    enum Algo: String, Encodable { case sha1 = "SHA1", sha256 = "SHA256", sha512 = "SHA512", unknown = "UNKNOWN" }
    var label: String
    var type: CredType
    var algorithm: Algo
    var digits: Int?
    var periodSeconds: Int?
}

struct OathReportDto: Encodable {
    var status: AppletStatusDto
    var passwordSet: Bool?
    var credentials: [OathCredentialDto] = []
    var note: String?
}

struct OtpReportDto: Encodable {
    var status: AppletStatusDto
    var serialOverOtp: Int?
    var configReadableWithDefaultKey: Bool?
    var note: String?
}

struct PgpKeyEntryDto: Encodable {
    var slot: String
    var algorithm: PublicKeyAlgoDto?
    var fingerprintHex: String?
}

struct OpenPgpReportDto: Encodable {
    var status: AppletStatusDto
    var appletVersion: String?
    var pinAttemptsRemaining: Int?
    var pinVerified: Bool?
    var defaultPinConfirmed: Bool?
    var keys: [PgpKeyEntryDto] = []
    var note: String?
}

struct PivCertEntryDto: Encodable {
    var slotAlias: String
    var slotName: String
    var algorithm: PublicKeyAlgoDto?
    var subjectCommonName: String?
}

struct PivReportDto: Encodable {
    var status: AppletStatusDto
    var serialNumber: Int?
    var pinVerified: Bool?
    var pinAttemptsRemaining: Int?
    var defaultPinConfirmed: Bool?
    var certificates: [PivCertEntryDto] = []
    var note: String?
}

struct FidoResidentCredentialDto: Encodable {
    var rpId: String?
    var userName: String?
    var algorithm: PublicKeyAlgoDto?
}

struct FidoReportDto: Encodable {
    var status: AppletStatusDto
    var versions: [String] = []
    var supportsCtap2: Bool?
    var clientPinConfigured: Bool?
    var userVerificationConfigured: Bool?
    var supportsResidentKeys: Bool?
    var pinAttemptsRemaining: Int?
    var residentCredentialCount: Int?
    var passkeyAlgorithms: [PublicKeyAlgoDto] = []
    var residentCredentials: [FidoResidentCredentialDto] = []
    var note: String?
}

struct KeySnapshotDto: Encodable {
    var deviceId: String
    var identity: KeyIdentityDto?
    var oath: OathReportDto?
    var otp: OtpReportDto?
    var openPgp: OpenPgpReportDto?
    var piv: PivReportDto?
    var fido: FidoReportDto?
    var readTimestampMs: Int
}

struct NativeDeviceDtoEnc: Encodable {
    var id: String
    var label: String
    var transport: String
    var serialNumber: Int?
}
