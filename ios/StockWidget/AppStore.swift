import Foundation
import Observation
import WidgetKit

/// The app's shared state. The stored properties all live here, because the Observation macro
/// needs them in the class itself; the code that works on them is split by area into
/// AppStore+Watchlists, +Quotes, +YTD, +Alerts and +Streaming.
@MainActor
@Observable
final class AppStore {
    static let shared = AppStore()

    // MARK: Navigation

    enum Tab: Hashable {
        case watchlist, portfolio, markets, news, more
    }

    var tab: Tab = .watchlist
    var selection: String?

    /// Shows a stock's detail page from anywhere in the app.
    func open(_ symbol: String) {
        selection = symbol
        tab = .watchlist
    }

    // MARK: Watchlists and market cards

    static let defaultIndices = ["^GSPC", "^IXIC", "^DJI"]
    static let maxIndices = 8
    static let indicesKey = "watchlist.indices"
    static let listsKey = "watchlists.lists"
    static let activeKey = "watchlists.active"
    static let sortKey = "watchlist.sort"
    static let sortReversedKey = "watchlist.sortReversed"

    /// The market cards above the watchlist, in order. The user picks them; saved on the device.
    var indices: [String] = UserDefaults.standard.stringArray(forKey: AppStore.indicesKey) ?? AppStore.defaultIndices {
        didSet { UserDefaults.standard.set(indices, forKey: Self.indicesKey) }
    }

    var watchlists: [Watchlist] {
        didSet { saveWatchlists() }
    }
    var activeListID: String {
        didSet { saveWatchlists() }
    }

    /// How the open list is ordered on screen. The saved order is only changed in "My Order".
    var sort: WatchlistSort = WatchlistSort(rawValue: UserDefaults.standard.string(forKey: AppStore.sortKey) ?? "") ?? .manual {
        didSet { UserDefaults.standard.set(sort.rawValue, forKey: Self.sortKey) }
    }
    var sortReversed: Bool = UserDefaults.standard.bool(forKey: AppStore.sortReversedKey) {
        didSet { UserDefaults.standard.set(sortReversed, forKey: Self.sortReversedKey) }
    }

    // MARK: Quotes

    var quotes: [String: Quote] = [:]
    var isRefreshing = false
    var lastError: String?
    var lastUpdated: Date?

    let client = YahooClient()
    /// When each symbol's quote was last fetched, so a refresh skips the ones that are still fresh.
    @ObservationIgnored var fetchedAt: [String: Date] = [:]
    @ObservationIgnored var refreshTask: Task<Void, Never>?
    @ObservationIgnored var refreshQueued = false
    @ObservationIgnored var forceNextRefresh = false
    /// Set when Yahoo answers 429; no quotes are requested until then.
    @ObservationIgnored var rateLimitedUntil: Date?

    // MARK: Year to date

    /// Each symbol's last close of the previous year. It only changes once a year, so it is fetched
    /// once and saved; the change itself follows the live price.
    var ytdBases: [String: YTDBase] = YTDBase.load() {
        didSet { YTDBase.save(ytdBases) }
    }
    /// Exchange-priced crypto whose base was already asked of the exchange in this run.
    @ObservationIgnored var ytdExchangeTried = Set<String>()

    // MARK: Alerts

    static let alertsKey = "alerts.rules"
    /// How often alert prices are fetched while the app is open.
    static let alertInterval: Duration = .seconds(10)

    var alerts: [AlertRule] {
        didSet {
            // Live ticks update the last seen price many times a second; save at most once a second.
            guard !saveScheduled else { return }
            saveScheduled = true
            Task {
                try? await Task.sleep(for: .seconds(1))
                saveAlerts()
            }
        }
    }

    enum PushState: Equatable {
        case off, on, failed(String)
    }

    /// Whether the alert server has this device's alerts. While it does, it sends the notifications
    /// and the app doesn't evaluate alerts itself, so nothing arrives twice.
    var pushState: PushState = .off {
        didSet {
            guard oldValue == .on, pushState != .on else { return }
            // The app takes over again: start from the next price, not one from before.
            for index in alerts.indices { alerts[index].lastPrice = nil }
        }
    }
    @ObservationIgnored var lastSynced: [String]?
    @ObservationIgnored var saveScheduled = false
    /// Supplies upcoming earnings and ex-dividend dates for reminder alerts.
    @ObservationIgnored var eventDatesProvider: ((String) async -> (earnings: Date?, dividend: Date?))?
    @ObservationIgnored var dailyCloses: [String: (points: [PricePoint], fetched: Date)] = [:]
    @ObservationIgnored var eventDates: [String: (earnings: Date?, dividend: Date?, fetched: Date)] = [:]

    // MARK: Live prices

    static let exchangeKey = "exchange.symbols"
    /// When the live stream last delivered a price for each symbol.
    @ObservationIgnored var lastTick: [String: Date] = [:]
    @ObservationIgnored var lastExchangeTick: [String: Date] = [:]
    /// Crypto pairs priced by the exchange feed. Their alerts only ever compare exchange prices:
    /// Yahoo quotes the same coin tens of dollars apart, which would look like a crossing.
    @ObservationIgnored var exchangeSymbols = Set(UserDefaults.standard.stringArray(forKey: AppStore.exchangeKey) ?? [])

    init() {
        watchlists = Self.loadWatchlists()
        activeListID = UserDefaults.standard.string(forKey: Self.activeKey) ?? Watchlist.defaultID
        NotificationCenter.default.addObserver(forName: Notification.Name("StockWidgetDataRestored"), object: nil, queue: .main) { _ in
            Task { @MainActor in AppStore.shared.reloadFromDisk() }
        }
        alerts = UserDefaults.standard.data(forKey: Self.alertsKey)
            .flatMap { try? JSONDecoder().decode([AlertRule].self, from: $0) } ?? []
        // The last prices, so the list isn't dashes until Yahoo answers.
        if let cached = QuoteCache.load() {
            quotes = cached.quotes
            lastUpdated = cached.saved
        }
    }

    /// Reloads everything kept in preferences, after a backup was restored.
    func reloadFromDisk() {
        watchlists = Self.loadWatchlists()
        activeListID = UserDefaults.standard.string(forKey: Self.activeKey) ?? watchlists[0].id
        alerts = UserDefaults.standard.data(forKey: Self.alertsKey)
            .flatMap { try? JSONDecoder().decode([AlertRule].self, from: $0) } ?? []
        selection = nil
        LedgerStore.shared.reloadFromDisk()
        Task { await refresh(force: true) }
    }
}
