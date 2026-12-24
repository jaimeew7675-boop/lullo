import CryptoKit
import Foundation
import LulloCore
import Security
import SQLite3

/// Small secrets in the iOS keychain: this device only, never in a backup or iCloud, readable after the first unlock so a dropped
/// connection can come back at night while the phone is locked.
enum Keychain {
    struct Refused: Error { let status: OSStatus }
    private static func query(_ name: String?) -> [CFString: Any] {
        var q: [CFString: Any] = [kSecClass: kSecClassGenericPassword, kSecAttrService: "lullo", kSecUseDataProtectionKeychain: true]
        if let name { q[kSecAttrAccount] = name }
        return q
    }
    static func get(_ name: String) throws -> Data? {
        var q = query(name); q[kSecReturnData] = true; q[kSecMatchLimit] = kSecMatchLimitOne
        var out: CFTypeRef?; let s = SecItemCopyMatching(q as CFDictionary, &out)
        if s == errSecItemNotFound { return nil }
        guard s == errSecSuccess, let d = out as? Data else { throw Refused(status: s) }
        return d
    }
    static func add(_ name: String, _ d: Data) throws {
        var q = query(name); q[kSecValueData] = d; q[kSecAttrAccessible] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly; q[kSecAttrSynchronizable] = false
        let s = SecItemAdd(q as CFDictionary, nil); if s != errSecSuccess { throw Refused(status: s) }
    }
    static func erase(_ name: String? = nil) { SecItemDelete(query(name) as CFDictionary) }
}

/// This device's identity: a P-256 key made inside the Secure Enclave. It can sign but never be read or copied. A device or
/// simulator without a Secure Enclave gets a key in the keychain instead (`inHardware` says which).
final class EnclaveKey: NSObject, DeviceKey {
    let publicKey: String
    let inHardware: Bool
    private let signer: (Data) throws -> Data
    init(_ name: String) throws {
        let point: Data
        if SecureEnclave.isAvailable {
            let key: SecureEnclave.P256.Signing.PrivateKey
            if let saved = try Keychain.get(name) { key = try .init(dataRepresentation: saved) } else {
                var e: Unmanaged<CFError>?
                guard let access = SecAccessControlCreateWithFlags(nil, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly, .privateKeyUsage, &e) else { throw Keychain.Refused(status: errSecParam) }
                key = try .init(accessControl: access); try Keychain.add(name, key.dataRepresentation)
            }
            point = key.publicKey.x963Representation; inHardware = true; signer = { try key.signature(for: $0).rawRepresentation }
        } else {
            let key: P256.Signing.PrivateKey
            if let saved = try Keychain.get(name) { key = try .init(rawRepresentation: saved) } else { key = .init(); try Keychain.add(name, key.rawRepresentation) }
            point = key.publicKey.x963Representation; inHardware = false; signer = { try key.signature(for: $0).rawRepresentation }
        }
        publicKey = Codec.shared.b64u(b: Apple.shared.bytes(d: point))
    }
    func sign(message: KotlinByteArray) -> KotlinByteArray? { (try? signer(Apple.shared.data(b: message))).map { Apple.shared.bytes(d: $0) } }
}

/// Checks the other side's signatures with Apple's CryptoKit.
final class Checker: NSObject, Verifier {
    func verify(publicKey: KotlinByteArray, signature: KotlinByteArray, message: KotlinByteArray) -> Bool {
        guard let k = try? P256.Signing.PublicKey(x963Representation: Apple.shared.data(b: publicKey)), let s = try? P256.Signing.ECDSASignature(rawRepresentation: Apple.shared.data(b: signature)) else { return false }
        return k.isValidSignature(s, for: Apple.shared.data(b: message))
    }
}

