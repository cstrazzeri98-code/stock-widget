import SwiftUI
import UserNotifications

enum SettingsAppearance: String, CaseIterable, Identifiable {
    case system, light, dark

    static let key = "settings.appearance"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .system: "System"
        case .light: "Light"
        case .dark: "Dark"
        }
    }

    var colorScheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }
}

/// Applies the settings that affect the whole app. Attach once, at the app's root view.
struct AppSettingsModifier: ViewModifier {
    @AppStorage(SettingsAppearance.key) private var appearance = SettingsAppearance.system

    func body(content: Content) -> some View {
        content.preferredColorScheme(appearance.colorScheme)
    }
}

extension View {
    func appSettings() -> some View { modifier(AppSettingsModifier()) }
}

struct SettingsView: View {
    @AppStorage(SettingsAppearance.key) private var appearance = SettingsAppearance.system
    @Environment(\.scenePhase) private var scenePhase
    @State private var notifications: UNAuthorizationStatus?
    @AppStorage(PortfolioTabSetting.key) private var showPortfolio = PortfolioTabSetting.initial

    var body: some View {
        Form {
            Section("Appearance") {
                Picker("Theme", selection: $appearance) {
                    ForEach(SettingsAppearance.allCases) { Text($0.label).tag($0) }
                }
                .pickerStyle(.segmented)
            }

            Section {
                Toggle("Portfolio tab", isOn: $showPortfolio)
            } header: {
                Text("Tabs")
            } footer: {
                Text("Hide the Portfolio tab if you don't track holdings here. Your transactions are kept either way.")
            }

            Section {
                LabeledContent("Notifications", value: notificationsLabel)
                if notifications == .notDetermined {
                    Button("Allow notifications") {
                        Task {
                            _ = await Notifier.shared.requestPermission()
                            await loadNotifications()
                        }
                    }
                } else {
                    Button("Open notification settings") { open(UIApplication.openNotificationSettingsURLString) }
                }
            } header: {
                Text("Alerts")
            } footer: {
                Text(notifications == .denied
                     ? "Notifications are turned off for Stock Widget. Turn them on to get a notification when an alert triggers."
                     : "Get a notification when an alert triggers.")
            }

            LiveTickerSection()

            Section {
                Button("Open Stock Widget in iOS Settings") { open(UIApplication.openSettingsURLString) }
            } footer: {
                Text("Background refresh and mobile data are set there.")
            }
        }
        .navigationTitle("Settings")
        .navigationBarTitleDisplayMode(.inline)
        // The permission can change in iOS Settings while the app is in the background.
        .task(id: scenePhase) { await loadNotifications() }
    }

    private var notificationsLabel: String {
        switch notifications {
        case .authorized, .provisional, .ephemeral: "On"
        case .denied: "Off"
        case .notDetermined: "Not asked yet"
        default: "…"
        }
    }

    private func loadNotifications() async {
        notifications = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
    }

    private func open(_ address: String) {
        if let url = URL(string: address) { UIApplication.shared.open(url) }
    }
}

/// Lock Screen and Dynamic Island: one stock's live price, on or off.
private struct LiveTickerSection: View {
    @Environment(AppStore.self) private var store
    @Bindable private var live = LiveTicker.shared

    private var choices: [String] {
        var seen = Set<String>()
        return ([live.symbol] + store.symbols + store.indices).filter { seen.insert($0).inserted }
    }

    var body: some View {
        Section {
            Toggle("Live price", isOn: Binding { live.enabled } set: { live.setEnabled($0) })
            Picker("Stock", selection: Binding { live.symbol } set: { live.setSymbol($0) }) {
                ForEach(choices, id: \.self) { symbol in
                    Text(symbol).tag(symbol)
                }
            }
            Picker("Show on", selection: Binding { live.display } set: { live.setDisplay($0) }) {
                ForEach(TickerAttributes.Display.allCases) { Text($0.title).tag($0) }
            }
            if let note = live.note {
                Text(note).font(.caption).foregroundStyle(.orange)
            }
        } header: {
            Text("Lock Screen and Dynamic Island")
        } footer: {
            Text("Shows the price on the Lock Screen and in the Dynamic Island. With the alert server connected it keeps updating while Stock Widget is closed. iOS ends it after 8 hours; opening Stock Widget starts it again. iOS always gives a Live Activity both places; with one chosen, the other stays empty (a plain pill in the Dynamic Island, or a small blank space on the Lock Screen). For a home or Lock Screen widget, edit your screen and add Stock Widget.")
        }
    }
}
