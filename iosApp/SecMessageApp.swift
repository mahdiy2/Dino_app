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
        #if compiler(>=6.2)
        if #available(iOS 26.0, *), !UserDefaults.standard.bool(forKey: "DinoDisableNativeGlass") {
            launcher.glassFactory = NativeGlassFactory()
        }
        #endif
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

    @MainActor
    func requestNotifications() {
        #if !DEBUG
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
        #if !DEBUG
        Task {
            let status = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
            if [.authorized, .provisional, .ephemeral].contains(status) {
                UIApplication.shared.registerForRemoteNotifications()
            }
        }
        #endif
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
