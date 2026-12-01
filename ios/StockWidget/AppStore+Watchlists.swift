import Foundation
import WidgetKit

/// How the watchlist is ordered on screen.
enum WatchlistSort: String, CaseIterable, Identifiable {
    case manual, symbol, change, ytd
    var id: String { rawValue }

    var title: String {
        switch self {
        case .manual: "My Order"
        case .symbol: "Symbol"
        case .change: "Today's Change"
        case .ytd: "Year to Date"
        }
    }
}

/// Named watchlists, their order on screen, and the market cards.
extension AppStore {
    var activeList: Watchlist { watchlists.first { $0.id == activeListID } ?? watchlists[0] }

    /// The stocks of the list that is open, in the order the user arranged them.
    var symbols: [String] {
        get { activeList.symbols }
        set {
            guard let index = watchlists.firstIndex(where: { $0.id == activeList.id }) else { return }
            watchlists[index].symbols = newValue
        }
    }

    /// The open list as shown: the user's order, or sorted. Stocks with no figure yet go last.
    var sortedSymbols: [String] {
        let list = symbols
        switch sort {
        case .manual:
            return list
        case .symbol:
            let ordered = list.sorted { $0.localizedStandardCompare($1) == .orderedAscending }
            return sortReversed ? ordered.reversed() : ordered
        case .change, .ytd:
            var value: [String: Double] = [:]
            for symbol in list {
                value[symbol] = sort == .ytd ? ytd(symbol)?.percent : quotes[symbol]?.changePercent
            }
            // Best first, unless reversed.
            let known = list.filter { value[$0] != nil }.sorted { (value[$0] ?? 0) > (value[$1] ?? 0) }
            let unknown = list.filter { value[$0] == nil }
            return (sortReversed ? known.reversed() : known) + unknown
        }
    }

    func saveWatchlists() {
        if let data = try? JSONEncoder().encode(watchlists) { UserDefaults.standard.set(data, forKey: Self.listsKey) }
        UserDefaults.standard.set(activeListID, forKey: Self.activeKey)
        // The widgets read a copy from the app group.
        SharedDefaults.mirror(watchlists, activeID: activeListID)
        WidgetCenter.shared.reloadAllTimelines()
    }

    static func loadWatchlists() -> [Watchlist] {
        if let data = UserDefaults.standard.data(forKey: listsKey),
           let lists = try? JSONDecoder().decode([Watchlist].self, from: data), !lists.isEmpty {
            return lists
        }
        return SharedDefaults.watchlists
    }

    func addList(named name: String) {
        let name = name.trimmingCharacters(in: .whitespaces)
        guard !name.isEmpty else { return }
        let list = Watchlist(id: UUID().uuidString, name: name, symbols: [])
        watchlists.append(list)
        activeListID = list.id
        selection = nil
    }

    func renameActiveList(_ name: String) {
        let name = name.trimmingCharacters(in: .whitespaces)
        guard !name.isEmpty, let index = watchlists.firstIndex(where: { $0.id == activeList.id }) else { return }
        watchlists[index].name = name
    }

    /// The last list can't be deleted.
    func deleteActiveList() {
        guard watchlists.count > 1 else { return }
        let id = activeList.id
        watchlists.removeAll { $0.id == id }
        activeListID = watchlists[0].id
        selection = nil
    }

    func add(_ result: SearchResult) {
        guard !symbols.contains(result.symbol) else { return }
        symbols.append(result.symbol)
        Task {
            if let quote = try? await client.quote(result.symbol) { store(quote) }
            await loadYTD([result.symbol])
        }
    }

    /// Removes stocks from the open list by symbol, so it works whatever order is on screen.
    func remove(_ removed: [String]) {
        symbols.removeAll { removed.contains($0) }
        if let selection, removed.contains(selection) { self.selection = nil }
    }

    func move(from source: IndexSet, to destination: Int) {
        symbols.move(fromOffsets: source, toOffset: destination)
    }

    /// Replaces the market cards and fetches the price of any new one right away.
    func setIndices(_ list: [String]) {
        indices = Array(list.map { $0.trimmingCharacters(in: .whitespaces).uppercased() }
            .filter { !$0.isEmpty }
            .uniqued()
            .prefix(Self.maxIndices))
        let missing = indices.filter { quotes[$0] == nil }
        let shown = indices
        Task {
            if !missing.isEmpty {
                for (_, quote) in await client.quotes(missing) { store(quote) }
            }
            await loadYTD(shown)
        }
    }
}
