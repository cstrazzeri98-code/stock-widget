import SwiftUI
import Charts

/// The candle size of the full-screen chart.
enum CandleInterval: String, CaseIterable, Identifiable {
    case m1 = "1m", m5 = "5m", m15 = "15m", m30 = "30m", h1 = "1H", h4 = "4H", h8 = "8H", day = "D", week = "W", month = "M"
    var id: String { rawValue }

    /// What to ask Yahoo for, and how many of its bars make one candle.
    /// Yahoo has no 4- or 8-hour bars, so those are built from hourly ones.
    var request: (range: String, interval: String, group: Int) {
        switch self {
        case .m1: ("1d", "1m", 1)
        case .m5: ("5d", "5m", 1)
        case .m15: ("1mo", "15m", 1)
        case .m30: ("1mo", "30m", 1)
        case .h1: ("3mo", "1h", 1)
        case .h4: ("6mo", "1h", 4)
        case .h8: ("1y", "1h", 8)
        case .day: ("2y", "1d", 1)
        case .week: ("10y", "1wk", 1)
        case .month: ("max", "1mo", 1)
        }
    }

    var isIntraday: Bool { self != .day && self != .week && self != .month }

    var labelFormat: Date.FormatStyle {
        switch self {
        case .m1: .dateTime.hour().minute()
        // These span several days, so the label says which day.
        case .m5, .m15, .m30: .dateTime.weekday(.abbreviated).hour().minute()
        case .h1, .h4, .h8: .dateTime.month(.abbreviated).day().hour()
        case .day, .week: .dateTime.month(.abbreviated).day()
        case .month: .dateTime.month(.abbreviated).year(.twoDigits)
        }
    }

    var detailFormat: Date.FormatStyle {
        isIntraday ? .dateTime.month(.abbreviated).day().hour().minute() : .dateTime.year().month(.abbreviated).day()
    }
}

enum Candles {
    static let limit = 600

    /// Merges every `size` consecutive bars of the same day into one candle.
    static func grouped(_ bars: [PricePoint], by size: Int, calendar: Calendar = .current) -> [PricePoint] {
        guard size > 1 else { return bars }
        var result: [PricePoint] = []
        var count = 0
        var day: Date?
        for bar in bars {
            let barDay = calendar.startOfDay(for: bar.time)
            if count == 0 || count == size || barDay != day {
                result.append(PricePoint(time: bar.time, close: bar.close, open: bar.open ?? bar.close,
                                         high: bar.high ?? bar.close, low: bar.low ?? bar.close))
                count = 1
                day = barDay
            } else {
                var candle = result[result.count - 1]
                candle.close = bar.close
                candle.high = max(candle.high ?? bar.close, bar.high ?? bar.close)
                candle.low = min(candle.low ?? bar.close, bar.low ?? bar.close)
                result[result.count - 1] = candle
                count += 1
            }
        }
        return result
    }
}

extension YahooClient {
    /// Candles for the full-screen chart, oldest first, at most `Candles.limit` of them.
    func candles(_ symbol: String, _ interval: CandleInterval) async throws -> [PricePoint] {
        let request = interval.request
        let json = try await get("v8/finance/chart/\(enc(symbol))?range=\(request.range)&interval=\(request.interval)&includePrePost=false")
        let bars = try Self.parseChart(json, range: .year).points
        return Array(Candles.grouped(bars, by: request.group).suffix(Candles.limit))
    }
}

