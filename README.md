# Stock Widget

A light, ios ported from android app and set of home-screen widgets for keeping an eye on stocks, ETFs, indices and crypto. No account, no ads, no tracking.

## What's new in 2.1

- **Editable alerts.** Edit an alert after you create it, set it to fire once and then switch itself off, or make it a ladder of rising or falling levels.
- **Alert lines on the chart.** Long-press the full-screen chart to add an alert line, drag it to move the price, tap it to edit the alert behind it.
- **Trading chart.** The full-screen chart pans and pinch-zooms, its axes can be dragged to rescale, and it offers Auto, candle sizes from 1 minute to 1 month and chart styles you save for later.
- **Default indices.** Pick the indices shown on the home screen in Settings, with any Yahoo symbol, ordered however you like.
- **Sector heatmap**, a "Yahoo · exchange" source label under prices, and a compact home portfolio card with day change, total gain and holdings count.
- **Refresh choices** of Live, 5, 15, 30 and 60 minutes, and `stockwidget://symbol/<ticker>` links that open a stock from another app or a browser.
- **Import and export.** CSV import is fixed; JSON, CSV, TSV and TXT files are detected by their content, including Wealthsimple holdings and activity CSVs. Export holdings and transactions as CSV from the portfolio's compact tools menu. Restoring a backup refreshes prices straight away, so charts are not left flat.

## What's new in 2.0

- **Named watchlists.** Keep several lists (for example long-term, crypto, Europe) and switch between them with one tap. Widgets can follow any list.
- **Indices and movers.** An index ticker strip you can arrange yourself, plus a market-movers strip built from Yahoo's public screener results.
- **Portfolio ledger.** Record buys, sells and dividends as transactions instead of a single average cost. Recurring investment plans are tracked with a confirmation inbox, and holdings are recomputed from the ledger. Edit or close any position straight from the portfolio screen. Money math uses exact decimal arithmetic.
- **CSV import and export.** Move transactions in and out through Android's file picker, with a preview and duplicate handling on import.
- **Portfolio tools.** Allocation donut, diversification and concentration checks, a scenario simulator to try a price move against your holdings, an income calendar for known dividend dates, and side-by-side comparison of several stocks.
- **Encrypted backup and restore.** Export your watchlists, holdings, transactions, plans, alerts and settings to a file, optionally protected with a passphrase you choose. Restore is confirmed before anything is replaced, and the app keeps a pre-restore copy.
- **Richer detail pages.** A clean regular-session chart by default; a small options menu adds candlesticks, volume, 20/50/200-day moving averages, a comparison overlay, pre- and after-hours shading and a fullscreen mode. Fundamentals cards cover key stats, company profile, financial statements, dividends, analyst views, ownership, ETFs and crypto when Yahoo has the data.
- **News feed.** Headlines for the stocks you watch and hold, grouped by category and shown with thumbnails when available.
- **Heatmap.** See your list or a market group as a grid coloured by the day's move.
- **Broader alerts.** Price crossings, daily or multi-day percentage moves, new 52-week highs and lows, and reminders before earnings and dividends, checked by the shared background refresh.
- **Glossary and licenses.** Short explanations of the terms used in the app, and a licenses screen listing the open-source work it is built on.

## Screenshots

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="24%" alt="Home: your watchlist with prices, today's change and sparklines">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="24%" alt="A stock's detail page with a clean 1-day chart and an options menu">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="24%" alt="Widgets: stock list, ticker strip and chart">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="24%" alt="Detail page with fundamentals cards">
</p>
<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="24%" alt="Portfolio with allocation and performance">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" width="24%" alt="Portfolio, two-stock and one-stock widgets">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/7.png" width="24%" alt="News feed with categories and thumbnails">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8.png" width="24%" alt="Heatmap of the day's moves">
</p>

Prices come from Yahoo Finance's public endpoints and may be delayed. The app is for information only and is not investment advice.

## Install

Download the latest APK from [Releases](https://github.com/sebytzr16/stock-widget/releases) and open it on your phone. Android 8.0 or newer is required.

Listings on F-Droid and IzzyOnDroid are planned.

## Widgets

| Widget | Default size | Shows |
| --- | --- | --- |
| Stock list | 4×3 | Your chosen watchlist, in the app's order, with a refresh button |
| One stock | 3×1 | Price, change, open and previous close, chart |
| Two stocks | 3×2 | Two of the above, stacked |
| Ticker strip | 4×1 | Up to four stocks side by side |
| Portfolio | 3×2 | Total value, today's change, total return, chart |
| Chart | 4×2 | A large intraday chart for one stock |

When you add a widget you pick its watchlist or stocks, its size and its theme: System, Light, Dark or Black (pure black with a faint outline, so it shows on a black wallpaper). The widget editor shows a live preview while you change it. Long-press a placed widget and choose **Reconfigure** (Android 12+) to edit it again.

## Privacy

The app requests market data, search results, news and screener results from Yahoo Finance. Watchlists, holdings, transactions, plans and settings are stored in the app; you can export them yourself, and Android backup may copy the user and ledger files if you have it enabled. [Privacy policy](PRIVACY.md)

## Build

Open the project in Android Studio, or build from the command line with JDK 17:

```sh
./gradlew assembleDebug          # app/build/outputs/apk/debug/
./gradlew testDebugUnitTest      # unit tests for the core logic
```

Release builds are minified with R8. Signing is set up through `keystore.properties` or environment variables; see [RELEASING.md](RELEASING.md).

### Project layout

```
app/src/main/java/io/github/sebytzr16/stockwidget/
  core/      Plain Kotlin, no Android: models, Yahoo client and parser, formatting,
             market hours, ledger and portfolio math, alerts, charts, fundamentals,
             news, backup, JSON storage. Unit tested.
  data/      Repository: the single source of truth, refresh logic and caching.
  ui/        Jetpack Compose screens: home, watchlists, search, detail, portfolio,
             transactions, recurring plans, tools, news, backup, settings.
  widget/    The seven widgets, their rendering, the editor and the setup screen.
  work/      WorkManager background refresh.
  system/    Notifications, app-icon shortcuts, share card.
```

The app keeps its dependencies small: AndroidX Core, Activity, Lifecycle, Compose Material 3 and WorkManager. Networking uses the platform's HTTP client and JSON parser.

## Contributing

Issues and pull requests are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md).

## License

[MIT](LICENSE). Stock Widget is not affiliated with Yahoo. Icons are drawn from [Lucide](https://lucide.dev) (ISC license); see [NOTICE.md](NOTICE.md) for third-party notices.
