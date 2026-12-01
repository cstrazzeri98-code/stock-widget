import Foundation

struct PricePoint: Identifiable, Hashable, Codable {
    let time: Date
    var close: Double
    var open: Double? = nil
    var high: Double? = nil
    var low: Double? = nil
    var volume: Double? = nil
    var id: Date { time }
}

struct Quote: Hashable, Codable {
    var symbol: String
    var name: String
    var currency: String
    var exchange: String
    var price: Double?
    var previousClose: Double?
    var open: Double?
    var dayHigh: Double?
    var dayLow: Double?
    var volume: Double?
    var yearHigh: Double?
    var yearLow: Double?
    var points: [PricePoint]
    /// The exchange's time zone (an IANA name), for deciding which year it is there.
    var timeZone: String? = nil

    var change: Double? {
        guard let price, let previousClose else { return nil }
        return price - previousClose
    }

    var changePercent: Double? {
        guard let change, let previousClose, previousClose != 0 else { return nil }
        return change / previousClose * 100
    }
}

struct SearchResult: Identifiable, Hashable {
    let symbol: String
    let name: String
    let exchange: String
    let type: String
    var id: String { symbol }
}

struct NewsItem: Identifiable, Hashable {
    let id: String
    let title: String
    let publisher: String
    let link: URL
    let time: Date
}

enum ChartRange: String, CaseIterable, Identifiable {
    case day = "1D", week = "5D", month = "1M", halfYear = "6M", year = "1Y", fiveYears = "5Y"
    var id: String { rawValue }

    var query: (range: String, interval: String) {
        switch self {
        case .day: ("1d", "5m")
        case .week: ("5d", "30m")
        case .month: ("1mo", "1d")
        case .halfYear: ("6mo", "1d")
        case .year: ("1y", "1d")
        case .fiveYears: ("5y", "1wk")
        }
    }
}

enum Format {
    static func price(_ value: Double?) -> String {
        guard let value else { return "–" }
        let digits = abs(value) < 1 ? 4 : 2
        return value.formatted(.number.precision(.fractionLength(digits)))
    }

    /// An alert level: no forced decimals, so 60000 reads "60,000".
    static func level(_ value: Double) -> String {
        value.formatted(.number.precision(.fractionLength(0...4)))
    }

    static func signed(_ value: Double?) -> String {
        guard let value else { return "–" }
        let digits = abs(value) < 1 ? 4 : 2
        return value.formatted(.number.precision(.fractionLength(digits)).sign(strategy: .always()))
    }

    static func percent(_ value: Double?) -> String {
        guard let value else { return "–" }
        return value.formatted(.number.precision(.fractionLength(2)).sign(strategy: .always())) + "%"
    }

    /// A signed change in the quote's currency, "+$12.34". Indices are in points, and Yahoo's
    /// lower-case codes (GBp, ZAc) are minor units, so those get a plain signed number.
    static func signedMoney(_ value: Double?, currency: String, symbol: String) -> String {
        guard let value else { return "–" }
        guard !symbol.hasPrefix("^"), currency.count == 3, currency == currency.uppercased() else { return signed(value) }
        let digits = abs(value) < 1 ? 4 : 2
        return value.formatted(.currency(code: currency).precision(.fractionLength(digits)).sign(strategy: .always()))
    }

    static func compact(_ value: Double?) -> String {
        guard let value else { return "–" }
        return value.formatted(.number.notation(.compactName).precision(.fractionLength(0...2)))
    }
}

/// Which year it is on an exchange. A year-to-date change turns over when the exchange's year
/// does, which near New Year is not when this device's does.
enum MarketYear {
    static func current(in zone: String?, at date: Date = .now) -> Int {
        var calendar = Calendar(identifier: .gregorian)
        if let zone, let timeZone = TimeZone(identifier: zone) { calendar.timeZone = timeZone }
        return calendar.component(.year, from: date)
    }
}

extension Array where Element: Hashable {
    /// The elements in order, without repeats.
    func uniqued() -> [Element] {
        var seen = Set<Element>()
        return filter { seen.insert($0).inserted }
    }
}
