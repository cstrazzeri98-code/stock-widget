import ActivityKit
import Foundation

/// The live price shown on the Lock Screen and in the Dynamic Island.
/// The alert server sends the same content state as JSON, so field names and types are part of
/// its contract: keep them in step with server/live.js.
struct TickerAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var price: Double
        var change: Double?
        var changePercent: Double?
        /// Seconds since 1970, so the server can write it as a plain number.
        var updated: Double

        var updatedDate: Date { Date(timeIntervalSince1970: updated) }
    }

    var symbol: String
    var name: String
    /// Where the price comes from, as the watchlist shows it ("Coinbase" or "Yahoo · NasdaqGS").
    var source: String
    /// Where the price shows. iOS always gives a Live Activity both places, so the other one is left empty.
    var display: Display = .both

    enum Display: String, Codable, CaseIterable, Identifiable {
        case both, lockScreen, island
        var id: String { rawValue }
        var title: String {
            switch self {
            case .both: "Both"
            case .lockScreen: "Lock Screen"
            case .island: "Dynamic Island"
            }
        }
        var onLockScreen: Bool { self != .island }
        var inIsland: Bool { self != .lockScreen }
    }
}
