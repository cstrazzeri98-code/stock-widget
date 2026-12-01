import ActivityKit
import Foundation
import Observation

/// Runs the Live Activity: one stock's price on the Lock Screen and in the Dynamic Island.
/// While the app is open it updates the activity from the live stream. While the app is closed
/// only a push can update it, so its push token goes to the alert server, which sends the price.
/// iOS ends a Live Activity after at most 8 hours; opening the app starts a fresh one.
@MainActor
@Observable
final class LiveTicker {
    static let shared = LiveTicker()

    private static let enabledKey = "live.enabled"
    private static let symbolKey = "live.symbol"
    private static let displayKey = "live.display"

    private(set) var enabled = UserDefaults.standard.bool(forKey: LiveTicker.enabledKey)
    var symbol = UserDefaults.standard.string(forKey: LiveTicker.symbolKey) ?? "BTC-USD"
    var display = TickerAttributes.Display(rawValue: UserDefaults.standard.string(forKey: LiveTicker.displayKey) ?? "") ?? .both
    /// Why the activity isn't showing, or whether the server is keeping it live.
    private(set) var note: String?

    @ObservationIgnored private var lastUpdate = Date.distantPast
    @ObservationIgnored private var lastState: TickerAttributes.ContentState?
    @ObservationIgnored private var tokenTask: Task<Void, Never>?
    @ObservationIgnored private var registeredToken: String?

    /// The stock the activity follows, while it is on; included in the price stream.
    var activeSymbol: String? { enabled ? symbol : nil }

    private var current: Activity<TickerAttributes>? {
        Activity<TickerAttributes>.activities.first { $0.activityState == .active || $0.activityState == .stale }
    }

    func setEnabled(_ on: Bool) {
        enabled = on
        UserDefaults.standard.set(on, forKey: Self.enabledKey)
        Task { on ? await start() : await stop() }
    }

    /// Where the activity shows is fixed when it starts, so changing it starts a new one.
    func setDisplay(_ new: TickerAttributes.Display) {
        guard new != display else { return }
        display = new
        UserDefaults.standard.set(new.rawValue, forKey: Self.displayKey)
        guard enabled else { return }
        Task {
            await stop()
            await start()
        }
    }

    func setSymbol(_ new: String) {
        let clean = new.trimmingCharacters(in: .whitespaces).uppercased()
        guard !clean.isEmpty, clean != symbol else { return }
        symbol = clean
        UserDefaults.standard.set(clean, forKey: Self.symbolKey)
        guard enabled else { return }
        Task {
            await stop()
            await start()
        }
    }

    /// Called when the app comes to the front: brings back an activity that iOS ended.
    func resume() {
        guard enabled else { return }
        if let current, current.attributes.symbol == symbol, current.attributes.display == display {
            watchPushToken(current)
        } else {
            Task { await start() }
        }
    }

    func start() async {
        guard ActivityAuthorizationInfo().areActivitiesEnabled else {
            note = "Live Activities are turned off for Stock Widget in iOS Settings."
            return
        }
        for activity in Activity<TickerAttributes>.activities
            where activity.attributes.symbol != symbol || activity.attributes.display != display {
            await activity.end(nil, dismissalPolicy: .immediate)
        }
        if let current {
            watchPushToken(current)
            return
        }
        let store = AppStore.shared
        if store.quotes[symbol] == nil { _ = await store.lookUp(symbol) }
        guard let quote = store.quotes[symbol], let price = quote.price else {
            note = "Couldn't get a price for \(symbol)."
            return
        }
        let attributes = TickerAttributes(symbol: symbol, name: quote.name ?? symbol, source: store.priceSource(symbol), display: display)
        let state = TickerAttributes.ContentState(price: price, change: quote.change, changePercent: quote.changePercent,
                                                  updated: Date.now.timeIntervalSince1970)
        do {
            // With an alert server the activity takes push updates, so it keeps moving while the app is closed.
            let activity = try Activity.request(attributes: attributes,
                                                content: .init(state: state, staleDate: Date.now.addingTimeInterval(300)),
                                                pushType: PushServer.hasSettings ? .token : nil)
            lastState = state
            lastUpdate = .now
            note = PushServer.hasSettings ? nil : "Without an alert server the price only moves while Stock Widget is open."
            watchPushToken(activity)
        } catch {
            note = "iOS didn't start the Live Activity: \(error.localizedDescription)"
        }
    }

    func stop() async {
        tokenTask?.cancel()
        tokenTask = nil
        if let token = registeredToken {
            registeredToken = nil
            try? await PushServer.removeLive(token: token)
        }
        for activity in Activity<TickerAttributes>.activities {
            await activity.end(nil, dismissalPolicy: .immediate)
        }
        note = nil
    }

    /// A live price arrived. Updates the activity at most every two seconds.
    func tick(_ tickSymbol: String, quote: Quote?) {
        guard enabled, tickSymbol == symbol, let price = quote?.price, let activity = current else { return }
        guard Date.now.timeIntervalSince(lastUpdate) >= 2, price != lastState?.price else { return }
        // The stream only carries the price, so the day's change is worked out from the previous close.
        let previous = quote?.previousClose
        let change = previous.map { price - $0 } ?? quote?.change
        let percent = previous.flatMap { $0 > 0 ? (price - $0) / $0 * 100 : nil } ?? quote?.changePercent
        let state = TickerAttributes.ContentState(price: price, change: change, changePercent: percent,
                                                  updated: Date.now.timeIntervalSince1970)
        lastUpdate = .now
        lastState = state
        Task { await activity.update(.init(state: state, staleDate: Date.now.addingTimeInterval(300))) }
    }

    private func watchPushToken(_ activity: Activity<TickerAttributes>) {
        guard tokenTask == nil, PushServer.hasSettings else { return }
        let symbol = activity.attributes.symbol
        tokenTask = Task { [weak self] in
            for await data in activity.pushTokenUpdates {
                let token = data.map { String(format: "%02x", $0) }.joined()
                do {
                    try await PushServer.registerLive(token: token, symbol: symbol)
                    self?.registeredToken = token
                    self?.note = nil
                } catch {
                    self?.note = "The alert server didn't take the Live Activity: \(error.localizedDescription)"
                }
            }
        }
    }
}
