import SwiftUI
import Charts

struct WatchlistView: View {
    @Environment(AppStore.self) private var store
    @State private var query = ""
    @State private var results: [SearchResult] = []
    @State private var searchFailed = false
    @State private var showingAlerts = false

    var body: some View {
        @Bindable var store = store
        List(selection: $store.selection) {
            if query.isEmpty {
                Section {
                    IndexStrip()
                        .listRowInsets(EdgeInsets())
                        .listRowBackground(Color.clear)
                        .selectionDisabled()
                }
                Section {
                    ForEach(store.symbols, id: \.self) { symbol in
                        QuoteRow(symbol: symbol, quote: store.quotes[symbol])
                            .tag(symbol)
                    }
                    .onDelete { store.remove(at: $0) }
                    .onMove { store.move(from: $0, to: $1) }
                } footer: {
                    footer
                }
            } else {
                Section("Results") {
                    if results.isEmpty {
                        Text(searchFailed ? "Search failed. Check your connection." : "No matches")
                            .foregroundStyle(.secondary)
                            .selectionDisabled()
                    }
                    ForEach(results) { result in
                        SearchRow(result: result, added: store.symbols.contains(result.symbol)) {
                            store.add(result)
                        }
                        .selectionDisabled()
                    }
                }
            }
        }
        .navigationTitle("Watchlist")
        .searchable(text: $query, prompt: "Search stocks, ETFs, crypto")
        .autocorrectionDisabled()
        .textInputAutocapitalization(.characters)
        .refreshable { await store.refresh() }
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) { EditButton() }
            ToolbarItem(placement: .topBarTrailing) {
                Button("Alerts", systemImage: store.alerts.contains(where: \.enabled) ? "bell.badge" : "bell") {
                    showingAlerts = true
                }
            }
        }
        .sheet(isPresented: $showingAlerts) { AlertsView() }
        .task(id: query) {
            let text = query.trimmingCharacters(in: .whitespaces)
            guard !text.isEmpty else { results = []; return }
            try? await Task.sleep(for: .milliseconds(300))
            guard !Task.isCancelled else { return }
            do {
                results = try await store.search(text)
                searchFailed = false
            } catch is CancellationError {
            } catch {
                results = []
                searchFailed = true
            }
        }
    }

    @ViewBuilder private var footer: some View {
        if let error = store.lastError {
            Label(error, systemImage: "exclamationmark.triangle")
        } else if let updated = store.lastUpdated {
            Text("Updated \(updated.formatted(date: .omitted, time: .shortened)). Prices from Yahoo Finance and may be delayed.")
        }
    }
}

private struct IndexStrip: View {
    @Environment(AppStore.self) private var store
    private static let names = ["^GSPC": "S&P 500", "^IXIC": "Nasdaq", "^DJI": "Dow"]

    var body: some View {
        HStack(spacing: 8) {
            ForEach(AppStore.indices, id: \.self) { symbol in
                let quote = store.quotes[symbol]
                VStack(alignment: .leading, spacing: 2) {
                    Text(Self.names[symbol] ?? symbol)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    Text(Format.price(quote?.price))
                        .font(.subheadline.weight(.semibold).monospacedDigit())
                    Text(Format.percent(quote?.changePercent))
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(Color.trend(quote?.change))
                }
                .lineLimit(1)
                .minimumScaleFactor(0.7)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(10)
                .background(.fill.tertiary, in: .rect(cornerRadius: 12))
                .accessibilityElement(children: .combine)
            }
        }
    }
}

private struct QuoteRow: View {
    let symbol: String
    let quote: Quote?

    var body: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(symbol).font(.headline).lineLimit(1).minimumScaleFactor(0.75)
                Text(quote?.name ?? " ")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            Spacer(minLength: 8)
            if let quote, quote.points.count > 1 {
                Sparkline(points: quote.points, baseline: quote.previousClose, color: .trend(quote.change))
                    .frame(minWidth: 36, idealWidth: 64, maxWidth: 64, minHeight: 30, maxHeight: 30)
                    .accessibilityHidden(true)
            }
            VStack(alignment: .trailing, spacing: 2) {
                Text(Format.price(quote?.price))
                    .font(.body.weight(.medium).monospacedDigit())
                    .lineLimit(1)
                    .fixedSize()
                Text(Format.percent(quote?.changePercent))
                    .font(.caption.weight(.medium).monospacedDigit())
                    .foregroundStyle(Color.trend(quote?.change))
            }
            .frame(minWidth: 72, alignment: .trailing)
        }
        .padding(.vertical, 2)
    }
}

private struct SearchRow: View {
    let result: SearchResult
    let added: Bool
    let add: () -> Void

    var body: some View {
        HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text(result.symbol).font(.headline)
                Text(result.name).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                Text(result.exchange).font(.caption2).foregroundStyle(.tertiary)
            }
            Spacer()
            Button(action: add) {
                Image(systemName: added ? "checkmark.circle.fill" : "plus.circle")
                    .font(.title2)
            }
            .buttonStyle(.borderless)
            .disabled(added)
            .accessibilityLabel(added ? "Added" : "Add \(result.symbol)")
        }
    }
}
