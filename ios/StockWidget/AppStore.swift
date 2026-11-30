import Foundation
import Observation
import WidgetKit

@MainActor
@Observable
final class AppStore {
    static let shared = AppStore()
    static let indices = ["^GSPC", "^IXIC", "^DJI"]
    private static let alertsKey = "alerts.rules"
    private static let exchangeKey = "exchange.symbols"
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

    /// Kept in the app group so the home-screen widgets follow the same list.
    var symbols: [String] {
        didSet {
            SharedDefaults.symbols = symbols
            WidgetCenter.shared.reloadAllTimelines()
        }
    }
    enum Tab: Hashable {
        case watchlist, portfolio, markets, news, more
    }

    var tab: Tab = .watchlist

    /// Shows a stock's detail page from anywhere in the app.
    func open(_ symbol: String) {
        selection = symbol
        tab = .watchlist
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
    @ObservationIgnored private var lastSynced: [String]?

    var quotes: [String: Quote] = [:]
    var selection: String?
    var isRefreshing = false
    var lastError: String?
    var lastUpdated: Date?

    private let client = YahooClient()
    /// When the live stream last delivered a price for each symbol.
    @ObservationIgnored private var lastTick: [String: Date] = [:]
    @ObservationIgnored private var lastExchangeTick: [String: Date] = [:]
    @ObservationIgnored private var saveScheduled = false
    /// Crypto pairs priced by the exchange feed. Their alerts only ever compare exchange prices:
    /// Yahoo quotes the same coin tens of dollars apart, which would look like a crossing.
    @ObservationIgnored private var exchangeSymbols = Set(UserDefaults.standard.stringArray(forKey: exchangeKey) ?? [])

    init() {
        symbols = SharedDefaults.symbols
        alerts = UserDefaults.standard.data(forKey: Self.alertsKey)
            .flatMap { try? JSONDecoder().decode([AlertRule].self, from: $0) } ?? []
    }

    func refresh() async {
        guard !isRefreshing else { return }
        isRefreshing = true
        defer { isRefreshing = false }
        let wanted = symbols + Self.indices
        let client = client
        var failure: String?
        await withTaskGroup(of: (String, Result<Quote, Error>).self) { group in
            for symbol in wanted {
                group.addTask {
                    do { return (symbol, .success(try await client.quote(symbol))) }
                    catch { return (symbol, .failure(error)) }
                }
            }
            for await (symbol, result) in group {
                switch result {
                case .success(let quote): store(quote)
                case .failure(let error):
                    if !(error is CancellationError) { failure = error.localizedDescription }
                }
            }
        }
        lastError = failure
        if failure == nil { lastUpdated = .now }
    }

    // MARK: Alerts

    func saveAlerts() {
        saveScheduled = false
        if let data = try? JSONEncoder().encode(alerts) { UserDefaults.standard.set(data, forKey: Self.alertsKey) }
        Task { await syncPush() }
    }

    /// Sends the alerts to the alert server, if one is set up. Skipped when nothing changed.
    func syncPush(force: Bool = false) async {
        guard PushServer.hasSettings else {
            pushState = .off
            return
        }
        let fingerprint = alerts.map { "\($0.id)|\($0.symbol)|\($0.low)|\($0.high)|\($0.step)|\($0.repeats)|\($0.enabled)" }
        if !force, pushState == .on, fingerprint == lastSynced { return }
        do {
            let spent = Set(try await PushServer.sync(alerts))
            lastSynced = fingerprint
            for index in alerts.indices where spent.contains(alerts[index].id) && alerts[index].enabled {
                alerts[index].enabled = false
            }
            pushState = .on
        } catch {
            pushState = .failed(error.localizedDescription)
        }
    }

    /// A one-shot alert fired on the server; switch it off here too.
    func markSpent(_ id: UUID) {
        if let index = alerts.firstIndex(where: { $0.id == id }) { alerts[index].enabled = false }
    }

    /// Runs for as long as the app is in the foreground: a slow poll that backs up the live stream.
    func monitorAlerts() async {
        while !Task.isCancelled {
            await checkAlerts()
            try? await Task.sleep(for: Self.alertInterval)
        }
    }

    /// Fetches the latest price of every stock with an active alert and notifies on crossings.
    /// Also what the background refresh runs while the app is closed.
    func checkAlerts() async {
        let wanted = Set(alerts.filter(\.enabled).map(\.symbol))
        guard !wanted.isEmpty else { return }
        for symbol in wanted.intersection(exchangeSymbols) {
            if let price = await ExchangeStream.price(symbol) { tick(symbol, price, fromExchange: true) }
        }
        let others = wanted.subtracting(exchangeSymbols)
        guard !others.isEmpty else { return }
        for (_, quote) in await client.quotes(Array(others)) { store(quote) }
    }

    /// Every symbol on screen or with an alert, as one stable string; the stream restarts when it changes.
    var streamKey: String {
        var wanted = Set(symbols + Self.indices + alerts.filter(\.enabled).map(\.symbol))
        if let selection { wanted.insert(selection) }
        return wanted.sorted().joined(separator: ",")
    }

    /// Keeps the live price streams open, reconnecting if they drop. Runs while the app is in the
    /// foreground. Crypto that Coinbase trades comes from its trade feed; everything else from Yahoo.
    func streamPrices(_ key: String) async {
        let wanted = key.split(separator: ",").map(String.init)
        guard !wanted.isEmpty else { return }
        let crypto = await ExchangeStream.supported(wanted)
        if !crypto.isEmpty, !exchangeSymbols.isSuperset(of: crypto) {
            exchangeSymbols.formUnion(crypto)
            UserDefaults.standard.set(Array(exchangeSymbols), forKey: Self.exchangeKey)
        }
        await withTaskGroup(of: Void.self) { group in
            group.addTask {
                await Self.keepOpen { try await PriceStream.run(symbols: wanted) { symbol, price in
                    AppStore.shared.tick(symbol, price, fromExchange: false)
                } }
            }
            if !crypto.isEmpty {
                group.addTask {
                    await Self.keepOpen { try await ExchangeStream.run(symbols: crypto) { symbol, price in
                        AppStore.shared.tick(symbol, price, fromExchange: true)
                    } }
                }
            }
        }
    }

    private nonisolated static func keepOpen(_ connect: @escaping () async throws -> Void) async {
        while !Task.isCancelled {
            try? await connect()
            try? await Task.sleep(for: .seconds(2))
        }
    }

    private func tick(_ symbol: String, _ price: Double, fromExchange: Bool) {
        let now = Date.now
        if fromExchange {
            lastExchangeTick[symbol] = now
        } else if let last = lastExchangeTick[symbol], now.timeIntervalSince(last) < 30 {
            // Two feeds quote slightly different prices; mixing them would fake crossings.
            return
        }
        lastTick[symbol] = now
        if quotes[symbol]?.price != price { quotes[symbol]?.price = price }
        if fromExchange || !exchangeSymbols.contains(symbol) { evaluate(symbol, price) }
    }

    /// Saves a polled quote. While the stream is live for that stock its price wins, because a
    /// polled price can be a few seconds older and would look like a crossing in the wrong direction.
    private func store(_ quote: Quote) {
        var quote = quote
        if let last = lastTick[quote.symbol], Date.now.timeIntervalSince(last) < 30,
           let live = quotes[quote.symbol]?.price {
            quote.price = live
        }
        quotes[quote.symbol] = quote
        if let price = quote.price, !exchangeSymbols.contains(quote.symbol) { evaluate(quote.symbol, price) }
    }

    private func evaluate(_ symbol: String, _ price: Double) {
        guard pushState != .on else { return }
        for index in alerts.indices where alerts[index].symbol == symbol {
            var rule = alerts[index]
            if let hit = rule.check(price: price) { Notifier.shared.post(hit) }
            if rule != alerts[index] { alerts[index] = rule }
        }
    }

    func addAlert(_ rule: AlertRule) {
        var rule = rule
        rule.lastPrice = quotes[rule.symbol]?.price
        alerts.append(rule)
    }

    func add(_ result: SearchResult) {
        guard !symbols.contains(result.symbol) else { return }
        symbols.append(result.symbol)
        Task {
            if let quote = try? await client.quote(result.symbol) { store(quote) }
        }
    }

    func remove(at offsets: IndexSet) {
        let removed = offsets.map { symbols[$0] }
        symbols.remove(atOffsets: offsets)
        if let selection, removed.contains(selection) { self.selection = nil }
    }

    func move(from source: IndexSet, to destination: Int) {
        symbols.move(fromOffsets: source, toOffset: destination)
    }

    func detail(_ symbol: String, range: ChartRange) async throws -> Quote {
        try await client.quote(symbol, range: range)
    }

    func search(_ query: String) async throws -> [SearchResult] { try await client.search(query) }
    func news(_ symbol: String) async throws -> [NewsItem] { try await client.news(symbol) }
}
