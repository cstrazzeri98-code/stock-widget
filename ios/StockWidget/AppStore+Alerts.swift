import Foundation

/// Price alerts: saving them, syncing them to the alert server, and checking them against prices.
extension AppStore {
    func saveAlerts() {
        saveScheduled = false
        if let data = try? JSONEncoder().encode(alerts) { UserDefaults.standard.set(data, forKey: Self.alertsKey) }
        Task { await syncPush() }
    }

    /// Sends the alerts to the alert server, if one is set up. Skipped when nothing changed.
    func syncPush(force: Bool = false) async {
        guard PushServer.hasSettings else {
            pushState = .off
            return
        }
        // The server only handles price crossings; the once-a-day kinds stay on the device.
        let priceAlerts = alerts.filter { $0.kind == .price }
        let fingerprint = priceAlerts.map { "\($0.id)|\($0.symbol)|\($0.low)|\($0.high)|\($0.step)|\($0.repeats)|\($0.enabled)" }
        if !force, pushState == .on, fingerprint == lastSynced { return }
        do {
            let spent = Set(try await PushServer.sync(priceAlerts))
            lastSynced = fingerprint
            for index in alerts.indices where spent.contains(alerts[index].id) && alerts[index].enabled {
                alerts[index].enabled = false
            }
            pushState = .on
        } catch {
            pushState = .failed(error.localizedDescription)
        }
    }

    /// A one-shot alert fired on the server; switch it off here too.
    func markSpent(_ id: UUID) {
        if let index = alerts.firstIndex(where: { $0.id == id }) { alerts[index].enabled = false }
    }

    /// Runs for as long as the app is in the foreground: a slow poll that backs up the live stream.
    func monitorAlerts() async {
        while !Task.isCancelled {
            await checkAlerts()
            try? await Task.sleep(for: Self.alertInterval)
        }
    }

    /// Fetches the latest price of every stock with an active alert and notifies on crossings.
    /// Also what the background refresh runs while the app is closed.
    func checkAlerts() async {
        let wanted = Set(alerts.filter(\.enabled).map(\.symbol))
        guard !wanted.isEmpty else { return }
        await loadAlertData()
        // Yahoo supplies the day's figures for every stock; for exchange-priced crypto only the
        // exchange's own price is compared against alerts. A stock the live stream is feeding
        // already has its price, so its day figures are only topped up every few minutes.
        let now = Date.now
        let poll = wanted.filter { symbol in
            guard let tick = lastTick[symbol], now.timeIntervalSince(tick) < 30,
                  let fetched = fetchedAt[symbol] else { return true }
            return now.timeIntervalSince(fetched) > 300
        }
        for (_, quote) in await client.quotes(Array(poll)) { store(quote) }
        for symbol in wanted.intersection(exchangeSymbols) {
            if let last = lastExchangeTick[symbol], Date.now.timeIntervalSince(last) < 30 { continue }
            if let price = await ExchangeStream.price(symbol) { tick(symbol, price, fromExchange: true) }
        }
    }

    func evaluate(_ symbol: String, _ price: Double) {
        for index in alerts.indices where alerts[index].symbol == symbol {
            var rule = alerts[index]
            let hit: AlertRule.Hit?
            if rule.kind == .price {
                // While the alert server has the price alerts, it sends those notifications.
                guard pushState != .on else { continue }
                hit = rule.check(price: price)
            } else {
                hit = rule.checkDaily(price: price, context: context(for: rule, price: price))
            }
            if let hit { Notifier.shared.post(hit) }
            if rule != alerts[index] { alerts[index] = rule }
        }
    }

    private func context(for rule: AlertRule, price: Double) -> AlertRule.Context {
        let quote = quotes[rule.symbol]
        var context = AlertRule.Context(changePercent: quote?.changePercent, yearHigh: quote?.yearHigh, yearLow: quote?.yearLow)
        if rule.kind == .periodMove, rule.days > 0, let closes = dailyCloses[rule.symbol]?.points {
            // The last close at least `days` ago, but not much older: a halted stock must not
            // be measured over a far longer stretch than asked for.
            let cutoff = Date.now.addingTimeInterval(-Double(rule.days) * 86_400)
            if let base = closes.last(where: { $0.time <= cutoff }),
               cutoff.timeIntervalSince(base.time) <= 7 * 86_400, base.close > 0 {
                context.periodPercent = (price - base.close) / base.close * 100
            }
        }
        if let events = eventDates[rule.symbol] {
            context.earningsDate = events.earnings
            context.dividendDate = events.dividend
        }
        return context
    }

    /// Daily history and event dates for the alerts that need them, refreshed every few hours.
    private func loadAlertData() async {
        let fresh: (Date) -> Bool = { Date.now.timeIntervalSince($0) < 6 * 3600 }
        for rule in alerts where rule.enabled {
            switch rule.kind {
            case .periodMove:
                if let cached = dailyCloses[rule.symbol], fresh(cached.fetched) { continue }
                if let history = try? await client.quote(rule.symbol, range: .year) {
                    dailyCloses[rule.symbol] = (history.points, .now)
                }
            case .earnings, .dividend:
                if let cached = eventDates[rule.symbol], fresh(cached.fetched) { continue }
                if let dates = await eventDatesProvider?(rule.symbol) {
                    eventDates[rule.symbol] = (dates.earnings, dates.dividend, .now)
                }
            default:
                continue
            }
        }
    }

    func addAlert(_ rule: AlertRule) {
        var rule = rule
        rule.lastPrice = quotes[rule.symbol]?.price
        alerts.append(rule)
    }

    /// Replaces the alert with the same id. It starts fresh: on, and comparing against the price now.
    func updateAlert(_ rule: AlertRule) {
        var rule = rule
        rule.lastPrice = quotes[rule.symbol]?.price
        if let index = alerts.firstIndex(where: { $0.id == rule.id }) {
            alerts[index] = rule
        } else {
            alerts.append(rule)
        }
    }

    func removeAlert(_ id: UUID) {
        alerts.removeAll { $0.id == id }
    }

    func setAlert(_ id: UUID, enabled: Bool) {
        guard let index = alerts.firstIndex(where: { $0.id == id }) else { return }
        alerts[index].enabled = enabled
        if enabled { alerts[index].lastPrice = quotes[alerts[index].symbol]?.price }
    }
}
