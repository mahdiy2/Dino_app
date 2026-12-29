// xcode: set sdk=iOS

import BackgroundTasks
import CryptoKit
import MetricKit
import Network
import SecMessageKit
import SwiftUI
import UIKit
import UserNotifications

@main
struct SecMessageApp: App {
    @UIApplicationDelegateAdaptor(MobileAppDelegate.self) private var delegate
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            Group {
                if let launcher = delegate.launcher {
                    SecMessageRoot(launcher: launcher, requestNotifications: delegate.requestNotifications)
                        .ignoresSafeArea()
                } else {
                    Text("Set APP_BASE_URL in the Xcode build settings.")
                }
            }
            .onOpenURL { url in delegate.openGroupLink(url) }
            .onChange(of: scenePhase) { phase in
                if phase == .active {
                    delegate.registerIfAuthorized()
                    delegate.launcher?.foregroundActivated()
                } else if phase == .background {
                    delegate.scheduleBackgroundRetry()
                }
            }
        }
    }
}

private struct SecMessageRoot: UIViewControllerRepresentable {
    let launcher: IosLauncher
    let requestNotifications: () -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        launcher.viewController(requestNotifications: requestNotifications)
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

final class MobileAppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate, MXMetricManagerSubscriber {
    private static let retryIdentifier = "com.sec.message.ios.crash-retry"
    private let networkMonitor = NWPathMonitor()

