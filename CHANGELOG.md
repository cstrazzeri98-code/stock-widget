# Changelog

## 2.1.0 — 2026-12-03

- Alerts can be edited after they are created, can fire once and then switch themselves off, and can be set as a ladder of rising or falling levels.
- Alert lines are drawn on the full-screen chart: long-press the chart to add one, drag it to move it, tap it to edit the alert.
- Full-screen trading chart with pan, pinch zoom, dragging the axes to rescale, Auto, candle sizes from 1 minute to 1 month, and saved chart styles.
- The default indices chosen in Settings now appear on the home screen, accept any Yahoo symbol and can be reordered.
- Sector heatmap, and a "Yahoo · exchange" source label on stock detail pages.
- Compact home portfolio card showing day change, total gain and the number of holdings.
- Refresh choices of Live, 5, 15, 30 and 60 minutes.
- `stockwidget://symbol/<ticker>` links open a stock's detail page from other apps or a browser.
- CSV import fixed. Import JSON, CSV, TSV or TXT detected by its content, including Wealthsimple holdings and activity CSV files, and export holdings and transactions as CSV from a compact portfolio tools menu.
- Restoring a backup refreshes market data straight away, so charts are no longer flat after a restore.
- Alerts for volume spikes, portfolio value levels and daily portfolio moves, and technical alerts when RSI crosses a level, MACD crosses its signal line, or the price crosses its 50- or 200-day average.
- Chart indicators: Bollinger Bands, RSI with 30/70 guides, MACD, a log scale and dividend-adjusted prices.
- Portfolio: time-weighted return and XIRR, a benchmark overlay, sector and country exposure, rebalancing targets, yield on cost, dividend growth, announced dividend dates and DRIP.
- Broker CSV presets for Questrade, Interactive Brokers, TD, RBC and Yahoo Finance.
- Choose the metric shown under each home row's price: day change, market cap, P/E, dividend yield, volume or a 52-week range bar.
- "Screen your lists" filters all your watchlists by day change, P/E, dividend yield, market cap and sector.
- Detail pages show earnings estimates and a "Why is it moving?" card with recent relevant headlines.
- Currency converter, a 2x1 quote tile widget, and a shareable portfolio snapshot card.
- App lock with fingerprint, face or device PIN, and an option to hide app content in the recent-apps screen.
- Automatic backups to a folder you choose, keeping the last five.
- The scrolling index ticker and its speed setting are back in Settings.
- Existing data and widgets are kept.

## 2.0.0

- Named watchlists, an auto-scrolling index strip, and a market movers band on the home screen.
- Top bar with quick access to the portfolio, the news feed, the heatmap and settings.
- Portfolio ledger: record buys, sells and dividends as transactions, recurring investment plans with a confirmation inbox, and CSV import and export. Edit or close any position straight from the portfolio screen.
- Portfolio tools: allocation donut, diversification checks, scenario simulator, income calendar and side-by-side comparison.
- Encrypted backup and restore of watchlists, the ledger, alerts and widget settings.
- Detail pages: a clean regular-session chart by default, with an options menu for candlesticks, volume, 20/50/200-day moving averages, comparison, pre- and after-hours prices and full screen. Fundamentals cards cover key stats, company, financials, dividends, analysts, ownership, ETFs and crypto.
- News feed for the stocks you own and watch, with categories, thumbnails and sources.
- Market heatmap, and broader price alerts: percentage moves, new 52-week highs and lows, and earnings and dividend reminders.
- Widget editor with a live preview.
- Existing data and widgets are kept.

## 1.1.2

- Index cards on the home screen are green when the index is up and red when it's down, like the stock cards.
- The market-status dot on the home and detail screens is green while the market is open and red while it's closed.
- Home list charts are wider, using the space between the name and the price.
- Widget charts keep their width but are shorter.

## 1.1.1

- Key stats are one card again, grouped into Today, 52 weeks, Trading and Listing, with each value on its own row so nothing gets cut off.

## 1.1.0

- Each widget can have its own theme (System, Light, Dark or Black), chosen when you add it or reconfigure it. Pure black widgets now have a faint outline so they stay visible on a black wallpaper.
- Widgets show the open and previous close as "O" and "P" so the prices fit, and their charts are larger.
- Charts in widgets and on the home list fill their whole width and no longer draw the dashed previous-close line.
- Pick as many indices as you like for the home strip.
- The app runs at the screen's highest refresh rate (e.g. 120 Hz).
- Key stats are shown as tiles and add day change, day range, distance from the 52-week high and low, value traded, currency, type, trading hours and last trade time.

## 1.0.0

The first release of the rebuilt app.

- New home: indices strip, portfolio summary, market status, sorting, and an edit mode to reorder, pin and remove stocks.
- Stock detail: charts for 1D, 1W, 1M, 3M, 6M, YTD, 1Y, 5Y and Max with drag-to-inspect, key stats, pre- and after-hours prices, news, notes and sharing.
- Holdings with average cost, and a portfolio total in your home currency.
- Price alerts: above or below a price, or a daily move.
- Six widgets: stock list, one stock, two stocks, ticker strip, portfolio and chart. They follow the system theme and can be reconfigured.
- Light, Dark and System themes, pure black, and wallpaper colors on Android 12+.
- Tablet and foldable two-pane layout, app-icon shortcuts and haptic feedback.
- One-day charts follow the trading day: the line fills in across the session, and before the open they show the last session instead of nothing.
- Smarter background refresh that pauses while markets are closed.
- Fixes from the previous version: prices are no longer cleared when a refresh fails, London prices in pence are shown correctly, very small prices keep their digits, numbers follow your locale, and today's change is measured from the previous close.
