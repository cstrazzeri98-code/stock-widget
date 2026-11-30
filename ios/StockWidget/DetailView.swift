import SwiftUI
import Charts

struct DetailView: View {
    let symbol: String
    @Environment(AppStore.self) private var store
    @State private var range: ChartRange = .day
    @State private var quote: Quote?
    @State private var news: [NewsItem] = []
    @State private var error: String?
    @State private var width: CGFloat = 0
    @State private var addingAlert = false

    /// Wide enough to put the chart and the figures side by side (iPhone Duo open, iPad).
    private var isWide: Bool { width >= 620 }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                header
                if isWide {
                    HStack(alignment: .top, spacing: 24) {
                        chartBlock.frame(maxWidth: .infinity)
                        stats(columns: 1).frame(width: 220)
                    }
                } else {
                    chartBlock
                    stats(columns: 2)
                }
                newsBlock
            }
            .padding()
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        .navigationTitle(symbol)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button("Add alert", systemImage: "bell.badge") { addingAlert = true }
            }
        }
        .sheet(isPresented: $addingAlert) { AlertEditor(symbol: symbol) }
        .task(id: range) { await load() }
        .task {
            news = (try? await store.news(symbol)) ?? []
        }
        .refreshable { await load() }
    }

    private var shown: Quote? { quote ?? (range == .day ? store.quotes[symbol] : nil) }

    private var header: some View {
        let live = store.quotes[symbol] ?? quote
        return VStack(alignment: .leading, spacing: 4) {
            Text(live?.name ?? symbol)
                .font(.title3.weight(.semibold))
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(Format.price(live?.price))
                    .font(.system(.largeTitle, design: .rounded).weight(.bold).monospacedDigit())
                Text(live?.currency ?? "")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
            Text("\(Format.signed(live?.change)) (\(Format.percent(live?.changePercent))) today")
                .font(.subheadline.weight(.medium).monospacedDigit())
                .foregroundStyle(Color.trend(live?.change))
            if let exchange = live?.exchange, !exchange.isEmpty {
                Text(exchange).font(.caption).foregroundStyle(.secondary)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var chartBlock: some View {
        VStack(spacing: 12) {
            Group {
                if let shown, shown.points.count > 1 {
                    PriceChart(quote: shown, range: range)
                } else if let error {
                    ContentUnavailableView("Couldn't load chart", systemImage: "wifi.slash", description: Text(error))
                } else {
                    ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            }
            .frame(height: isWide ? 300 : 240)
            Picker("Range", selection: $range) {
                ForEach(ChartRange.allCases) { Text($0.rawValue).tag($0) }
            }
            .pickerStyle(.segmented)
        }
    }

    private func stats(columns: Int) -> some View {
        let q = store.quotes[symbol] ?? quote
        let items: [(String, String)] = [
            ("Open", Format.price(q?.open)),
            ("Prev close", Format.price(q?.previousClose)),
            ("Day high", Format.price(q?.dayHigh)),
            ("Day low", Format.price(q?.dayLow)),
            ("52w high", Format.price(q?.yearHigh)),
            ("52w low", Format.price(q?.yearLow)),
            ("Volume", Format.compact(q?.volume)),
        ]
        return LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 24), count: columns), spacing: 0) {
            ForEach(items, id: \.0) { item in
                VStack(spacing: 0) {
                    LabeledContent(item.0) {
                        Text(item.1).monospacedDigit().foregroundStyle(.primary)
                    }
                    .font(.subheadline)
                    .padding(.vertical, 9)
                    Divider()
                }
            }
        }
    }

    @ViewBuilder private var newsBlock: some View {
        if !news.isEmpty {
            VStack(alignment: .leading, spacing: 0) {
                Text("News").font(.headline).padding(.bottom, 4)
                let columns = Array(repeating: GridItem(.flexible(), spacing: 24, alignment: .top), count: isWide ? 2 : 1)
                LazyVGrid(columns: columns, alignment: .leading, spacing: 0) {
                    ForEach(news) { item in
                        Link(destination: item.link) {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(item.title)
                                    .font(.subheadline.weight(.medium))
                                    .foregroundStyle(.primary)
                                    .multilineTextAlignment(.leading)
                                Text("\(item.publisher) · \(item.time.formatted(.relative(presentation: .named)))")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.vertical, 10)
                        }
                    }
                }
            }
        }
    }

    private func load() async {
        do {
            let loaded = try await store.detail(symbol, range: range)
            quote = loaded
            error = nil
        } catch is CancellationError {
        } catch {
            quote = nil
            self.error = error.localizedDescription
        }
    }
}

private struct PriceChart: View {
    let quote: Quote
    let range: ChartRange
    @State private var selected: Date?

    private var color: Color {
        guard let first = quote.previousClose ?? quote.points.first?.close, let last = quote.points.last?.close else { return .secondary }
        return last >= first ? .green : .red
    }

    private var picked: PricePoint? {
        guard let selected else { return nil }
        return quote.points.min { abs($0.time.timeIntervalSince(selected)) < abs($1.time.timeIntervalSince(selected)) }
    }

    var body: some View {
        let baseline = range == .day ? quote.previousClose : nil
        let values = quote.points.map(\.close) + (baseline.map { [$0] } ?? [])
        let low = values.min() ?? 0, high = values.max() ?? 1
        let pad = max((high - low) * 0.06, high * 0.0005)
        Chart {
            ForEach(quote.points) { point in
                LineMark(x: .value("Time", point.time), y: .value("Price", point.close))
                    .foregroundStyle(color)
                    .lineStyle(StrokeStyle(lineWidth: 2, lineJoin: .round))
                AreaMark(x: .value("Time", point.time), yStart: .value("Low", low - pad), yEnd: .value("Price", point.close))
                    .foregroundStyle(.linearGradient(colors: [color.opacity(0.25), color.opacity(0)], startPoint: .top, endPoint: .bottom))
            }
            if let baseline {
                RuleMark(y: .value("Previous close", baseline))
                    .foregroundStyle(.secondary)
                    .lineStyle(StrokeStyle(lineWidth: 1, dash: [4, 4]))
            }
            if let picked {
                RuleMark(x: .value("Time", picked.time))
                    .foregroundStyle(.secondary)
                    .annotation(position: .top, overflowResolution: .init(x: .fit(to: .chart), y: .disabled)) {
                        VStack(spacing: 0) {
                            Text(Format.price(picked.close)).font(.caption.weight(.semibold).monospacedDigit())
                            Text(picked.time.formatted(range == .day || range == .week
                                                       ? .dateTime.month(.abbreviated).day().hour().minute()
                                                       : .dateTime.year().month(.abbreviated).day()))
                                .font(.caption2).foregroundStyle(.secondary)
                        }
                        .padding(.horizontal, 6).padding(.vertical, 3)
                        .background(.background.secondary, in: .rect(cornerRadius: 6))
                    }
                PointMark(x: .value("Time", picked.time), y: .value("Price", picked.close))
                    .foregroundStyle(color)
            }
        }
        .chartYScale(domain: (low - pad)...(high + pad))
        .chartXSelection(value: $selected)
        .chartXAxis { AxisMarks(values: .automatic(desiredCount: 4)) }
        .accessibilityLabel("\(quote.symbol) price chart, \(range.rawValue)")
    }
}
