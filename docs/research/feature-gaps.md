# Feature gaps — what a "really complete" Stock Widget is still missing

Research date: 2026-12-03. Web search/fetch were available and used for the portfolio-tracker
comparisons; rows marked **UNVERIFIED** rest on general product knowledge only.

**Method.** Baseline taken from `CHANGELOG.md`, `README.md`,
`fastlane/metadata/android/en-US/full_description.txt`, `docs/V2_PROGRESS.md`,
`docs/WIDGETS_CHECK.md`, `docs/ACCESSIBILITY.md`, `docs/TRANSLATING.md` and a read of
`core/Models.kt`, `core/fundamentals/Fundamentals.kt`, `core/portfolio/PortfolioAnalytics.kt`,
`core/tools/IncomeCalendar.kt`, `core/widget/WidgetConfig.kt` + `WidgetPresets.kt`,
`core/ledger/CsvImport.kt`, `ui/components/chart/StockChart.kt`, `ui/settings/SettingsScreen.kt`.
Every row below was checked against those files so nothing already shipped is listed.
External check: an AllInvestView 2026 tracker matrix (49+ tools: dividends, tax reports,
broker sync columns), a 2026 Snowball/Sharesight/Delta/Getquin/Koyfin comparison
(TWR vs money-weighted returns, corporate actions, sector/geography exposure, dividend
projection, benchmarking), and Koyfin/Finviz/SWS screener comparisons.

**Column key.** Apps: TV=TradingView, SA=Seeking Alpha, SWS=Simply Wall St, PP=Portfolio
Performance. Value 1–5. Effort S≈<1 day, M≈days, L≈week+. Fits: **Yes** = no server, no
account, no telemetry, free Yahoo data; **Yes·crumb** = needs the existing free
cookie/crumb `quoteSummary` path; **Partly** = some of it is out of reach; **No** = needs a
server, account, paid feed or new permission.

## Watchlist

| Feature | Which apps have it | Value | Effort | Needs server/account/paid data? | Fits |
|---|---|---|---|---|---|
| Custom columns (market cap, P/E, yield, volume, 52w %) per list | TV, Koyfin, Finviz, Yahoo | 4 | M | No — cached quote + fundamentals | Yes |
| Curated list templates (Magnificent 7, dividend aristocrats, sector ETFs, index members) | Yahoo, Google, TV | 3 | S | No | Yes |
| Row price in home currency beside the local price | Delta, Snowball, Getquin | 3 | S | No — FX already cached | Yes |
| Sort/filter by a fundamental, not just name/change/price/value | Finviz, Koyfin | 4 | M | No | Yes |
| Multiple dated notes + tags per symbol (we have one free-text note) | SA, Koyfin | 2 | M | No | Yes |
| Recent/pinned searches | Yahoo, TV, Apple Stocks | 2 | S | No | Yes |

## Charts and technicals

| Feature | Which apps have it | Value | Effort | Needs server/account/paid data? | Fits |
|---|---|---|---|---|---|
| Indicator suite: RSI, MACD, Bollinger, Stochastic, ATR | TV, Koyfin, Finviz, Investing | 5 | M | No — compute from bars we already fetch | Yes |
| Pinch-zoom and pan over the chart window (we only drag-to-inspect) | TV, Yahoo, Koyfin | 4 | M | No | Yes |
| Log-scale toggle | TV, Koyfin, Finviz | 2 | S | No | Yes |
| Adjusted (split/dividend) price toggle — `ChartBar.adjClose` is parsed but unused | Yahoo, Koyfin | 2 | S | No | Yes |
| Bar/OHLC and area chart types beside line + candles | TV, Koyfin | 2 | M | No | Yes |
| Seasonality / monthly-returns strip | Koyfin, SWS, Sharesight | 3 | M | No | Yes |
| Relative strength of the symbol vs a benchmark | Koyfin, Finviz | 3 | M | No | Yes |
| Drawing tools (trendline, Fibonacci retracement) | TV, Investing | 2 | L | No | Yes |
| Earnings/revenue markers on the price chart | TV, Koyfin | 2 | M | Yes — crumb | Yes·crumb |

