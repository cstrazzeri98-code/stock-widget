import Foundation

/// The price a symbol's year-to-date change is measured from: its last close of the previous year.
struct YTDBase: Codable, Equatable {
    var close: Double
    /// The year the close starts, on the symbol's own exchange.
    var year: Int
    /// The exchange's time zone, so the year turns over when it does there, not on this phone.
    var zone: String?
    /// From the crypto exchange's own candles rather than Yahoo, to match the exchange's live price.
    var fromExchange = false

    var isCurrent: Bool { year == MarketYear.current(in: zone) }

    private static let key = "ytd.bases.v2"

    static func load() -> [String: YTDBase] {
        // The first version kept one year for every symbol.
        UserDefaults.standard.removeObject(forKey: "ytd.bases")
        UserDefaults.standard.removeObject(forKey: "ytd.year")
        guard let data = UserDefaults.standard.data(forKey: key) else { return [:] }
        return (try? JSONDecoder().decode([String: YTDBase].self, from: data)) ?? [:]
    }

    static func save(_ bases: [String: YTDBase]) {
        if let data = try? JSONEncoder().encode(bases) { UserDefaults.standard.set(data, forKey: key) }
    }
}

/// Year-to-date change.
extension AppStore {
    /// The change since the end of last year, in the quote's currency and in percent.
    func ytd(_ symbol: String) -> (change: Double, percent: Double)? {
        ytd(symbol, price: quotes[symbol]?.price)
    }

    /// The same, against a price the caller holds (the detail page's own quote).
    func ytd(_ symbol: String, price: Double?) -> (change: Double, percent: Double)? {
        guard let base = ytdBases[symbol], base.close > 0, base.isCurrent, let price else { return nil }
        let change = price - base.close
        return (change, change / base.close * 100)
    }

    /// Fetches the year-start close of any of these symbols that has none for the current year.
    func loadYTD(_ symbols: [String]) async {
        let onExchange = exchangeSymbols
        let missing = symbols.uniqued().filter { symbol in
            guard let base = ytdBases[symbol], base.isCurrent else { return true }
            // Crypto the exchange prices should be measured from the exchange's close; ask it once.
            return onExchange.contains(symbol) && !base.fromExchange && !ytdExchangeTried.contains(symbol)
        }
        guard !missing.isEmpty else { return }
        ytdExchangeTried.formUnion(onExchange.intersection(missing))
        let client = client
        let found = await YahooClient.limited(missing) { symbol -> YTDBase? in
            if onExchange.contains(symbol), let start = await ExchangeStream.yearStartClose(symbol) {
                return YTDBase(close: start.close, year: start.year, zone: "UTC", fromExchange: true)
            }
            guard let start = try? await client.yearStart(symbol) else { return nil }
            return YTDBase(close: start.close, year: start.year, zone: start.zone)
        }
        var bases = ytdBases
        for (symbol, base) in found {
            guard let base else { continue }
            // A Yahoo answer never replaces a base that already came from the exchange.
            if let old = bases[symbol], old.isCurrent, old.fromExchange, !base.fromExchange { continue }
            bases[symbol] = base
        }
        if bases != ytdBases { ytdBases = bases }
    }
}
