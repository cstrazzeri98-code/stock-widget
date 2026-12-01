import Foundation

/// Live prices while the app is open.
extension AppStore {
    /// Every symbol on screen or with an alert, as one stable string; the stream restarts when it changes.
    var streamKey: String {
        var wanted = Set(symbols + indices + alerts.filter(\.enabled).map(\.symbol))
        if let live = LiveTicker.shared.activeSymbol { wanted.insert(live) }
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
            // Their year-to-date change should be measured from the exchange's own close.
            Task { await loadYTD(crypto) }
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

    func tick(_ symbol: String, _ price: Double, fromExchange: Bool) {
        let now = Date.now
        if fromExchange {
            lastExchangeTick[symbol] = now
        } else if let last = lastExchangeTick[symbol], now.timeIntervalSince(last) < 30 {
            // Two feeds quote slightly different prices; mixing them would fake crossings.
            return
        }
        lastTick[symbol] = now
        if quotes[symbol]?.price != price { quotes[symbol]?.price = price }
        LiveTicker.shared.tick(symbol, quote: quotes[symbol])
        if fromExchange || !exchangeSymbols.contains(symbol) { evaluate(symbol, price) }
    }
}
