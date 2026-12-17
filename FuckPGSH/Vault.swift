import Foundation
import CryptoKit
import Security

/// 本机凭证保险箱。
/// Android 版用 AndroidKeyStore 的 AES-GCM；iOS 侧直接使用系统 Keychain
/// （硬件加密、仅本机、首次解锁后可访问），等价满足「凭据只在本机加密保存」。
final class Vault {
    private let service = "cn.dmtx.fuckpgsh.ios.vault"
    private let account = "state"

    private func baseQuery() -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
    }

    func load() -> Data? {
        var query = baseQuery()
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        guard status == errSecSuccess else { return nil }
        return item as? Data
    }

    func save(_ data: Data) throws {
        let query = baseQuery()
        let attributes: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        ]
        let updateStatus = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
        if updateStatus == errSecSuccess { return }
        if updateStatus == errSecItemNotFound {
            var add = query
            add[kSecValueData as String] = data
            add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            let addStatus = SecItemAdd(add as CFDictionary, nil)
            if addStatus != errSecSuccess {
                throw Notice("本地保存失败，请先在胖乖生活核对订单")
            }
            return
        }
        throw Notice("本地保存失败，请先在胖乖生活核对订单")
    }

    func clear() {
        SecItemDelete(baseQuery() as CFDictionary)
    }

    /// SHA-256(手机号) 后 Base64，用于校验本机归属同一账号
    static func accountKey(phone: String) -> String {
        let digest = SHA256.hash(data: Data(phone.utf8))
        return Data(digest).base64EncodedString()
    }
}
