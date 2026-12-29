import Foundation
import Security

struct PushIdentity: Codable, Equatable {
    let account: String
    let privateKey: String?

    private static var query: [String: Any]? {
        guard let group = Bundle.main.object(forInfoDictionaryKey: "PreviewAccessGroup") as? String,
              !group.isEmpty else { return nil }
        return [kSecClass as String: kSecClassGenericPassword,
                kSecAttrAccessGroup as String: group,
                kSecAttrService as String: "DinoSocial.NotificationPreview",
                kSecAttrAccount as String: "active"]
    }

    static func read() -> PushIdentity? {
        guard var q = query else { return nil }
        q[kSecReturnData as String] = true
        var item: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &item) == errSecSuccess,
              let data = item as? Data else { return nil }
        return try? JSONDecoder().decode(Self.self, from: data)
    }

    static func replace(_ identity: PushIdentity?) {
        guard var q = query else { return }
        if let identity, identity == read() { return }
        SecItemDelete(q as CFDictionary)
        guard let identity, let data = try? JSONEncoder().encode(identity) else { return }
        q[kSecValueData as String] = data
        q[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(q as CFDictionary, nil)
    }
}