/// A full-screen candlestick chart: pick the candle size, drag to scroll back, pinch to zoom,
/// press and drag to read a candle. The last candle follows the live price.
struct ExpandedChartView: View {
    let symbol: String
    @Environment(AppStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @AppStorage("chart.interval") private var intervalName = CandleInterval.m15.rawValue
    @State private var bars: [PricePoint] = []
    @State private var error: String?
    @State private var loading = true
    @State private var scrollX: Double = 0
    @State private var visible: Double = 70
    @State private var pinchStart: Double?
    @State private var selected: Double?

    private var interval: CandleInterval { CandleInterval(rawValue: intervalName) ?? .m15 }

    /// The loaded candles with the last one tracking the live price.
    private var candles: [PricePoint] {
        guard var last = bars.last, let price = store.quotes[symbol]?.price else { return bars }
        last.close = price
        last.high = max(last.high ?? price, price)
        last.low = min(last.low ?? price, price)
        return bars.dropLast() + [last]
    }

    var body: some View {
        let candles = candles
        VStack(spacing: 10) {
            header(candles)
            intervalPicker
            Group {
                if candles.count > 1 {
                    chart(candles)
                } else if loading {
                    ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    ContentUnavailableView("No candles", systemImage: "chart.bar.xaxis",
                                           description: Text(error ?? "Yahoo has no \(interval.rawValue) data for \(symbol)."))
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .padding()
        .task(id: intervalName) {
            loading = true
            bars = []
            selected = nil
            await load(resetScroll: true)
            // New candles keep arriving on short intervals.
            while interval.isIntraday, !Task.isCancelled {
                try? await Task.sleep(for: .seconds(30))
                await load(resetScroll: false)
            }
        }
    }

    private func header(_ candles: [PricePoint]) -> some View {
        let quote = store.quotes[symbol]
        let shown = picked(candles)?.point ?? candles.last
        return HStack(alignment: .firstTextBaseline, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Text(symbol).font(.headline)
                    Text(Format.price(quote?.price)).font(.title3.weight(.bold).monospacedDigit())
                    Text(Format.percent(quote?.changePercent))
                        .font(.subheadline.weight(.medium).monospacedDigit())
                        .foregroundStyle(Color.trend(quote?.change))
                }
                if let shown, let open = shown.open, let high = shown.high, let low = shown.low {
                    Text("O \(Format.price(open))  H \(Format.price(high))  L \(Format.price(low))  C \(Format.price(shown.close))  ·  \(shown.time.formatted(interval.detailFormat))")
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.6)
                }
            }
            Spacer(minLength: 0)
            Button("Close", systemImage: "xmark") { dismiss() }
                .labelStyle(.iconOnly)
                .buttonStyle(.bordered)
                .buttonBorderShape(.circle)
        }
    }

    private var intervalPicker: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(CandleInterval.allCases) { item in
                    Button(item.rawValue) { intervalName = item.rawValue }
                        .font(.subheadline.weight(.medium))
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(item == interval ? AnyShapeStyle(.tint) : AnyShapeStyle(.fill.tertiary), in: .capsule)
                        .foregroundStyle(item == interval ? AnyShapeStyle(.white) : AnyShapeStyle(.primary))
                        .accessibilityAddTraits(item == interval ? .isSelected : [])
                }
            }
        }
        .buttonStyle(.plain)
    }

    private func picked(_ candles: [PricePoint]) -> (index: Int, point: PricePoint)? {
        guard let selected, !candles.isEmpty else { return nil }
        let index = min(max(Int(selected.rounded()), 0), candles.count - 1)
        return (index, candles[index])
    }

    /// The price range of the candles on screen, so the chart rescales as it scrolls.
    private func priceRange(_ candles: [PricePoint]) -> ClosedRange<Double> {
        let first = min(max(Int(scrollX.rounded(.down)), 0), candles.count - 1)
        let last = min(max(Int((scrollX + visible).rounded(.up)), first), candles.count - 1)
        let window = candles[first...last]
        let low = window.map { $0.low ?? $0.close }.min() ?? 0
        let high = window.map { $0.high ?? $0.close }.max() ?? 1
        let pad = max((high - low) * 0.08, high * 0.0005)
        return (low - pad)...(high + pad)
    }

    private func chart(_ candles: [PricePoint]) -> some View {
        let range = priceRange(candles)
        let thinnest = (range.upperBound - range.lowerBound) * 0.002
        let stride = max((visible / 5).rounded(), 1)
        return Chart {
            ForEach(Array(candles.enumerated()), id: \.offset) { index, point in
                let x = Double(index)
                let open = point.open ?? point.close
                let up = point.close >= open
                RuleMark(x: .value("Candle", x), yStart: .value("Low", point.low ?? point.close),
                         yEnd: .value("High", point.high ?? point.close))
                    .foregroundStyle(up ? Color.green : Color.red)
                    .lineStyle(StrokeStyle(lineWidth: 1))
                // A candle that opened and closed at the same price still gets a visible body.
                RectangleMark(xStart: .value("Start", x - 0.35), xEnd: .value("End", x + 0.35),
                              yStart: .value("Open", min(open, point.close)),
                              yEnd: .value("Close", max(max(open, point.close), min(open, point.close) + thinnest)))
                    .foregroundStyle(up ? Color.green : Color.red)
            }
            if let last = candles.last {
                let up = last.close >= (last.open ?? last.close)
                RuleMark(y: .value("Last", last.close))
                    .foregroundStyle((up ? Color.green : Color.red).opacity(0.7))
                    .lineStyle(StrokeStyle(lineWidth: 0.5, dash: [3, 3]))
            }
            if let picked = picked(candles) {
                RuleMark(x: .value("Candle", Double(picked.index)))
                    .foregroundStyle(.secondary)
                    .lineStyle(StrokeStyle(lineWidth: 0.5))
            }
        }
        .chartXScale(domain: -0.5...(Double(candles.count) + 2.5))
        .chartYScale(domain: range)
        .chartScrollableAxes(.horizontal)
        .chartXVisibleDomain(length: visible)
        .chartScrollPosition(x: $scrollX)
        .chartXSelection(value: $selected)
        .chartXAxis {
            AxisMarks(values: .stride(by: stride)) { value in
                AxisGridLine()
                AxisValueLabel {
                    if let x = value.as(Double.self), x >= 0, Int(x) < candles.count {
                        Text(candles[Int(x)].time.formatted(interval.labelFormat))
                    }
                }
            }
        }
        .chartYAxis { AxisMarks(position: .trailing) }
        .simultaneousGesture(
            MagnifyGesture()
                .onChanged { value in
                    let start = pinchStart ?? visible
                    pinchStart = start
                    let center = scrollX + visible / 2
                    visible = min(max(start / value.magnification, 15), Double(max(candles.count, 15)))
                    scrollX = max(center - visible / 2, 0)
                }
                .onEnded { _ in pinchStart = nil }
        )
        .accessibilityLabel("\(symbol) candlestick chart, \(interval.rawValue) candles")
    }

    private func load(resetScroll: Bool) async {
        do {
            let loaded = try await YahooClient().candles(symbol, interval)
            guard !Task.isCancelled else { return }
            let grew = loaded.count - bars.count
            let atEnd = scrollX + visible >= Double(bars.count) - 1
            bars = loaded
            error = nil
            if resetScroll {
                visible = min(visible, Double(max(loaded.count, 15)))
                scrollX = max(Double(loaded.count) + 2 - visible, 0)
            } else if grew > 0, atEnd {
                scrollX += Double(grew)
            }
        } catch is CancellationError {
        } catch {
            if bars.isEmpty { self.error = error.localizedDescription }
        }
        loading = false
    }
}
