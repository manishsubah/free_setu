import SwiftUI
import Shared

@main
struct iOSApp: App {
    init() {
        DependenciesKt.startDependencies()
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