    @MainActor
    lazy var launcher: IosLauncher? = {
        guard let backend = Bundle.main.object(forInfoDictionaryKey: "SecMessageBackendURL") as? String,
              let url = URL(string: backend), let scheme = url.scheme,
              ["https", "http"].contains(scheme), url.host != nil else {
            return nil
        }
        let launcher = IosLauncher(backendUrl: backend)
        if scheme == "https",
           Bundle.main.object(forInfoDictionaryKey: "DinoBackgroundAttachments") as? Bool == true {
            launcher.installAttachmentUploader(uploader: BackgroundAttachments.shared)
        }
        #if compiler(>=6.2)
        if #available(iOS 26.0, *), !UserDefaults.standard.bool(forKey: "DinoDisableNativeGlass") {
            launcher.glassFactory = NativeGlassFactory()
        }
        #endif
        launcher.previewChanged = { account, privateKey, sender, group in
            PushIdentity.replace(account.map { PushIdentity(account: $0, privateKey: privateKey) })
            let center = UNUserNotificationCenter.current()
            center.getDeliveredNotifications { list in
                let ids = list.compactMap { item -> String? in
                    guard let d = item.request.content.userInfo["destination"] as? [String: Any] else { return nil }
                    if account == nil || d["account"] as? String != account ||
                        (sender != nil && d["kind"] as? String == "private" && d["sender"] as? String == sender) ||
                        (group.intValue > 0 && d["groupId"] as? Int == group.intValue) {
                        return item.request.identifier
                    }
                    return nil
                }
                center.removeDeliveredNotifications(withIdentifiers: ids)
            }
        }
        return launcher
    }()

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        MXMetricManager.shared.add(self)
        networkMonitor.pathUpdateHandler = { [weak self] path in
            Task { @MainActor in
                self?.launcher?.setNetworkConnected(connected: path.status == .satisfied)
            }
        }
        networkMonitor.start(queue: DispatchQueue(label: "com.sec.message.ios.network-status"))
        BGTaskScheduler.shared.register(forTaskWithIdentifier: Self.retryIdentifier, using: nil) { [weak self] task in
            Task { @MainActor in
                guard let self, let launcher = self.launcher else {
                    task.setTaskCompleted(success: false)
                    return
                }
                self.scheduleBackgroundRetry()
                task.expirationHandler = {
                    Task { @MainActor in launcher.cancelBackgroundRetry() }
                }
                launcher.retryInBackground { success in
                    task.setTaskCompleted(success: success.boolValue)
                }
            }
        }
        return true
    }

    func application(
        _ application: UIApplication,
        handleEventsForBackgroundURLSession identifier: String,
        completionHandler: @escaping () -> Void
    ) {
        guard identifier == BackgroundAttachments.identifier else {
            completionHandler()
            return
        }
        BackgroundAttachments.shared.reconnect {
            self.scheduleBackgroundRetry()
            completionHandler()
        }
    }

    @MainActor
    func requestNotifications() {
        #if targetEnvironment(simulator)
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]) { _, _ in }
        #else
        Task {
            let center = UNUserNotificationCenter.current()
            if await center.notificationSettings().authorizationStatus == .notDetermined {
                _ = try? await center.requestAuthorization(options: [.alert, .sound, .badge])
            }
            registerIfAuthorized()
        }
        #endif
    }

    @MainActor
    func registerIfAuthorized() {
        #if !targetEnvironment(simulator)
        Task {
            let status = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
            if [.authorized, .provisional, .ephemeral].contains(status) {
                UIApplication.shared.registerForRemoteNotifications()
            }
        }
        #endif
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        #if DEBUG
        let environment = "sandbox"
        #else
        let environment = "production"
        #endif
        launcher?.updateDeviceToken(token: deviceToken.map { String(format: "%02x", $0) }.joined(), environment: environment)
    }

    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: Error) {
        // Activation will recheck authorization and retry.
        NSLog("DinoSocial APNs registration failed (%ld)", (error as NSError).code)
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter,
                                willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        guard let d = notification.request.content.userInfo["destination"] as? [String: Any],
              let account = d["account"] as? String, let kind = d["kind"] as? String else { return [] }
        let sender = d["sender"] as? String
        let group = (d["groupId"] as? Int).flatMap(Int32.init(exactly:)) ?? 0
        let delivery = d["deliveryId"] as? String
        return await MainActor.run {
            if let delivery { launcher?.reportPush(account: account, delivery: delivery, stage: "received") }
            guard launcher?.shouldPresent(account: account, kind: kind, sender: sender, groupId: group) == true else { return [] }
            return [.banner, .list, .sound]
        }
    }

    @MainActor
    func scheduleBackgroundRetry() {
        let request = BGAppRefreshTaskRequest(identifier: Self.retryIdentifier)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 15 * 60)
        try? BGTaskScheduler.shared.submit(request)
    }

    @MainActor
    func openGroupLink(_ url: URL) {
        guard let link = URLComponents(url: url, resolvingAgainstBaseURL: false),
              link.scheme == "secmessage", link.host == "group",
              let groupId = Int32(url.lastPathComponent), groupId > 0 else { return }
        let name = link.queryItems?.first { $0.name == "name" }?.value
        launcher?.openGroupLink(groupId: groupId, groupName: name)
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse
    ) async {
        guard let destination = response.notification.request.content.userInfo["destination"] as? [String: Any],
              let account = destination["account"] as? String,
              let kind = destination["kind"] as? String else { return }
        let groupId = (destination["groupId"] as? Int).flatMap(Int32.init(exactly:)) ?? 0
        let sender = destination["sender"] as? String
        await MainActor.run {
            if let id = destination["deliveryId"] as? String {
                launcher?.reportPush(account: account, delivery: id, stage: "opened")
            }
            launcher?.receiveNotification(account: account, kind: kind, sender: sender, groupId: groupId)
        }
    }

    func didReceive(_ payloads: [MXDiagnosticPayload]) {
        let records = payloads.flatMap { payload in
            (payload.crashDiagnostics ?? []).map { diagnostic in
                let id = SHA256.hash(data: diagnostic.jsonRepresentation()).map { String(format: "%02x", $0) }.joined()
                return (id, payload.timeStampEnd.timeIntervalSince1970, diagnostic.signal?.int32Value ?? 0)
            }
        }
        Task { @MainActor in
            let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "unknown"
            for (id, timestamp, signal) in records {
                launcher?.recordCrash(
                    eventId: id, timestamp: timestamp, version: version,
                    osVersion: UIDevice.current.systemVersion, signal: signal
                )
            }
        }
    }
}

#if compiler(>=6.2)
@available(iOS 26.0, *)
private final class NativeGlassFactory: NSObject, DinoGlassFactory {
    func makeController(backdrop: UIViewController, grouped: Bool) -> UIViewController {
        GlassMaterialController(backdrop: backdrop, grouped: grouped)
    }

    func update(controller: UIViewController, surfaces: [DinoGlassFrame]) {
        (controller as? GlassMaterialController)?.apply(surfaces)
    }
}

// Fade only the material. The live replay below it stays visible at the clear edge.
@available(iOS 26.0, *)
private final class GlassEdgeMask: UIView {
    override class var layerClass: AnyClass { CAGradientLayer.self }