## Portfolio and performance

| Feature | Which apps have it | Value | Effort | Needs server/account/paid data? | Fits |
|---|---|---|---|---|---|
| Time-weighted return (we label our series as simple return, not TWR) | Sharesight, PP, Getquin, Snowball | 5 | M | No | Yes |
| Money-weighted return (XIRR) | Sharesight, PP, Snowball | 4 | M | No | Yes |
| Benchmark overlay for the portfolio vs an index | Snowball, Sharesight, Getquin | 5 | M | No | Yes |
| Risk metrics: volatility, Sharpe, max drawdown, beta vs index | Koyfin, PP, Snowball, SWS | 4 | M | No | Yes |
| Sector and geography exposure from company profiles — our SECTOR allocation slice is hard-coded UNKNOWN today | SWS, Snowball, Getquin | 4 | M | Yes — crumb; data is already cached | Yes·crumb |
| Target weights + rebalance drift and suggested trades | Snowball, Getquin, PP | 4 | M | No | Yes |
| Multiple portfolios/accounts with per-account view | Sharesight, Delta, Getquin, Snowball | 4 | L | No | Yes (schema + migration) |
| Cash balance, deposits and withdrawals as ledger rows | Sharesight, Getquin, PP | 3 | M | No | Yes |
| Per-calendar-year and monthly return table | Koyfin, PP, Sharesight | 3 | M | No | Yes |
| Contribution/attribution — which holding drove the return | Sharesight, Snowball | 3 | M | No | Yes |
| Capital-gains / tax report with FIFO lots | Sharesight, DivTracker, Snowball (partly) | 3 | L | No | Partly — no advice, per-country rules |
| DRIP: auto-reinvest a dividend into the position | Snowball, DivTracker | 3 | S | No | Yes |
| Portfolio snapshot shared as an image (we share single stocks only) | Delta, Getquin | 3 | S | No | Yes |

## Dividends

| Feature | Which apps have it | Value | Effort | Needs server/account/paid data? | Fits |
|---|---|---|---|---|---|
| Yield on cost (annual rate ÷ ledger average cost) | Snowball, DivTracker, SA | 4 | S | No | Yes |
| Dividend growth: 5Y CAGR, growth streak, cuts | Snowball, DivTracker, SA | 4 | M | No — from `events=div` history | Yes |
| Announced ex-date/pay-date calendar (we project the past cadence) | Snowball, Yahoo, DivTracker | 4 | M | Yes — crumb `calendarEvents` | Yes·crumb |
| Income projection with reinvestment growth | Snowball, Dividend.watch | 3 | S | No | Yes |
| Withholding tax per country on dividends | Sharesight, Snowball | 2 | M | No | Yes |

## Alerts

| Feature | Which apps have it | Value | Effort | Needs server/account/paid data? | Fits |
|---|---|---|---|---|---|
| Indicator alerts (RSI level, MA cross, price vs MA200) | TV | 4 | M | No — needs daily bars at check time | Yes |
| Volume-spike alert | TV, Yahoo | 3 | S | No | Yes |
| Portfolio value / total-return threshold alerts | TV, Delta | 3 | S | No | Yes |
| FX-rate threshold alerts | Investing, TV | 2 | S | No — FX cached | Yes |
| Multi-condition alerts (price **and** volume) | TV | 3 | M | No | Yes |
| Alert history list of what fired and when | TV, Yahoo | 2 | S | No | Yes |
| Quiet hours / per-symbol mute | Delta, TV | 2 | S | No | Yes |

## News and research

