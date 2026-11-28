# Accessibility

Audited for release 4E (Compose screens and RemoteViews widgets). The app already labelled its
icon buttons and drew trends with a sign as well as colour; this pass fixed the gaps found.

## Changed

- **Watchlist selector** (`ui/home/WatchlistSelector.kt`): replaced a raw "▾" text glyph with a
  decorative icon (`contentDescription = null`). TalkBack now announces the list name only.
- **Movers strip** (`ui/home/MoversStrip.kt`): the info button was 28 dp; it is now a 48 dp
  touch target, and the clickable category label is a 48 dp target too. The icon itself stays
  15 dp. The 48 dp header makes the strip ~20 dp taller than before; its 6 dp paddings were
  trimmed to ~2–4 dp and the remaining growth is accepted.
- **Single-line headers** (`HomeScreen.kt`, `DetailScreen.kt`, `SettingsScreen.kt`,
  `LicensesScreen.kt`): added `maxLines = 1` + ellipsis so titles truncate instead of breaking
  at font scale 1.3.
- **Segmented controls** (`ui/components/Common.kt`): labels now ellipsize on one line.
- **Search hint** (`ui/search/SearchScreen.kt`): ellipsis on the single-line placeholder.
- **Licences screen** (`ui/settings/LicensesScreen.kt`): rows are 56 dp high, the external-link
  icon is decorative (`null`) because the row text names the target, and text wraps to two lines
  before ellipsizing.

## Already in place

- Every `IconButton` is at least 48 dp; `AppIcon` defaults to 22 dp inside it.
- Icons carry string-resource `contentDescription`s; decorative ones (sparkline, external-link
  glyph beside text) use `null` on purpose.
- Trend is never colour-only: percentages carry a sign, movers carry ▲/▼, and pre/after-hours
  rows include a text label.
- Widget layouts use `@string/*` for the refresh button and `@null` for decorative charts and
  sparklines; text is set from `strings.xml`.
- `supportsRtl="true"` and logical start/end padding are used throughout.

## Still to check by hand

- Full TalkBack walkthrough: home, search, detail (chart scrub, stats, news), settings, licences,
  and the widget setup activity.
- Font scale 1.3 on a small phone: headers, segmented controls and the movers strip.
- Tablet/foldable two-pane layout and the landscape settings screen.
- Widgets with TalkBack on the launcher, and dynamic type in the launcher's own scale.
- Switch Access and keyboard navigation on the chart range picker and note field.