    init(bounds: CGRect, bottom: Bool) {
        super.init(frame: bounds)
        let gradient = layer as! CAGradientLayer
        gradient.colors = [UIColor.black.cgColor, UIColor.black.withAlphaComponent(0.66).cgColor,
                           UIColor.clear.cgColor]
        gradient.locations = [0, 0.52, 1]
        gradient.startPoint = CGPoint(x: 0.5, y: bottom ? 1 : 0)
        gradient.endPoint = CGPoint(x: 0.5, y: bottom ? 0 : 1)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }
}

// Compose owns the live source and all foreground drawing, semantics and hit testing.
// This child controller owns only the intervening UIKit material and its source replay.
@available(iOS 26.0, *)
private final class GlassMaterialController: UIViewController {
    private let backdrop: UIViewController
    private let group: UIVisualEffectView?
    private var panes: [UIVisualEffectView] = []
    private var frames: [DinoGlassFrame] = []

    init(backdrop: UIViewController, grouped: Bool) {
        self.backdrop = backdrop
        if grouped {
            let effect = UIGlassContainerEffect()
            effect.spacing = 6
            group = UIVisualEffectView(effect: effect)
        } else {
            group = nil
        }
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.isUserInteractionEnabled = false
        view.accessibilityElementsHidden = true
        addChild(backdrop)
        view.addSubview(backdrop.view)
        backdrop.didMove(toParent: self)
        if let group { view.addSubview(group) }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        backdrop.view.frame = view.bounds
        group?.frame = view.bounds
        layoutPanes()
    }

    func apply(_ surfaces: [DinoGlassFrame]) {
        loadViewIfNeeded()
        let parent = group?.contentView ?? view!
        while panes.count > surfaces.count { panes.removeLast().removeFromSuperview() }
        for (index, frame) in surfaces.enumerated() {
            if index == panes.count {
                let pane = UIVisualEffectView(effect: nil)
                pane.isUserInteractionEnabled = false
                // Keep the lifted lens above the merged backplate, below Compose glyphs.
                (frame.dockLens ? view! : parent).addSubview(pane)
                panes.append(pane)
            }
            if index < frames.count {
                let old = frames[index]
                if old.topEdge != frame.topEdge || old.bottomEdge != frame.bottomEdge {
                    panes[index].mask = nil
                }
                if old.clearGlass == frame.clearGlass && old.red == frame.red && old.green == frame.green
                    && old.blue == frame.blue && old.alpha == frame.alpha { continue }
            }
            let glass = UIGlassEffect(style: frame.clearGlass ? .clear : .regular)
            glass.isInteractive = false
            glass.tintColor = UIColor(red: frame.red, green: frame.green, blue: frame.blue, alpha: frame.alpha)
            panes[index].effect = glass
        }
        frames = surfaces
        layoutPanes()
    }

    private func layoutPanes() {
        for (pane, frame) in zip(panes, frames) {
            pane.frame = group == nil ? view.bounds :
                CGRect(x: frame.x, y: frame.y, width: frame.width, height: frame.height)
            if (frame.topEdge || frame.bottomEdge) && pane.mask?.bounds.size != pane.bounds.size {
                pane.mask = GlassEdgeMask(bounds: pane.bounds, bottom: frame.bottomEdge)
            }
            pane.cornerConfiguration = .corners(
                topLeftRadius: .fixed(frame.topLeft), topRightRadius: .fixed(frame.topRight),
                bottomLeftRadius: .fixed(frame.bottomLeft), bottomRightRadius: .fixed(frame.bottomRight)
            )
        }
    }
}
#endif

// The encrypted outbox owns the operation. URLSession only owns the multipart
// copy, so interrupted handoffs can reuse the same backend replay receipt.
private final class BackgroundAttachments: NSObject, IosAttachmentUploader, URLSessionDataDelegate, @unchecked Sendable {
    static let shared = BackgroundAttachments()
    static let identifier = "com.sec.message.ios.attachments.v1"
    private let queue = DispatchQueue(label: "com.sec.message.ios.attachment-transfers")
    private var waiters: [String: [IosUploadCompletion]] = [:]
    // Owned by queue. A late delegate callback must not remove the file
    // or finish waiters belonging to a newer transfer of the same operation.
    private var selectedTask: [String: Int] = [:]
    private var bodies: [Int: Data] = [:]
    private var rejectedResponses = Set<Int>()
    private let responseLimit = 1024 * 1024
    private let receiptValidator = IosAttachmentReceiptValidator()
    private var finishEvents: [() -> Void] = []
    private var lastCleanup = Date.distantPast
    private lazy var session: URLSession = {
        let config = URLSessionConfiguration.background(withIdentifier: Self.identifier)
        config.sessionSendsLaunchEvents = true
        config.isDiscretionary = false
        config.httpMaximumConnectionsPerHost = 2
        config.httpShouldSetCookies = false
        config.httpCookieStorage = nil
        config.urlCache = nil
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        config.urlCredentialStorage = nil
        config.timeoutIntervalForResource = 24 * 60 * 60
        return URLSession(configuration: config, delegate: self, delegateQueue: nil)
    }()

