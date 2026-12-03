// YnfoNativeBridge implementation backed by yubikit-swift 1.5.0.
//
// NOTE: this file only compiles on macOS/Xcode. Each applet block degrades to
// null/UNAVAILABLE on API mismatch so partial results still reach the UI.
import Foundation
import YubiKit
import YnfoKit
import Security

final class YubiKitBridge: NSObject, YnfoNativeBridge {

    // MARK: - Device enumeration

    func listDevices(callback: @escaping (String?) -> Void) {
        Task.detached {
            let devices = await Self.pollDevices()
            callback(Self.encodeJson(devices))
        }
    }

    private static func pollDevices() async -> [NativeDeviceDtoEnc] {
        // A wired connection succeeds immediately when a key is attached.
        guard let connection = await quickWiredConnection(timeoutNanoseconds: 900_000_000) else {
            return []
        }
        defer { Task { await connection.close(error: nil) } }

        var serial: Int?
        if let session = try? await Management.Session.makeSession(connection: connection) {
            if let info = try? await session.getDeviceInfo() {
                serial = Int(truncatingIfNeeded: info.serialNumber ?? 0)
                if info.serialNumber == nil { serial = nil }
            }
        }
        return [
            NativeDeviceDtoEnc(
                id: "wired",
                label: serial.map { "Security key · #\($0)" } ?? "Security key · wired",
                transport: "USB",
                serialNumber: serial,
            ),
        ]
    }

    // MARK: - Inspection

    func readKey(deviceId: String, secretsJson: String?, probeDefaults: Bool, callback: @escaping (String?) -> Void) {
        let secrets = Self.decodeSecrets(secretsJson)
        Task.detached {
            guard let connection = await quickWiredConnection(timeoutNanoseconds: 3_000_000_000) else {
                callback(nil)
                return
            }
            defer { Task { await connection.close(error: nil) } }

            var snapshot = KeySnapshotDto(deviceId: deviceId, readTimestampMs: Int(Date().timeIntervalSince1970 * 1000))
            snapshot.identity = await Self.readIdentity(connection: connection)
            snapshot.oath = await Self.readOath(connection: connection, password: secrets["OATH"])
            snapshot.piv = await Self.readPiv(connection: connection, pin: secrets["PIV"], probeDefaults: probeDefaults)
            // yubikit-swift 1.5.0 has no OpenPGP sessions yet.
            snapshot.openPgp = OpenPgpReportDto(status: .unavailable)
            snapshot.otp = OtpReportDto(status: .ok, note: "OTP slots managed by device capabilities.")
            snapshot.fido = await Self.readFido()
            callback(Self.encodeJson(snapshot))
        }
    }

    // MARK: - Applets

    private static func readIdentity(connection: SmartCardConnection) async -> KeyIdentityDto? {
        guard let session = try? await Management.Session.makeSession(connection: connection),
              let info = try? await session.getDeviceInfo()
        else { return nil }
        var dto = KeyIdentityDto(transport: .usb)
        dto.serialNumber = info.serialNumber.flatMap { Int(truncatingIfNeeded: $0) }
        dto.firmwareVersion = "\(info.version.major).\(info.version.minor).\(info.version.micro)"
        dto.configLocked = info.isConfigLocked
        dto.isFips = info.isFips
        dto.isSky = info.isSky
        return dto
    }

    private static func readOath(connection: SmartCardConnection, password: String?) async -> OathReportDto {
        guard let session = try? await OATHSession.makeSession(connection: connection) else {
            return OathReportDto(status: .error)
        }
        if let password, try? await session.unlock(password: password) != nil {
            // unlocked
        }
        guard let credentials = try? await session.listCredentials() else {
            return OathReportDto(status: .locked, passwordSet: true)
        }
        let items = credentials.map { cred in
            OathCredentialDto(
                label: [cred.issuer, cred.name].compactMap { $0 }.joined(separator: ":"),
                type: cred.type == .hotp ? .hotp : .totp,
                algorithm: algoFromOathType(cred.type),
                digits: Int(cred.type.digits),
                periodSeconds: cred.type == .totp ? Int(cred.type.period) : nil
            )
        }
        return OathReportDto(status: .ok, passwordSet: password != nil || !items.isEmpty ? true : false, credentials: items)
    }

    /// yubikit-swift credential types do not expose the hash algorithm here;
    /// SHA1 detection therefore stays best-effort on iOS.
    private static func algoFromOathType(_ type: OATHCredentialType) -> OathCredentialDto.Algo { .unknown }

