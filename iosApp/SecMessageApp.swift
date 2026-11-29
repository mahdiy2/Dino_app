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
        return IosLauncher(backendUrl: backend)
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

    @MainActor
    func requestNotifications() {
        Task {
            let center = UNUserNotificationCenter.current()
            if await center.notificationSettings().authorizationStatus == .notDetermined {
                _ = try? await center.requestAuthorization(options: [.alert, .sound, .badge])
            }
            registerIfAuthorized()
        }
    }

    @MainActor
    func registerIfAuthorized() {
        Task {
            let status = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
            if [.authorized, .provisional, .ephemeral].contains(status) {
                UIApplication.shared.registerForRemoteNotifications()
            }
        }
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        launcher?.updateDeviceToken(token: deviceToken.map { String(format: "%02x", $0) }.joined())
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
