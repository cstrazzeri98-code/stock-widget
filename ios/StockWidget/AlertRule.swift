import Foundation

/// A price alert: one target price, or a ladder of levels every `step` between `low` and `high`.
/// It fires when the price crosses a level in either direction.
struct AlertRule: Codable, Identifiable, Hashable {
    var id = UUID()
    var symbol: String
    /// The target for a single alert; the first level of a ladder.
    var low: Double
    var high: Double
    /// 0 for a single alert.
    var step: Double
    /// Single alerts only: keep firing on later crossings instead of switching off.
    var repeats: Bool
    var enabled = true
    var lastPrice: Double?
    var lastLevel: Double?
    var lastFired: Date?

    static let maxLevels = 2000
    /// The same level won't fire twice within this time, so a price hovering on it doesn't spam.
    static let quietPeriod: TimeInterval = 300

    static func single(_ symbol: String, target: Double, repeats: Bool) -> AlertRule {
        AlertRule(symbol: symbol, low: target, high: target, step: 0, repeats: repeats)
    }

    static func ladder(_ symbol: String, from: Double, to: Double, step: Double) -> AlertRule {
        AlertRule(symbol: symbol, low: from, high: to, step: step, repeats: true)
    }

    var isLadder: Bool { step > 0 && high > low }

    var levelCount: Int {
        isLadder ? Int(((high - low) / step + 1e-9).rounded(.down)) + 1 : 1
    }

    struct Hit: Equatable {
        let symbol: String
        let level: Double
        let rising: Bool
        let price: Double
    }

    /// Records `price` and returns the level it crossed since the last check, if any.
    /// When one move crosses several ladder levels, the furthest one is reported.
    mutating func check(price: Double, now: Date = .now) -> Hit? {
        guard enabled else {
            lastPrice = nil
            return nil
        }
        guard let last = lastPrice else {
            lastPrice = price
            return nil
        }
        lastPrice = price
        guard price != last else { return nil }
        let rising = price > last
        var level: Double?
        if isLadder {
            if rising {
                let k = ((min(price, high) - low) / step + 1e-9).rounded(.down)
                let candidate = low + k * step
                if k >= 0, candidate > last, candidate <= price { level = candidate }
            } else {
                let k = ((max(price, low) - low) / step - 1e-9).rounded(.up)
                let candidate = low + k * step
                if candidate <= high + step * 1e-9, candidate < last, candidate >= price { level = candidate }
            }
        } else if rising ? (last < low && low <= price) : (price <= low && low < last) {
            level = low
        }
        guard let level else { return nil }
        if let lastLevel, let lastFired, lastLevel == level, now.timeIntervalSince(lastFired) < Self.quietPeriod {
            return nil
        }
        lastLevel = level
        lastFired = now
        if !isLadder && !repeats { enabled = false }
        return Hit(symbol: symbol, level: level, rising: rising, price: price)
    }
}