/// Encrypts what Lullo keeps on this device (AES-GCM) with a key from the keychain.
final class Vault {
    struct NoKey: Error {}
    private let key: SymmetricKey
    init(key: SymmetricKey) { self.key = key }
    /// Never starts over by itself: a keychain that refuses for a moment must not cost the family its care history.
    convenience init(folder: URL) throws {
        if let k = try Keychain.get("vault") { self.init(key: SymmetricKey(data: k)); return }
        let old = (try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? []
        if !old.isEmpty { throw NoKey() }
        Keychain.erase() // left over from a copy of Lullo that was deleted
        let k = SymmetricKey(size: .bits256); try Keychain.add("vault", k.withUnsafeBytes { Data($0) }); self.init(key: k)
    }
    func seal(_ s: String) throws -> Data { guard let c = try AES.GCM.seal(Data(s.utf8), using: key).combined else { throw NoKey() }; return c }
    func open(_ d: Data) -> String? { (try? AES.GCM.SealedBox(combined: d)).flatMap { try? AES.GCM.open($0, using: key) }.flatMap { String(data: $0, encoding: .utf8) } }
}

/// Small private values, each an encrypted file outside every backup. Writes happen in order on their own queue.
final class Files {
    let folder: URL
    private let vault: Vault; private let disk = DispatchQueue(label: "lullo.files"); private var seen: [String: String?] = [:]
    static func place(_ root: URL? = nil) throws -> URL {
        var u = (root ?? FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]).appendingPathComponent("lullo", isDirectory: true)
        try FileManager.default.createDirectory(at: u, withIntermediateDirectories: true, attributes: [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication])
        var v = URLResourceValues(); v.isExcludedFromBackup = true; try u.setResourceValues(v); return u
    }
    init(_ folder: URL, _ vault: Vault) { self.folder = folder; self.vault = vault }
    private func file(_ k: String) -> URL { folder.appendingPathComponent(String(k.unicodeScalars.filter { $0.isASCII && (CharacterSet.alphanumerics.contains($0) || $0 == "-" || $0 == "_") }) + ".box") }
    func load(_ k: String) -> String? { if let v = seen[k] { return v }; let v = disk.sync { (try? Data(contentsOf: file(k))).flatMap(vault.open) }; seen[k] = .some(v); return v }
    func save(_ k: String, _ v: String?) {
        if let old = seen[k], old == v { return }
        seen[k] = .some(v); let f = file(k)
        disk.async { [vault] in if let v { try? vault.seal(v).write(to: f, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]) } else { try? FileManager.default.removeItem(at: f) } }
    }
    /// Everything whose name starts with `prefix` ("" is everything).
    func wipe(_ prefix: String) {
        for k in seen.keys where k.hasPrefix(prefix) { seen[k] = .some(nil) }
        disk.sync { for f in (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [] where f.pathExtension == "box" && f.lastPathComponent.hasPrefix(prefix) { try? FileManager.default.removeItem(at: f) } }
    }
    func flush() { disk.sync {} }
}

/// The nursery's care diary: SQLite, one transaction per change, each entry encrypted.
final class CareDatabase: NSObject, CareDb {
    private var db: OpaquePointer?; private let vault: Vault
    private static let copy = unsafeBitCast(-1, to: sqlite3_destructor_type.self)
    init(_ folder: URL, _ vault: Vault) {
        self.vault = vault; super.init()
        let flags = SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE | SQLITE_OPEN_FULLMUTEX | SQLITE_OPEN_FILEPROTECTION_COMPLETEUNTILFIRSTUSERAUTHENTICATION
        if sqlite3_open_v2(folder.appendingPathComponent("care.db").path, &db, flags, nil) != SQLITE_OK { sqlite3_close(db); db = nil; return }
        run("PRAGMA journal_mode=WAL"); run("PRAGMA synchronous=FULL"); run("PRAGMA secure_delete=ON")
        run("CREATE TABLE IF NOT EXISTS care(id TEXT PRIMARY KEY, r BLOB NOT NULL)"); run("CREATE TABLE IF NOT EXISTS meta(k INTEGER PRIMARY KEY, v BLOB NOT NULL)")
    }
    deinit { sqlite3_close(db) }
    @discardableResult private func run(_ q: String, _ args: [Any] = []) -> Bool {
        var s: OpaquePointer?; guard db != nil, sqlite3_prepare_v2(db, q, -1, &s, nil) == SQLITE_OK else { return false }
        defer { sqlite3_finalize(s) }
        for (i, a) in args.enumerated() {
            let n = Int32(i + 1)
            if let t = a as? String { sqlite3_bind_text(s, n, t, -1, Self.copy) } else if let d = a as? Data { _ = d.withUnsafeBytes { sqlite3_bind_blob(s, n, $0.baseAddress, Int32(d.count), Self.copy) } }
        }
        let r = sqlite3_step(s); return r == SQLITE_DONE || r == SQLITE_ROW
    }
    private func blobs(_ q: String) -> [Data] {
        var s: OpaquePointer?; guard db != nil, sqlite3_prepare_v2(db, q, -1, &s, nil) == SQLITE_OK else { return [] }
        defer { sqlite3_finalize(s) }
        var o: [Data] = []; while sqlite3_step(s) == SQLITE_ROW { if let p = sqlite3_column_blob(s, 0) { o.append(Data(bytes: p, count: Int(sqlite3_column_bytes(s, 0)))) } }
        return o
    }
    func meta() -> String? { blobs("SELECT v FROM meta WHERE k=1").first.flatMap(vault.open) }
    func all() -> [String] { blobs("SELECT r FROM care").map { vault.open($0) ?? "?" } }
    func commit(put: [String: String], delete: Any, meta: String, clear: Bool) -> Bool {
        guard let m = try? vault.seal(meta), let rows = try? put.mapValues(vault.seal), run("BEGIN IMMEDIATE") else { return false }
        let gone = (delete as? [String]) ?? (delete as? Set<String>).map(Array.init) ?? []
        var ok = !clear || run("DELETE FROM care")
        for id in gone where ok { ok = run("DELETE FROM care WHERE id=?", [id]) }
        for (id, r) in rows where ok { ok = run("INSERT OR REPLACE INTO care VALUES(?,?)", [id, r]) }
        ok = ok && run("INSERT OR REPLACE INTO meta VALUES(1,?)", [m])
        if ok && run("COMMIT") { return true }
        run("ROLLBACK"); return false
    }
}
