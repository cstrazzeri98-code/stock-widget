import SwiftUI
import Charts

/// State the app and its widgets both read, stored in the app group.
enum SharedDefaults {
    static let group = "group.io.github.sebytzr16.stockwidget"
    static let defaultSymbols = ["AAPL", "MSFT", "NVDA", "GOOGL", "AMZN", "TSLA", "BTC-USD"]
    private static let symbolsKey = "watchlist.symbols"

    private static var store: UserDefaults { UserDefaults(suiteName: group) ?? .standard }

    static var symbols: [String] {
        get { store.stringArray(forKey: symbolsKey) ?? defaultSymbols }
        set { store.set(newValue, forKey: symbolsKey) }
    }
}

enum DeepLink {
    static func url(for symbol: String) -> URL {
        var components = URLComponents()
        components.scheme = "stockwidget"
        components.host = "stock"
        components.queryItems = [URLQueryItem(name: "symbol", value: symbol)]
        return components.url ?? URL(string: "stockwidget://stock")!
    }

    static func symbol(from url: URL) -> String? {
        guard url.scheme == "stockwidget" else { return nil }
        let value = URLComponents(url: url, resolvingAgainstBaseURL: false)?
            .queryItems?.first { $0.name == "symbol" }?.value
        return value.flatMap { $0.isEmpty ? nil : $0 }
    }
}

struct Sparkline: View {
    let points: [PricePoint]
    let baseline: Double?
    let color: Color
    var lineWidth: CGFloat = 1.5
    var filled = false

    var body: some View {
        let values = points.map(\.close) + (baseline.map { [$0] } ?? [])
        let low = values.min() ?? 0, high = values.max() ?? 1
        Chart {
            ForEach(Array(points.enumerated()), id: \.offset) { index, point in
                LineMark(x: .value("i", index), y: .value("p", point.close))
                    .foregroundStyle(color)
                    .lineStyle(StrokeStyle(lineWidth: lineWidth, lineJoin: .round))
                if filled {
                    AreaMark(x: .value("i", index), yStart: .value("low", low), yEnd: .value("p", point.close))
                        .foregroundStyle(.linearGradient(colors: [color.opacity(0.25), color.opacity(0)],
                                                         startPoint: .top, endPoint: .bottom))
                }
            }
            if let baseline {
                RuleMark(y: .value("prev", baseline))
                    .foregroundStyle(.secondary.opacity(0.5))
                    .lineStyle(StrokeStyle(lineWidth: 0.5, dash: [2, 2]))
            }
        }
        .chartXAxis(.hidden)
        .chartYAxis(.hidden)
        .chartYScale(domain: low...(high > low ? high : low + 1))
    }
}

extension Color {
    static func trend(_ change: Double?) -> Color {
        guard let change, change != 0 else { return .secondary }
        return change > 0 ? .green : .red
    }
}
