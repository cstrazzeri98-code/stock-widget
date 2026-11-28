# Provider terms and network use

Stock Widget is free, open source, has no ads and no accounts. Market data comes from Yahoo
Finance's public, undocumented endpoints; the app is not affiliated with or endorsed by Yahoo.

## Endpoints used

All requests are HTTPS to `query1.finance.yahoo.com` or `query2.finance.yahoo.com`:
- `v8/finance/chart/<symbol>?range=…&interval=…&includePrePost=…` — quotes, history, sparklines
- `v1/finance/search?q=…` — symbol search (`quotesCount`) and news headlines (`newsCount`)
- `v1/finance/screener/predefined/saved?scrIds=…&count=…&region=…` — gainers, losers, most active
- `v1/finance/trending/<region>` — trending symbols

## What is sent

Only market-data parameters: symbols, the search text the user typed, a region code, chart range
and interval flags, and a browser-like User-Agent. The device IP is visible to Yahoo as with any
website. Holdings, quantities, cost, balances, notes, alerts, watchlist names and settings never
leave the device; totals are computed locally.

## Known terms-of-use risks

- The endpoints are unofficial and undocumented. Yahoo can change, restrict or block them, or
  require a key/crumb, without notice.
- Yahoo's terms may restrict automated access or redistribution of data. This app displays data
  for personal information only; it does not resell it, train models on it, or bulk-download it.
  The project owner should re-read Yahoo's current terms before every store submission.
- Data may be delayed, incomplete or wrong. The UI labels the source and last update and never
  shows a missing value as zero.
- News headlines link out to the publisher's page in the browser. The app does not rehost
  articles, images or thumbnails; publisher names are shown with each headline.

## Fallback when blocked

- `429`/`503` responses honour `Retry-After`, then back off exponentially with jitter. The
  repository owns a single `YahooClient` and hands it to the movers providers too, so a cooldown
  set by a chart, search, news or screener request throttles all of them. Failures rotate from
  `query1` to `query2` once; long cooldowns end the refresh instead of holding a worker open.
- When a refresh fails, the last cached prices stay on screen with an "offline / last updated"
  label. If the provider is permanently blocked, the app remains a viewer of cached data, and a
  future provider can be added behind `core/provider/` without touching the UI.
