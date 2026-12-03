import SwiftUI
import UIKit
import YnfoKit

@main
struct YnfoApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate

    var body: some Scene {
        WindowGroup {
            ComposeView()
                .ignoresSafeArea(.keyboard)
        }
    }
}

/// Hosts the shared Compose Multiplatform UI.
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.mainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil,
    ) -> Bool {
        // 1. Start Koin (common + iOS device modules).
        AppModuleKt.initKoin(additionalModules: [])
        // 2. Register the YubiKit-backed bridge used by IosDeviceSource/IosKeyReader.
        IosBridgeHolder.shared.bridge = YubiKitBridge()
        return true
    }
}