| Feature | Which apps have it | Value | Effort | Needs server/account/paid data? | Fits |
|---|---|---|---|---|---|
| Earnings estimates (consensus EPS/revenue) and surprise history | Koyfin, SA, Yahoo | 4 | M | Yes — crumb `earningsTrend` | Yes·crumb |
| Analyst rating/price-target history and upgrades feed | TipRanks, SA, Koyfin | 3 | M | Yes — crumb | Yes·crumb |
| Full statements (income/balance/cash-flow line items; we show revenue + earnings only) | Morningstar, Koyfin, SA | 3 | M | Yes — crumb | Yes·crumb |
| Peer comparison table (multiples vs peers) | Koyfin, SWS, Morningstar | 3 | M | Yes — crumb | Yes·crumb |
| "Why is it moving?" — headlines attached to a large move | Yahoo, Google | 3 | S | No | Yes |
| Saved/read-later articles and source muting | SA, Apple News | 2 | S | No | Yes |
| News region/language follows the device (RSS is pinned to US/en-US) | Google, Yahoo | 2 | S | No | Yes |
| SEC filing links (10-K/10-Q/8-K) | Morningstar, SA, Koyfin | 3 | S | EDGAR contact UA was declined in V2 | Owner decision |
| Economic calendar (CPI, FOMC, jobs) | Investing, TV, Koyfin | 4 | L | No free keyless endpoint | No |
| AI summaries / sentiment scores | SA, AllInvestView | 2 | L | Needs a model or server | No |

## Screeners

| Feature | Which apps have it | Value | Effort | Needs server/account/paid data? | Fits |
|---|---|---|---|---|---|
| Custom screener with real filters (cap, P/E, yield, sector, momentum) | Finviz, Koyfin, TV, Stock Rover | 5 | L | Yahoo only exposes predefined screeners | Partly — feasible over your own universe |
| Saved screens | Finviz, Koyfin | 3 | S | No | Yes |
| Sector/index performance overview board (sector ETF quotes) | Finviz, Koyfin, Yahoo | 3 | M | No | Yes |
| Market breadth (advancers/decliners, new highs) | Finviz | 2 | M | Screener returns 25 rows only | Partly |
| Non-US movers regions (we ship US only) | Yahoo, Google | 3 | M | Yahoo returns US data for CA (`V2_PROGRESS`) | No |

## Widgets

| Feature | Which apps have it | Value | Effort | Needs server/account/paid data? | Fits |
|---|---|---|---|---|---|
| 2×1 quote tile provider (already on our own deferred list) | Apple Stocks, Yahoo | 3 | S | No | Yes |
| Movers / news / allocation-donut / events widget presets (all deferred today) | Delta, Yahoo, StockEvents | 3 | M | No | Yes |
| Lock-screen widgets (Android 16) | Apple Stocks | 2 | M | No | Yes |
| Per-widget refresh interval | Yahoo | 2 | S | No | Yes |

## Import and export

| Feature | Which apps have it | Value | Effort | Needs server/account/paid data? | Fits |
|---|---|---|---|---|---|
| Broker CSV presets (DEGIRO, Revolut, IBKR, Schwab, Trade Republic) | Sharesight, Getquin, Delta | 4 | M | No — static header maps | Yes |
| Import from other trackers' exports (Sharesight, Snowball, Delta) | Sharesight, Snowball | 3 | M | No | Yes |
| Scheduled automatic backup to a chosen folder | Sharesight, PP | 3 | M | No — SAF tree, no new permission | Yes |
| Realized-gains / tax CSV export | Sharesight, DivTracker | 3 | M | No | Yes |

## Crypto and FX

| Feature | Which apps have it | Value | Effort | Needs server/account/paid data? | Fits |
|---|---|---|---|---|---|
| FX converter screen with a rate chart (rates are already fetched and cached) | Investing, Yahoo, Google | 3 | S | No | Yes |
| Crypto cost tracking incl. staking/reward income | Delta, Getquin | 2 | S | No | Yes |
| Coin rankings / market-cap table | CoinGecko, Delta | 2 | M | Yahoo screener has no crypto universe | Partly |

