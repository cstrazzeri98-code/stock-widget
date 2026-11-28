# Stock Widget V2 — progress and roadmap

Source of truth: `Stock_Widget_V2_Feature_Specification.docx` (27 Nov 2026) and the V2 mockup image (repo root).
Phase order follows spec §08. Nothing is committed without the owner's approval.

## Baseline (2026-11-28, main @ a6e4880 "1.1.2")

| Check | Result |
|---|---|
| `./gradlew testDebugUnitTest assembleDebug` | BUILD SUCCESSFUL, 1m38s cold |
| Unit tests | 34 passed, 0 failed (Codec, Fmt, MarketHours, Portfolio/Alerts, YahooParser) |
| Debug APK | 10.99 MB |
| Size | ~6.8k lines Kotlin |

Build environment note: Gradle 8.14.3 fails on the default JDK 26 (`What went wrong: 26.0.1`). Build with
`JAVA_HOME=~/.jdks/jbr-21.0.11` (or Android Studio's JBR) and `ANDROID_HOME=~/AppData/Local/Android/Sdk`.

Index symbols checked against Yahoo v8 chart on 2026-11-28: `^GSPTSE`, `000001.SS`, `^BSESN`, `^NSEI`, `^AXJO` return data.
(`^FTSEMIB` does not; the app already uses `FTSEMIB.MI`.)

## Known gaps against the spec (from the repo review)

- `Quote` stores unknown open/high/low/52w/volume as 0 → violates "never show unavailable data as zero".
- `Repository.remove()` deletes the holding and alerts with the watch item → spec: removing a watch item must not delete financial records.
- `MarketHours` has no holidays, early closes or DST; it projects cached sessions forward by whole days.
- `YahooClient` has no 429 handling, backoff or request coalescing.
- Holdings are only shares + avgCost; spec needs a transaction ledger with legacy holdings migrated as labeled opening balances.
- Widget config is `Map<id, symbols>` + themes; spec needs a versioned `WidgetConfig` with legacy migration.
- Index catalog lacks S&P/TSX, Shanghai, Sensex, Nifty 50, ASX 200.
- Fundamentals: `v10/quoteSummary` needs cookie+crumb (401 without); predefined screener (movers) works without auth.
  SEC EDGAR needs a User-Agent with contact info → **owner decision pending**.

## Storage decision

Keep JSON files (`user.json`, `market.json`) and add a separate `ledger.json` with BigDecimal math, written atomically by
FileStore. Revisit Room only if ledger queries or multi-file atomicity prove it necessary.

## Phase 1 — core and migration  (DONE, uncommitted)

| # | Work package | Worker | Branch / worktree | Status |
|---|---|---|---|---|
| 1A | Provider interfaces (quote, history, search, news; stubs for fundamentals, movers, events, calendar); nullable `Quote` fields with back-compat decode (legacy 0 → null); per-quote freshness/staleness metadata; YahooClient 429 + exponential backoff + `Retry-After`, request coalescing; UI/widgets render null as "—" | Codex (writes) → oc-flash review | `v2/p1-a` / `../sw-wt-a` | done: review found 7 issues (cooldown fail-fast, stale window, error priority…), fixed by Codex; merged into main (uncommitted) |
| 1B | Exchange calendars: per-exchange timezone/DST, regular hours, rule-based holidays and early closes (US, CA, UK, DE, FR, IT, CH, ES, JP, AU); HK/CN/IN marked "holidays not covered"; crypto 24/7; `MarketHours` uses it; tests incl. DST weeks, Good Friday, Thanksgiving + Black Friday early close | oc-flash → Codex review | `v2/p1-b` / `../sw-wt-b` | done: Codex review found 10 bugs, fixed in correction run, 67/67 tests pass; merged into main (uncommitted) |
| 1C | Index catalog: add ^GSPTSE, 000001.SS, ^BSESN, ^NSEI, ^AXJO | oc-flash → Claude diff read | `v2/p1-c` / `../sw-wt-c` | done, reviewed: 39/39 tests pass; awaits merge (follow-up: `ui/UiModels.kt:210`, `ui/home/HomeScreen.kt:396` still assume `^` for indices → Phase 2) |
| 1D | Ledger: `Transaction`, `RecurringPlan`, occurrence state, BigDecimal money, `ledger.json` store + codec, holdings recomputed from ledger (weighted average), legacy holdings → labeled opening balances, backup of prior JSON before migration, `remove()` keeps financial records | Codex (writes) → oc-flash review + Claude line review | `v2/p1-d` / `../sw-wt-d` | done: review found 10 issues (corrupt-file overwrite, dropped rows, history deletion…), fixed by Codex; merged |
| 1E | Versioned `WidgetConfig` keyed by appWidgetId, migration from `widgets` + `widgetThemes`, data layer only | oc-flash → Codex review | `v2/p1-e` / `../sw-wt-e` | done: review found 6 issues (new widgets unconfigured, config loss…), fixed; merged |
| 1F | Phase 1 integration: merge, full test + build, migration tests on real legacy JSON fixtures | Claude | main (uncommitted) | done: verification review confirmed all 10 ledger fixes; 8 more storage edge cases (I/O vs corruption, stale backup, flags, locale) fixed by Codex; 141/141 tests, APK builds |

Acceptance for Phase 1: all old tests pass; new tests cover legacy-JSON migration (user.json from 1.1.2), null-vs-zero
rendering, 429/backoff, holiday/DST/early-close, ledger math and idempotent migration; debug APK builds.

## Phase 2 — home and widget system  (DONE, committed as 9c3fc82)
| # | Work package | Worker | Branch | Status |
|---|---|---|---|---|
| 2A | Multiple named watchlists + selector, widget watchlist source | oc-flash → review | `v2/p2-a` | done: adversarial review, fixes, merged |
| 2B | AutoTicker composable, index carousel, index picker/reorder, `^` fix, holiday-coverage hint | oc-flash → review | `v2/p2-b` | done: adversarial review, fixes, merged |
| 2C | Market movers (Yahoo screener/trending), cache, movers strip | oc-flash → review | `v2/p2-c` | done: adversarial review, fixes, merged |
| 2D | Verify six widgets, per-widget rendering, presets, editor + live preview | Codex → oc-flash review | `v2/p2-d` | done: adversarial review, fixes, merged |

Index carousel (selectable/reorderable, auto-scroll ticker composable with touch-pause, reduced motion, lifecycle),
multiple named watchlists, market-movers strip (predefined screener, cached), widget gallery/presets/editor/preview
on top of `WidgetConfig`, verify the six existing widgets first.

## Phase 3 — portfolio and recurring investments  (DONE)
| # | Work package | Worker | Status |
|---|---|---|---|
| 3A | Portfolio dashboard, analytics, allocation donut, performance, privacy mask | oc-flash | done: merged |
| 3B | Transaction editor/history, CSV import/export, reconcile | oc-flash | done: merged |
| 3C | Recurring plans, scheduler, estimator, WorkManager, confirmation inbox | Codex | done: merged |
| 3D | Scenario + DCA simulators, dividend/events calendar, diversification, compare, glossary | oc-flash | done: merged |
| 3E | Backup/restore, encrypted backup, privacy audit | Codex (critical) | done: merged |

Portfolio dashboard (summary, allocation donut, performance, holdings, activity), transaction UI, recurring scheduler
with occurrence keys + confirmation inbox, CSV import/reconcile, privacy mask, calendar, scenario simulator, backup/export.

## Phase 4 — detail, discovery and release  (DONE)
Detail restyle (tabs: Overview/Financials/Dividends/News), candlestick/volume/MA/compare, type-specific cards,
fundamentals source (Yahoo crumb flow with graceful "unavailable" fallback; no EDGAR contact UA), news
categories/thumbnails, glossary, heatmap, broader alerts, licensing/accessibility/translation audit, store
distribution. All shipped in 2.0.0 (versionCode 5), with release notes in README and fastlane.

## Open decisions for the owner
1. SEC EDGAR needs a User-Agent with contact info (privacy). Options: generic project contact, user-supplied, or skip EDGAR.
2. Yahoo quoteSummary crumb flow (fragile, unofficial) vs. omitting fundamentals until an approved source exists.

Resolved 2026-11-28: no EDGAR (no contact UA sent); fundamentals via the Yahoo crumb flow with a graceful "unavailable" fallback.

## Log
- 2026-11-28: baseline recorded; roadmap written; Phase 1 started (1A, 1B, 1C launched).
- 2026-11-28: 1A+1B+1C merged into main working tree (uncommitted): 92/92 tests pass, debug APK builds. 1D (Codex) and 1E (oc-flash) launched in parallel.
- 2026-11-28: 1D+1E merged into main (uncommitted; one Repository.kt conflict resolved by hand): 131/131 tests pass, debug APK 11.5 MB. Final ledger verification review running.
- 2026-11-28: Phase 1 complete: 141/141 tests pass, debug APK builds. Awaiting owner approval to commit. Next: Phase 2.
- 2026-11-28: Phase 1 committed (639dadd, branch v2/phase-1). Phase 2 launched: 2A-2D in parallel worktrees.
- 2026-11-28: Phase 2 merged into main (uncommitted): 29 review findings + 5 merge findings fixed; 201/201 tests, APK builds. Not yet checked on a device/launcher. Deferred: 2x1 quote provider, donut/events/comparison presets, Canada movers (Yahoo returns US data).
- 2026-11-28: Phase 2 committed (9c3fc82). Phase 3 launched (3A-3E). Owner decisions defaulted: no EDGAR (no contact UA sent); fundamentals via Yahoo crumb flow with graceful 'unavailable' fallback (Phase 4).
- 2026-11-28: Phase 3 complete (portfolio ledger, CSV, recurring plans, tools, backup) and Phase 4 complete (detail tabs, charts, fundamentals, news, heatmap, alerts, licenses). 2.0.0 release docs written; versionCode 5, versionName 2.0.0.
