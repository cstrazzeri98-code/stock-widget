import Foundation

/// The last quotes, kept in the caches folder so the watchlist shows prices the moment the app
/// opens, and offline, instead of dashes. Not part of a backup: it is refetched anyway.
enum QuoteCache {
    private struct Snapshot: Codable {
        var saved: Date
        var quotes: [String: Quote]
    }

    private static var url: URL {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appending(path: "quotes.json")
    }

    static func load() -> (quotes: [String: Quote], saved: Date)? {
        guard let data = try? Data(contentsOf: url),
              let snapshot = try? JSONDecoder().decode(Snapshot.self, from: data) else { return nil }
        return (snapshot.quotes, snapshot.saved)
    }

    /// Encodes and writes off the main thread.
    static func save(_ quotes: [String: Quote]) {
        let snapshot = Snapshot(saved: .now, quotes: quotes)
        let url = url
        Task.detached(priority: .utility) {
            guard let data = try? JSONEncoder().encode(snapshot) else { return }
            try? data.write(to: url, options: .atomic)
        }
    }
}
