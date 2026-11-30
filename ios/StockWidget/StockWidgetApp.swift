import SwiftUI

@main
struct StockWidgetApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @State private var store = AppStore.shared

    init() {
        Notifier.shared.start()
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(store)
        }
        .backgroundTask(.appRefresh(Notifier.refreshTask)) {
            Notifier.shared.scheduleBackgroundRefresh()
            await AppStore.shared.checkAlerts()
            await AppStore.shared.saveAlerts()
        }
    }
}

/// The watchlist and a stock's detail. On a wide screen (iPhone Duo open, iPad, landscape Max)
/// they sit side by side; on a narrow one (Duo closed, regular iPhones) the detail is pushed.
struct RootView: View {
    @Environment(AppStore.self) private var store
    @Environment(\.horizontalSizeClass) private var sizeClass
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        @Bindable var store = store
        NavigationSplitView {
            WatchlistView()
        } detail: {
            if let symbol = store.selection {
                DetailView(symbol: symbol)
                    .id(symbol)
            } else {
                ContentUnavailableView("Pick a stock", systemImage: "chart.xyaxis.line",
                                       description: Text("Choose one from your watchlist to see its chart."))
            }
        }
        .navigationSplitViewStyle(.balanced)
        .task { await store.refresh() }
        .onOpenURL { url in
            // Widgets open the app on the stock that was tapped.
            if let symbol = DeepLink.symbol(from: url) { store.selection = symbol }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active {
                Task { await store.refresh() }
                Task { await store.syncPush(force: true) }
            }
            if phase == .background {
                store.saveAlerts()
                Notifier.shared.scheduleBackgroundRefresh()
            }
        }
        .task(id: scenePhase) {
            if scenePhase == .active { await store.monitorAlerts() }
        }
        .task(id: scenePhase == .active ? store.streamKey : "") {
            if scenePhase == .active { await store.streamPrices(store.streamKey) }
        }
        .onChange(of: sizeClass, initial: true) { _, new in
            // Side by side, an empty detail pane wastes half the screen.
            if new == .regular, store.selection == nil { store.selection = store.symbols.first }
        }
    }
}
