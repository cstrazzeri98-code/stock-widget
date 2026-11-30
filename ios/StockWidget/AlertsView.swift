import SwiftUI

/// All price alerts, with a switch for each.
struct AlertsView: View {
    @Environment(AppStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var adding = false
    @State private var denied = false

    var body: some View {
        @Bindable var store = store
        NavigationStack {
            List {
                if denied {
                    Section {
                        Label("Notifications are turned off for Stock Widget. Turn them on in Settings to get alerts.",
                              systemImage: "bell.slash")
                        Button("Open Settings") {
                            if let url = URL(string: UIApplication.openNotificationSettingsURLString) {
                                UIApplication.shared.open(url)
                            }
                        }
                    }
                }
                Section {
                    ForEach($store.alerts) { $rule in
                        Toggle(isOn: $rule.enabled) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(rule.symbol).font(.headline)
                                Text(rule.summary).font(.caption).foregroundStyle(.secondary)
                            }
                        }
                    }
                    .onDelete { store.alerts.remove(atOffsets: $0) }
                } footer: {
                    Text("Prices stream live while the app is open, so alerts fire as the price moves. When it is closed, iOS only lets it check now and then, so alerts can arrive late.")
                }
            }
            .overlay {
                if store.alerts.isEmpty {
                    ContentUnavailableView("No alerts", systemImage: "bell",
                                           description: Text("Tap + to be notified when a price is crossed."))
                }
            }
            .navigationTitle("Alerts")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { Button("Done") { dismiss() } }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Add alert", systemImage: "plus") { adding = true }
                }
            }
            .sheet(isPresented: $adding) { AlertEditor(symbol: store.selection ?? store.symbols.first ?? "") }
            .task { denied = await Notifier.shared.isDenied() }
        }
    }
}

extension AlertRule {
    var summary: String {
        if isLadder {
            return "Every \(Format.level(step)) from \(Format.level(low)) to \(Format.level(high)) · \(levelCount) levels"
        }
        return "Crosses \(Format.level(low))" + (repeats ? " · repeats" : " · once")
    }
}

/// Creates one alert: a single price, or a ladder of evenly spaced prices.
struct AlertEditor: View {
    @Environment(AppStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var symbol: String
    @State private var isLadder = false
    @State private var target: Double?
    @State private var repeats = false
    @State private var from: Double?
    @State private var to: Double?
    @State private var step: Double?
    @State private var price: Double?

    init(symbol: String) {
        _symbol = State(initialValue: symbol)
    }

    private var cleanSymbol: String { symbol.trimmingCharacters(in: .whitespaces).uppercased() }

    private var rule: AlertRule? {
        guard !cleanSymbol.isEmpty else { return nil }
        if isLadder {
            guard let from, let to, let step, from > 0, to > from, step > 0 else { return nil }
            let rule = AlertRule.ladder(cleanSymbol, from: from, to: to, step: step)
            return rule.levelCount <= AlertRule.maxLevels ? rule : nil
        }
        guard let target, target > 0 else { return nil }
        return .single(cleanSymbol, target: target, repeats: repeats)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Symbol, for example BTC-USD", text: $symbol)
                        .textInputAutocapitalization(.characters)
                        .autocorrectionDisabled()
                    LabeledContent("Current price", value: Format.price(price))
                }
                Section {
                    Picker("Type", selection: $isLadder) {
                        Text("One price").tag(false)
                        Text("Every step").tag(true)
                    }
                    .pickerStyle(.segmented)
                    if isLadder {
                        field("From", "60000", $from)
                        field("To", "100000", $to)
                        field("Every", "500", $step)
                    } else {
                        field("Price", price.map { Format.level($0.rounded()) } ?? "0", $target)
                        Toggle("Repeat every time it crosses", isOn: $repeats)
                    }
                } footer: {
                    Text(footer)
                }
            }
            .navigationTitle("New Alert")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") { save() }.disabled(rule == nil)
                }
            }
            .task(id: cleanSymbol) {
                price = store.quotes[cleanSymbol]?.price
                guard !cleanSymbol.isEmpty else { return }
                try? await Task.sleep(for: .milliseconds(400))
                if let quote = try? await store.detail(cleanSymbol, range: .day) { price = quote.price }
            }
        }
    }

    private var footer: String {
        if isLadder {
            guard let from, let to, let step, from > 0, to > from, step > 0 else {
                return "You'll be notified each time the price crosses a level, going up or down."
            }
            let count = AlertRule.ladder(cleanSymbol, from: from, to: to, step: step).levelCount
            if count > AlertRule.maxLevels { return "That is \(count) levels. Use a bigger step (the limit is \(AlertRule.maxLevels))." }
            return "\(count) levels: \(Format.level(from)), \(Format.level(from + step)), … up to \(Format.level(to)). You'll be notified each time the price crosses one, going up or down."
        }
        return repeats ? "You'll be notified every time the price crosses this, going up or down."
                       : "You'll be notified the first time the price crosses this, then the alert switches off."
    }

    private func field(_ title: String, _ prompt: String, _ value: Binding<Double?>) -> some View {
        LabeledContent(title) {
            TextField(title, value: value, format: .number.precision(.fractionLength(0...4)), prompt: Text(prompt))
                .keyboardType(.decimalPad)
                .multilineTextAlignment(.trailing)
                .labelsHidden()
        }
    }

    private func save() {
        guard let rule else { return }
        store.addAlert(rule)
        Task { _ = await Notifier.shared.requestPermission() }
        dismiss()
    }
}