    private static func readPiv(connection: SmartCardConnection, pin: String?, probeDefaults: Bool) async -> PivReportDto {
        guard let session = try? await PIVSession.makeSession(connection: connection) else {
            return PivReportDto(status: .error)
        }
        var report = PivReportDto(status: .ok)
        let effectivePin = pin ?? (probeDefaults ? "123456" : nil)
        if let effectivePin {
            if (try? await session.verifyPin(effectivePin)) != nil {
                report.pinVerified = true
                if pin == nil { report.defaultPinConfirmed = true }
            } else {
                report.note = "PIN verification failed"
            }
        }
        let slots: [(alias: String, name: String, slot: PIV.Slot)] = [
            ("9a", "PIV Authentication", .authentication),
            ("9c", "Digital Signature", .signature),
            ("9d", "Key Management", .keyManagement),
            ("9e", "Card Authentication", .cardAuthentication),
        ]
        for entry in slots {
            guard let cert = try? await session.certificate(in: entry.slot) else { continue }
            report.certificates.append(
                PivCertEntryDto(
                    slotAlias: entry.alias,
                    slotName: entry.name,
                    algorithm: algoFromCertificateDer(cert.der),
                    subjectCommonName: commonName(fromCertificateDer: cert.der)
                )
            )
        }
        return report
    }

    private static func readFido() async -> FidoReportDto {
        guard let connection = try? await FIDOConnection() else {
            return FidoReportDto(status: .unavailable)
        }
        defer { Task { await connection.close(error: nil) } }
        guard let session = try? await CTAPSession.makeSession(connection: connection),
              let info = try? await session.getInfo()
        else {
            // getInfo failed - do not claim "U2F only"; nothing was verified.
            return FidoReportDto(status: .error, note: "CTAP getInfo unavailable")
        }
        var dto = FidoReportDto(status: .ok, supportsCtap2: true)
        dto.versions = info.versions.map { $0.rawValue }
        return dto
    }

    // MARK: - Helpers

    private static func quickWiredConnection(timeoutNanoseconds: UInt64) async -> SmartCardConnection? {
        await withTaskGroup(of: SmartCardConnection?.self) { group in
            group.addTask {
                try? await WiredSmartCardConnection.makeConnection()
            }
            group.addTask {
                try? await Task.sleep(nanoseconds: timeoutNanoseconds)
                return nil
            }
            let first = await group.next() ?? nil
            group.cancelAll()
            return first
        }
    }

    static func encodeJson<T: Encodable>(_ value: T) -> String? {
        let encoder = JSONEncoder()
        guard let data = try? encoder.encode(value) else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private static func decodeSecrets(_ json: String?) -> [String: String] {
        guard let json, let data = json.data(using: .utf8) else { return [:] }
        return (try? JSONDecoder().decode([String: String].self, from: data)) ?? [:]
    }
}

// MARK: - Certificate introspection via Security.framework

extension YubiKitBridge {

    static func algoFromCertificateDer(_ der: Data) -> PublicKeyAlgoDto? {
        guard let certificate = SecCertificateCreateWithData(nil, der as CFData),
              let key = SecCertificateCopyKey(certificate),
              let attributes = SecKeyCopyAttributes(key) as? [CFString: Any]
        else { return nil }

        let keyType = attributes[kSecAttrKeyType] as? String
        let bits = attributes[kSecAttrKeySizeInBits] as? Int

        if keyType == (kSecAttrKeyTypeRSA as String) {
            return PublicKeyAlgoDto(kind: .rsa, bits: bits, curve: nil)
        }
        if keyType == (kSecAttrKeyTypeECSECPrimeRandom as String) {
            let curve: String
            switch bits {
            case 256: curve = "P-256"
            case 384: curve = "P-384"
            case 521: curve = "P-521"
            default: curve = "UNKNOWN"
            }
            return PublicKeyAlgoDto(kind: .ecdsa, bits: bits, curve: curve)
        }
        if #available(iOS 13.0, *), keyType == (kSecAttrKeyTypeSecureEnclave3DES as String) {
            return PublicKeyAlgoDto(kind: .unknown, bits: bits, curve: nil)
        }
        return PublicKeyAlgoDto(kind: .unknown, bits: bits, curve: nil)
    }

    static func commonName(fromCertificateDer der: Data) -> String? {
        guard let certificate = SecCertificateCreateWithData(nil, der as CFData) else { return nil }
        guard let subject = SecCertificateCopySubjectSummary(certificate) as String? else { return nil }
        return subject
    }
}
