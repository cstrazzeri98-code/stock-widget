# Widget verification

Checked the config defaults against the existing provider metadata, layout, and rendering code.

- [x] LIST 4×3 keeps the watchlist order, timestamp, refresh action, and scrolling chart rows.
- [x] SINGLE 3×1 keeps one ticker, signed change, open/previous close, and sparkline.
- [x] TWO 3×2 keeps the same quote blocks in selection order, stacked with a divider.
- [x] STRIP 4×1 keeps up to four cells with price and signed percent change.
- [x] PORTFOLIO 3×2 keeps value, day change, total return, and chart from cached holdings.
- [x] CHART 4×2 keeps the company name, change amount and percent, intraday chart, and timestamp.
- [x] All six providers already declare the configure activity and launcher reconfiguration.
- [x] Verified Settings has no holdings or quote privacy mask.
- [x] Added compact and text-only SINGLE variants (180×40) and an indices variant of STRIP (250×40); alternate presets keep their kind's provider size.
- [x] SYSTEM widgets keep the layout's day/night text, divider and refresh-icon colors before API 31; translucent backgrounds are composited to an opaque surface so the 4.5 contrast guard sees what is drawn.
- [x] A 2×1 quote tile needs its own provider + info XML (the editor cannot resize a placed widget), so it is deferred.
- [x] Old CHART configs (v1) get CHANGE_ABS once at decode, tracked by config version 2; reads never rewrite stored configs.
- [x] AAPT2 compiled and linked the Android resources against API 36 (before this round; only a string value changed since).
- [x] Widget JUnit tests compiled and passed locally (30: rendering, config, codec; Kotlin 2.2.20 + org.json).
- [ ] Run the full Gradle build and check default, compact, custom colors, and Save/Cancel on a launcher.
- [ ] Integrate named watchlists after 2A. The editor currently offers the default watchlist.
- [ ] Connect movers data after the movers module is merged.

Deferred presets: donut, events, comparison, and a 2×1 quote tile (needs its own provider).
