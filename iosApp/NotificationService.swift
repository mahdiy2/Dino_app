import Foundation
import Security
import CryptoKit
import UserNotifications

final class NotificationService: UNNotificationServiceExtension {
    private let lock = NSLock()
    private var fallback: UNNotificationContent?
    private var handler: ((UNNotificationContent) -> Void)?

    override func didReceive(_ request: UNNotificationRequest,
                             withContentHandler completion: @escaping (UNNotificationContent) -> Void) {
        lock.lock()
        fallback = request.content
        handler = completion
        lock.unlock()
        let info = request.content.userInfo
        guard let content = request.content.mutableCopy() as? UNMutableNotificationContent,
              let dest = info["destination"] as? [String: Any],
              let identity = PushIdentity.read(),
              identity.account == dest["account"] as? String else { finish(nil); return }
        let fa = Locale.preferredLanguages.first?.hasPrefix("fa") == true
        if let announcement = info["announcement"] as? [String: String] {
            content.title = announcement["title"] ?? content.title
            content.body = announcement["body"] ?? content.body
        } else if let preview = info["preview"] as? [String: String],
                  let sender = dest["sender"] as? String {
            let count = Int(preview["count"] ?? "") ?? 1
            let summary = fa ? "\(count) پیام جدید" : (count == 1 ? "New message" : "\(count) new messages")
            content.title = preview["group_name"] ?? sender
            content.body = summary
            if let text = decrypt(preview, identity.privateKey), !text.isEmpty {
                content.body = (count > 1 ? summary + " · " : "") + String(text.prefix(160))
            }
            if preview["group_name"] != nil { content.body = sender + ": " + content.body }
        } else if fa && dest["kind"] as? String == "activity" {
            content.body = "فعالیت جدید"
        }
        finish(PushIdentity.read() == identity ? content : nil)
    }

    override func serviceExtensionTimeWillExpire() { finish(nil) }

    private func finish(_ content: UNNotificationContent?) {
        lock.lock()
        let callback = handler
        handler = nil
        let result = content ?? fallback
        lock.unlock()
        if let result { callback?(result) }
    }

    private func decrypt(_ data: [String:String], _ key: String?) -> String? {
        guard let key, let der = Data(base64Encoded: key),
              let cipher = data["ciphertext"], cipher.hasPrefix("v2:"),
              let wrapped = data["wrapped"], wrapped.hasPrefix("v2:"),
              let message = Data(base64Encoded: String(cipher.dropFirst(3))),
              let envelope = Data(base64Encoded: String(wrapped.dropFirst(3))) else { return nil }
        let attrs = [kSecAttrKeyType as String: kSecAttrKeyTypeRSA,
                     kSecAttrKeyClass as String: kSecAttrKeyClassPrivate]
        // The vault exports PKCS#8. Security accepts the inner PKCS#1 RSA key.
        let prefix = Data([0x02,0x01,0x00,0x30,0x0d,0x06,0x09,0x2a,0x86,0x48,0x86,
                           0xf7,0x0d,0x01,0x01,0x01,0x05,0x00,0x04,0x82])
        var raw = der
        if der.count > 26 && der.dropFirst(4).starts(with: prefix) { raw = Data(der.dropFirst(26)) }
        guard let rsa = SecKeyCreateWithData(raw as CFData, attrs as CFDictionary, nil),
              let unwrapped = SecKeyCreateDecryptedData(rsa, .rsaEncryptionOAEPSHA256, envelope as CFData, nil),
              let box = try? AES.GCM.SealedBox(combined: message),
              let plain = try? AES.GCM.open(box, using: SymmetricKey(data: unwrapped as Data)) else { return nil }
        return String(data: plain, encoding: .utf8)
    }
}