## Accessibility and UX

| Feature | Which apps have it | Value | Effort | Needs server/account/paid data? | Fits |
|---|---|---|---|---|---|
| Translations — the repo ships **no** `values-<code>` folder; `TRANSLATING.md` describes a process that has not produced one | all | 4 | M | No | Yes |
| App lock (device credential/biometric) and `FLAG_SECURE` for the recents thumbnail — only a visual privacy mask exists | Delta, Snowball, Sharesight | 3 | S | No — `KeyguardManager`, no new library | Yes |
| Global search across symbols, notes and transactions | Delta, Koyfin | 2 | S | No | Yes |
| Wi-Fi-only refresh / load news images on mobile data only | all | 3 | S | May need `ACCESS_NETWORK_STATE` | Partly |
| High-contrast / colour-blind-safe palette switch | Apple Stocks, TV | 2 | S | No | Yes |
| First-run onboarding with a sample list | Delta, Getquin | 2 | S | No | Yes |

## Top 15 to build next (value ÷ effort)

1. **Yield on cost** — 4/S: one line of maths on data we already store; every dividend tracker has it.
2. **DRIP auto-reinvest** — 3/S: a dividend row spawns a buy row; makes the ledger behave like a real account.
3. **Volume-spike + portfolio-value alerts** — 3/S: both reuse cached quotes; closes the last big alert category.
4. **Portfolio snapshot share card** — 3/S: the share-card pipeline exists for stocks only.
5. **FX converter screen** — 3/S: `market.fx` already holds the pairs; pure UI.
6. **"Why is it moving?"** — 3/S: attach the cached headlines to any move beyond a threshold.
7. **2×1 quote tile widget** — 3/S: our own backlog item; needs a provider + info XML.
8. **App lock + FLAG_SECURE** — 3/S: hides finances from onlookers, complements the existing mask.
9. **Sector/geography exposure** — 4/M: turns the hard-coded UNKNOWN allocation slice into real data from cached fundamentals.
10. **Portfolio vs benchmark overlay** — 5/M: reuse `CompareSeries` + `PortfolioHistory`; the most-requested tracker feature.
11. **TWR + XIRR** — 5/M: we already compute daily values and cash flows; we just report the weak number.
12. **RSI/MACD/Bollinger suite** — 5/M: bars are already parsed; biggest single upgrade for a charting user.
13. **Dividend growth metrics** — 4/M: 5Y CAGR, streak and cuts from the dividend events history.
14. **Announced dividend dates calendar** — 4/M: replaces the "repeat last year" estimate with Yahoo's real dates.
15. **Broker CSV presets** — 4/M: the mapping UI exists; presets remove the main import friction.

Honourable mentions (same effort, slightly lower value): watchlist custom columns, rebalance
targets, local screening of your own lists, pinch-zoom/pan, scheduled auto-backup, indicator
alerts, earnings estimates and surprise history, log-scale + adjusted-price toggles, and
shipping a first translation.

## Notes

- Our functional coverage is already wide; the gaps cluster in four places: **honest
  performance maths** (TWR/XIRR/benchmark/risk), **chart depth** (indicators, zoom, scale),
  **dividend depth** (yield on cost, growth, real dates) and **discovery** (any screener
  beyond Yahoo's predefined movers).
- The `SECTOR` allocation slice returning UNKNOWN is the only place the app visibly admits a
  data hole; the fundamentals cache already contains the sector, so this is cheap to fix.
- Several wins need no new network call: FX screens, yield on cost, DRIP, alert kinds and
  log/adj toggles all run on cached data.
- Blocked regardless of effort: custom screeners over the whole market, non-US movers,
  economic/IPO calendars and AI summaries — all need data or compute we deliberately do not have.