    func reconnect(_ complete: @escaping () -> Void) {
        queue.async {
            self.finishEvents.append(complete)
            _ = self.session
        }
    }

    private func directory() throws -> URL {
        var url = try FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                              appropriateFor: nil, create: true)
            .appendingPathComponent("BackgroundAttachments", isDirectory: true)
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true,
            attributes: [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication])
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try url.setResourceValues(values)
        return url
    }

    private func cleanCopies(in folder: URL, tasks: [URLSessionTask]) {
        guard Date().timeIntervalSince(lastCleanup) > 3600 else { return }
        let active = Set(tasks.compactMap { $0.taskDescription }).union(waiters.keys)
        let urls = try? FileManager.default.contentsOfDirectory(
            at: folder, includingPropertiesForKeys: [.contentModificationDateKey], options: [.skipsHiddenFiles])
        for url in urls ?? [] {
            let key = url.deletingPathExtension().lastPathComponent
            guard key.count == 64, key.allSatisfy({ $0.isHexDigit }), !active.contains(key),
                  ["upload", "json"].contains(url.pathExtension),
                  let values = try? url.resourceValues(forKeys: [.contentModificationDateKey]),
                  let modified = values.contentModificationDate,
                  Date().timeIntervalSince(modified) > 48 * 3600 else { continue }
            // Only derivative copies. The account-scoped outbox and server receipt remain intact.
            try? FileManager.default.removeItem(at: url)
        }
        lastCleanup = Date()
    }

    func enqueue(upload: IosAttachmentUpload) {
        queue.async {
            guard let endpoint = URL(string: upload.endpoint), endpoint.scheme == "https",
                  endpoint.host != nil, endpoint.user == nil, endpoint.password == nil,
                  endpoint.query == nil, endpoint.fragment == nil,
                  !upload.account.isEmpty, !upload.token.isEmpty, !upload.operationId.isEmpty,
                  !upload.mime.isEmpty, !upload.filename.isEmpty, !upload.filename.contains("\""),
                  ![upload.filename, upload.mime, upload.account, upload.token, upload.operationId]
                    .contains(where: { $0.rangeOfCharacter(from: .controlCharacters) != nil }) else {
                upload.completion.finish(status: 0, body: nil)
                return
            }
            let key: String
            do {
                key = try self.copyAndDigest(upload, into: nil)
            } catch {
                upload.completion.finish(status: 0, body: nil)
                return
            }
            if self.waiters[key] != nil {
                self.waiters[key]?.append(upload.completion)
                return
            }
            let first = upload.completion
            self.waiters[key] = [first]
            self.session.getAllTasks { tasks in
                self.queue.async {
                    // An earlier lookup may return after its waiter was resolved
                    // and a different retry registered under the same digest.
                    guard self.waiters[key]?.first === first else { return }
                    do {
                        let folder = try self.directory()
                        self.cleanCopies(in: folder, tasks: tasks)
                        let receipt = folder.appendingPathComponent(key + ".json")
                        if let size = try? receipt.resourceValues(forKeys: [.fileSizeKey]).fileSize,
                           size > 0, size <= self.responseLimit,
                           let data = try? Data(contentsOf: receipt), let body = self.attachmentBody(data) {
                            self.resolve(key, status: 200, body: body)
                            return
                        }
                        if let task = tasks.first(where: { $0.taskDescription == key && $0.state != .completed }) {
                            self.selectedTask[key] = task.taskIdentifier
                            if task.state == .suspended { task.resume() }
                            return
                        }
                        try self.start(upload, endpoint: endpoint, key: key, folder: folder)
                    } catch {
                        self.resolve(key, status: 0, body: nil)
                    }
                }
            }
        }
    }

    // Keep the original digest for existing URLSession tasks and receipts.
    // Recheck the second pass before starting a task under that key.
    private func copyAndDigest(_ upload: IosAttachmentUpload, into file: FileHandle?) throws -> String {
        let scope = [upload.endpoint, upload.account, upload.operationId, upload.filename, upload.mime]
            .joined(separator: "\u{0}")
        var digest = SHA256()
        digest.update(data: Data(scope.utf8))
        let reader = try upload.openStream()
        defer { reader.close() }
        while true {
            let more: Bool = try autoreleasepool {
                guard let chunk = try reader.nextChunk() else { return false }
                digest.update(data: chunk)
                try file?.write(contentsOf: chunk)
                return true
            }
            if !more { break }
        }
        return digest.finalize().map { String(format: "%02x", $0) }.joined()
    }

    private func start(_ upload: IosAttachmentUpload, endpoint: URL, key: String, folder: URL) throws {
        let boundary = UUID().uuidString
        let header = "--\(boundary)\r\nContent-Disposition: form-data; name=\"file\"; filename=\"\(upload.filename)\"\r\nContent-Type: \(upload.mime)\r\n\r\n"
        let file = folder.appendingPathComponent(key + ".upload")
        try Data(header.utf8).write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        do {
            let handle = try FileHandle(forWritingTo: file)
            defer { try? handle.close() }
            try handle.seekToEnd()
            guard try copyAndDigest(upload, into: handle) == key else {
                throw CocoaError(.fileReadCorruptFile)
            }
            try handle.write(contentsOf: Data("\r\n--\(boundary)--\r\n".utf8))
            try handle.synchronize()
        } catch {
            try? FileManager.default.removeItem(at: file)
            throw error
        }
        var request = URLRequest(url: endpoint)
        request.httpMethod = "POST"
        request.setValue("Bearer " + upload.token, forHTTPHeaderField: "Authorization")
        request.setValue(upload.account, forHTTPHeaderField: "X-Dino-Expected-Account")
        request.setValue(upload.operationId, forHTTPHeaderField: "Idempotency-Key")
        request.setValue("1", forHTTPHeaderField: "X-Dino-Media-Replay")
        request.setValue("multipart/form-data; boundary=" + boundary, forHTTPHeaderField: "Content-Type")
        let task = session.uploadTask(with: request, fromFile: file)
        task.taskDescription = key
        selectedTask[key] = task.taskIdentifier
        task.resume()
    }

    private func attachmentBody(_ data: Data) -> String? {
        guard data.count <= responseLimit,
              let body = String(data: data, encoding: .utf8),
              receiptValidator.isValid(body: body) else { return nil }
        return body
    }

    private func resolve(_ key: String, status: Int, body: String?) {
        for waiter in waiters.removeValue(forKey: key) ?? [] {
            waiter.finish(status: Int32(status), body: body)
        }
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        queue.async {
            let id = dataTask.taskIdentifier
            guard !self.rejectedResponses.contains(id) else { return }
            guard data.count <= self.responseLimit - (self.bodies[id]?.count ?? 0) else {
                self.rejectedResponses.insert(id)
                self.bodies.removeValue(forKey: id)
                dataTask.cancel()
                return
            }
            self.bodies[id, default: Data()].append(data)
        }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        queue.async {
            let rejected = self.rejectedResponses.remove(task.taskIdentifier) != nil
            let data = self.bodies.removeValue(forKey: task.taskIdentifier) ?? Data()
            guard let key = task.taskDescription, key.count == 64, key.allSatisfy({ $0.isHexDigit }) else { return }
            if let selected = self.selectedTask[key], selected != task.taskIdentifier { return }
            self.selectedTask.removeValue(forKey: key)
            let response = task.response as? HTTPURLResponse
            // Background sessions may follow redirects without consulting a delegate.
            // Never checkpoint a response from a different endpoint.
            let expected = task.originalRequest?.url
            let valid = error == nil && !rejected && expected != nil && response?.url == expected
            let status = valid ? (response?.statusCode ?? 0) : 0
            let folder = try? self.directory()
            if let folder {
                try? FileManager.default.removeItem(at: folder.appendingPathComponent(key + ".upload"))
            }
            guard (200...299).contains(status),
                  response?.value(forHTTPHeaderField: "X-Dino-Media-Replay") == "1",
                  let body = self.attachmentBody(data) else {
                self.resolve(key, status: status, body: nil)
                return
            }
            if let folder {
                try? data.write(to: folder.appendingPathComponent(key + ".json"),
                                options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            }
            self.resolve(key, status: status, body: body)
        }
    }

    func urlSessionDidFinishEvents(forBackgroundURLSession session: URLSession) {
        queue.async {
            let completions = self.finishEvents
            self.finishEvents.removeAll()
            DispatchQueue.main.async { completions.forEach { $0() } }
        }
    }
}
