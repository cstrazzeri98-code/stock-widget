import Foundation

/// Fetching and keeping quotes.
extension AppStore {
    /// A quote this recent isn't fetched again by an automatic refresh.
    static let freshFor: TimeInterval = 15
    /// How long to leave Yahoo alone after it answers "too many requests".
    static let rateLimitPause: TimeInterval = 60

    /// Fetches the quotes of the open list and the market cards. Calls that arrive while one is
    /// running wait for it and then run once more, so a list opened mid-refresh still gets its
    /// prices. `force` (pull to refresh) refetches quotes that are still fresh.
    func refresh(force: Bool = false) async {
        if force { forceNextRefresh = true }
        if let running = refreshTask {
            refreshQueued = true
            await running.value
            return
        }
        // Not tied to the view that asked: leaving a screen mustn't cancel everyone's prices.
        let task = Task {
            isRefreshing = true
            repeat {
                refreshQueued = false
                let force = forceNextRefresh
                forceNextRefresh = false
                await fetchQuotes(force: force)
            } while refreshQueued
            isRefreshing = false
            refreshTask = nil
        }
        refreshTask = task
        await task.value
    }

    private func fetchQuotes(force: Bool) async {
        let now = Date.now
        if let until = rateLimitedUntil, now < until { return }
        rateLimitedUntil = nil
        let wanted = (symbols + indices).uniqued()
        let stale = wanted.filter { symbol in
            guard !force, let fetched = fetchedAt[symbol] else { return true }
            return now.timeIntervalSince(fetched) > Self.freshFor
        }
        var limited = false
        if !stale.isEmpty {
            let client = client
            var failure: String?
            // A few at a time: a long list sent all at once is what trips Yahoo's rate limit.
            await withTaskGroup(of: Result<Quote, Error>.self) { group in
                var waiting = stale.makeIterator()
                for _ in 0..<YahooClient.maxConcurrent {
                    guard let symbol = waiting.next() else { break }
                    group.addTask { await Self.fetch(symbol, client) }
                }
                while let result = await group.next() {
                    switch result {
                    case .success(let quote):
                        store(quote)
                    case .failure(let error):
                        if (error as? YahooClient.Failure)?.isRateLimit == true { limited = true }
                        if !(error is CancellationError) { failure = error.localizedDescription }
                    }
                    // Once Yahoo says stop, don't send the rest.
                    if !limited, let symbol = waiting.next() {
                        group.addTask { await Self.fetch(symbol, client) }
                    }
                }
            }
            if limited { rateLimitedUntil = .now + Self.rateLimitPause }
            lastError = failure
            if failure == nil { lastUpdated = .now }
            saveQuoteCache()
        }
        if !limited { await loadYTD(wanted) }
    }

    private nonisolated static func fetch(_ symbol: String, _ client: YahooClient) async -> Result<Quote, Error> {
        do { return .success(try await client.quote(symbol)) } catch { return .failure(error) }
    }

    /// Saves a polled quote. While the stream is live for that stock its price wins, because a
    /// polled price can be a few seconds older and would look like a crossing in the wrong direction.
    func store(_ quote: Quote) {
        var quote = quote
        if let last = lastTick[quote.symbol], Date.now.timeIntervalSince(last) < 30,
           let live = quotes[quote.symbol]?.price {
            quote.price = live
        }
        quotes[quote.symbol] = quote
        fetchedAt[quote.symbol] = .now
        if let price = quote.price, !exchangeSymbols.contains(quote.symbol) { evaluate(quote.symbol, price) }
    }

    /// Writes the quotes of every list and market card to disk for the next launch.
    func saveQuoteCache() {
        let keep = Set(watchlists.flatMap(\.symbols) + indices)
        QuoteCache.save(quotes.filter { keep.contains($0.key) })
    }

    /// Checks that Yahoo knows a symbol, for adding a market card by hand.
    func lookUp(_ symbol: String) async -> Quote? {
        guard let quote = try? await client.quote(symbol), quote.price != nil else { return nil }
        store(quote)
        return quote
    }

    /// Where a stock's price comes from, shown under its ticker.
    func priceSource(_ symbol: String) -> String {
        if exchangeSymbols.contains(symbol) { return "Coinbase" }
        guard let exchange = quotes[symbol]?.exchange, !exchange.isEmpty else { return "Yahoo" }
        return "Yahoo · \(exchange)"
    }

    func detail(_ symbol: String, range: ChartRange) async throws -> Quote {
        try await client.quote(symbol, range: range)
    }

    func search(_ query: String) async throws -> [SearchResult] { try await client.search(query) }
    func news(_ symbol: String) async throws -> [NewsItem] { try await client.news(symbol) }
}
