# Wealthsimple Data Access Research for Stock Widget

## Executive Summary
Wealthsimple does **not** offer an official public/partner API for retail users. The only official data-sharing routes are through regulated open banking aggregators (Flinks, Plaid) which require institutional partnerships — not feasible for a solo open-source Android app. Unofficial reverse-engineered GraphQL APIs exist but violate ToS, require credential storage, handle 2FA poorly, and break frequently. File exports (CSV holdings report, activity statements) are the only safe, ToS-compliant path.

---

## 1. Official Public / Partner API, OAuth, Open Banking

### 1.1 No Official Public API
- Wealthsimple has **no public developer portal, no OAuth, no documented REST/GraphQL API** for retail users.
- The APIs.io provider page lists Wealthsimple but shows **zero official endpoints** — only community reverse-engineering efforts ([apis.io/providers/wealthsimple](https://apis.io/providers/wealthsimple/#rating)).
- Wealthsimple's own help center confirms they use **Flinks and Plaid** as aggregators to *pull* data *from other institutions into* Wealthsimple, not to expose Wealthsimple data outward ([help.wealthsimple.com/hc/en-ca/articles/12626962738971](https://help.wealthsimple.com/hc/en-ca/articles/12626962738971-Understand-how-Wealthsimple-uses-Flinks-or-Plaid-to-securely-retrieve-your-financial-information)).

### 1.2 Canadian Open Banking / Consumer-Driven Banking
- Canada's Consumer-Driven Banking Framework (Bill C-365, 2024) is **not yet fully implemented**; final regulations expected 2025–2026 ([dlapiper.com/en/insights/publications/2025/04/introduction-to-open-banking-in-canada](https://www.dlapiper.com/en/insights/publications/2025/04/introduction-to-open-banking-in-canada)).
- Wealthsimple submitted comments to Finance Canada advocating for the framework but **does not currently expose a consumer-facing API** under it ([newsroom.wealthsimple.com/submission-to-finance-canada-on-the-consumer-driven-banking-regulations](https://newsroom.wealthsimple.com/submission-to-finance-canada-on-the-consumer-driven-banking-regulations)).
- Even when live, the framework targets **accredited data recipients** (fintechs with security audits, insurance) — not individual developers or open-source apps.

### 1.3 Aggregators (Plaid, Flinks, SnapTrade, Wealthica, Mint successors)
| Aggregator | Wealthsimple Support | Access Model | Feasibility for This App |
|------------|---------------------|--------------|--------------------------|
| **Plaid** | ✅ (via Flinks partnership) | Institutional only; requires contract, security review, per-user OAuth | ❌ Not accessible to solo dev |
| **Flinks** | ✅ Native Canadian aggregator | Institutional only; Wealthsimple is a Flinks *customer*, not a data provider via Flinks | ❌ |
| **SnapTrade** | ✅ Lists Wealthsimple integration | B2B API for fintechs; requires partnership agreement, compliance review | ❌ |
| **Wealthica** | ✅ Community-driven aggregator | User connects credentials to Wealthica; Wealthica offers *their own* API (paid) | ⚠️ Indirect; adds dependency, cost, ToS risk |
| **Monarch/Simplifi/etc.** | ✅ Via aggregators | Consumer apps, no developer API | ❌ |

**Conclusion**: No aggregator offers a free, no-server, on-device integration path for an open-source Android app.

---

## 2. Unofficial Routes (Reverse-Engineered GraphQL, Community Libraries)

### 2.1 Known Libraries
| Library | Language | Last Update | Method |
|---------|----------|-------------|--------|
| **bufutda/wealthsimple-api** | Node.js / TypeScript | 2024 | Reverse-engineered GraphQL (api.wealthsimple.com) |
| **gboudreau/ws-api-python** (ws-api on PyPI) | Python | 2024 | Reverse-engineered GraphQL |
| **EmilMaric/ws-rebalancer** | Python | 2023 | Uses ws-api-python |
| **noahwoodin/Wealthsimple-API-Python** | Python | 2022 | Similar approach |
| **ImranR98/Wealthsimpleton** | Python | 2023 | Scrapes activity history |
| **smankoo/wealthsimple-export** | Firefox Extension | 2023 | Browser automation (Selenium) |

### 2.2 Authentication Flow (from bufutda/wealthsimple-api AUTHENTICATION.md)
1. POST email/password to GraphQL `login` mutation → returns session token **or** MFA challenge
2. If MFA enabled (TOTP/Authy/SMS), must submit `mfaCode` + `deviceId` (persistent device fingerprint)
3. Session cookie/token used for subsequent GraphQL queries
4. **No OAuth, no refresh tokens, no scoped permissions** — full account access with stored credentials

### 2.3 Data Available via GraphQL (from bufutda/wealthsimple-api API.md & ws-api-python)
- **Accounts**: list (TFSA, RRSP, Personal, Crypto, Cash), balances, currency
- **Holdings**: symbol, quantity, market value, book value, gain/loss, currency
- **Positions**: same as holdings with more detail
- **Activities/Transactions**: buys, sells, dividends, deposits, withdrawals, transfers
- **Recurring Investments**: "Auto-deposit" schedules (amount, frequency, target account, asset allocation)
- **Orders**: place/cancel (Trade only, not Invest)

### 2.4 Risks & Drawbacks
| Risk | Severity | Details |
|------|----------|---------|
| **ToS Violation** | 🔴 Critical | Wealthsimple ToS §3.2 / §10.3 prohibits "automated access, scraping, reverse engineering APIs" ([wealthsimple.com/en-ca/legal/terms](https://www.wealthsimple.com/en-ca/legal/terms), [tosdr.org/service/11684](https://tosdr.org/es/service/11684), [edit.tosdr.org/points/319343](https://edit.tosdr.org/points/319343)). ToS;DR rates Wealthsimple "Grade E" for "you may not use automated means to access the Service". |
| **Credential Storage** | 🔴 Critical | App must store email + password (+ TOTP secret) on device. No token rotation; compromise = full account takeover. |
| **2FA Handling** | 🟠 High | TOTP requires storing secret; SMS/email codes need user interaction each login; device fingerprinting breaks on app reinstall/device change. |
| **Account Lockout** | 🟠 High | Repeated failed logins trigger security locks; Wealthsimple support may flag "suspicious activity". |
| **Breakage** | 🟠 High | GraphQL schema changes without notice; community libraries lag; no versioning/SLA. |
| **Legal/Reputational** | 🟡 Medium | Open-source app distributing ToS-violating code could face DMCA/takedown; users' accounts at risk. |
| **No Official Support** | 🟡 Medium | Wealthsimple will not help; may actively block known scraper IPs/user-agents. |

**UNVERIFIED**: Exact GraphQL schema, current endpoint stability, whether Wealthsimple actively blocks known scraper signatures.

---

## 3. File Exports (Official, ToS-Compliant)

### 3.1 Monthly Statements (PDF)
- **Location**: Wealthsimple app/web → Documents → Monthly Statements
- **Content**: Account summary, holdings snapshot, transactions, fees, interest
- **Frequency**: Monthly, auto-generated
- **Parsing**: PDF → text extraction (fragile; layout changes); not machine-readable

### 3.2 Custom Holdings Report (CSV) — **Recommended Primary Source**
- **How to generate** ([help.wealthsimple.com/hc/en-ca/articles/35654428540571](https://help.wealthsimple.com/hc/en-ca/articles/35654428540571-Request-a-custom-statement)):
  1. Web/app → Account → Documents → "Request a custom statement"
  2. Select "Holdings report" → Choose date → Generate → Download CSV
- **Columns** (per community docs & Looniee/Wealth Rebalancer import specs):
  | Column | Example |
  |--------|---------|
  | `Account` | "TFSA" |
  | `Symbol` | "VFV.TO" |
  | `Name` | "Vanguard S&P 500 Index ETF" |
  | `Quantity` | "12.3456" |
  | `Market Value` | "1234.56" |
  | `Book Value` | "1100.00" |
  | `Gain/Loss ($)` | "134.56" |
  | `Gain/Loss (%)` | "12.23%" |
  | `Currency` | "CAD" |
  | `Exchange` | "TSX" |
- **Limitations**: Snapshot only (no transaction history); manual download required; no API to automate.

### 3.3 Activity/Transactions Export (CSV)
- **How to generate**: Same "Request a custom statement" → "Activity statement" / "Transaction history"
- **Columns** (per sched3.ca guide & Looniee import):
  | Column | Example |
  |--------|---------|
  | `Date` | "2024-01-15" |
  | `Action` | "Buy" / "Sell" / "Dividend" / "Deposit" / "Withdrawal" |
  | `Symbol` | "VFV.TO" |
  | `Description` | "Vanguard S&P 500 Index ETF" |
  | `Quantity` | "10" |
  | `Price` | "100.50" |
  | `Amount` | "-1005.00" |
  | `Currency` | "CAD" |
  | `Exchange Rate` | "1.0" (for USD trades) |
  | `Account` | "TFSA" |
- **Limitations**: Manual download; no recurring-investment metadata (auto-deposits show as generic "Deposit").

### 3.4 Recurring Investments (Auto-Deposits)
- **No dedicated CSV export**.
- Workaround: Filter Activity CSV for recurring "Deposit" entries (same amount, same schedule) — **heuristic, unreliable**.
- Weekly/biweekly/monthly auto-deposits configured per account in app; target allocation managed by Wealthsimple Invest (robo-advisor) — not user-selectable per symbol.

---

## 4. Recommendation (Ranked by Safety × Effort)

| Rank | Approach | Safety | Effort | Verdict |
|------|----------|--------|--------|---------|
| **1** | **Manual CSV Import (Holdings + Activity)** | ✅ Full ToS compliance; zero credential risk; user-controlled | Low (build CSV parser + file picker) | **RECOMMENDED** — Only viable path for this app's constraints (no server, open-source, privacy-first). |
| 2 | **User pastes CSV text / shares file via Android Storage Access Framework** | ✅ Same as #1; slightly better UX | Low-Medium | Good alternative UX for #1. |
| 3 | **Wealthica API (user connects Wealthsimple → Wealthica → your app calls Wealthica)** | ⚠️ Adds 3rd party; Wealthica ToS may forbid re-distribution; paid tiers | High (OAuth flow, server needed for token storage) | ❌ Violates "no server" constraint. |
| 4 | **Unofficial GraphQL (ws-api-python ported to Kotlin)** | 🔴 ToS violation; credential storage; 2FA fragility; breakage | High (reverse-engineer, maintain, handle MFA) | **STRONGLY DISCOURAGED** — Incompatible with app's principles. |
| 5 | **Browser automation (Playwright/Selenium via server)** | 🔴 Same as #4 + server infra | Very High | ❌ Violates all constraints. |
| 6 | **Wait for Canadian Open Banking API** | ✅ Future official path | Unknown (years) | Not actionable today. |

---

## 5. Implementation Sketch for Recommended Approach (CSV Import)

```kotlin
// 1. User downloads "Holdings report" CSV from Wealthsimple web/app
// 2. App uses ActivityResultContracts.OpenDocument() to pick CSV
// 3. Parse with OpenCSV / Kotlinx.csv
// 4. Map to internal Holding / WatchItem models
// 5. For recurring investments: user manually enters schedule (amount, frequency, target account) in app settings
// 6. Refresh: user re-imports CSV periodically (weekly/monthly)
```

**Data gaps vs. API**:
- Real-time quotes → use existing YahooClient
- Recurring investment details → manual entry (one-time setup)
- Transaction history → optional Activity CSV import for cost-basis tracking

---

## 6. Sources Summary

| # | Claim | Source |
|---|-------|--------|
| 1 | No official public API | [apis.io/providers/wealthsimple](https://apis.io/providers/wealthsimple/#rating) |
| 2 | Wealthsimple uses Flinks/Plaid to pull data in, not expose out | [help.wealthsimple.com/hc/en-ca/articles/12626962738971](https://help.wealthsimple.com/hc/en-ca/articles/12626962738971-Understand-how-Wealthsimple-uses-Flinks-or-Plaid-to-securely-retrieve-your-financial-information) |
| 3 | Canadian open banking not yet live for retail APIs | [dlapiper.com](https://www.dlapiper.com/en/insights/publications/2025/04/introduction-to-open-banking-in-canada) |
| 4 | Wealthsimple submission to Finance Canada | [newsroom.wealthsimple.com](https://newsroom.wealthsimple.com/submission-to-finance-canada-on-the-consumer-driven-banking-regulations) |
| 5 | SnapTrade Wealthsimple integration (B2B only) | [snaptrade.com/brokerage-integrations/wealthsimple-api](https://snaptrade.com/brokerage-integrations/wealthsimple-api) |
| 6 | bufutda/wealthsimple-api (unofficial GraphQL) | [github.com/bufutda/wealthsimple-api](https://github.com/bufutda/wealthsimple-api) |
| 7 | gboudreau/ws-api-python (unofficial Python lib) | [github.com/gboudreau/ws-api-python](https://github.com/gboudreau/ws-api-python) |
| 8 | Wealthsimple ToS prohibits automated access/scraping | [wealthsimple.com/en-ca/legal/terms](https://www.wealthsimple.com/en-ca/legal/terms), [tosdr.org/service/11684](https://tosdr.org/es/service/11684), [edit.tosdr.org/points/319343](https://edit.tosdr.org/points/319343) |
| 9 | Custom holdings report CSV export steps | [help.wealthsimple.com/hc/en-ca/articles/35654428540571](https://help.wealthsimple.com/hc/en-ca/articles/35654428540571-Request-a-custom-statement) |
| 10 | CSV columns for holdings/activity (community docs) | [looniee.ca/import/wealthsimple](https://looniee.ca/import/wealthsimple#why-a-file), [wealthrebalancer.com/blog-export-csv.html](https://www.wealthrebalancer.com/blog-export-csv.html), [sched3.ca/guides/broker-import](https://sched3.ca/guides/broker-import) |
| 11 | Firefox extension wealthsimple-export (browser automation) | [github.com/smankoo/wealthsimple-export](https://github.com/smankoo/wealthsimple-export) |
| 12 | Wealthica API (paid, indirect) | [wealthica.com](https://wealthica.com) |
| 13 | Flinks End User Agreement (Wealthsimple as Flinks customer) | [wealthsimple.com/fr-ca/legal/flinks](https://www.wealthsimple.com/fr-ca/legal/flinks) |

---

## 7. Final Notes

- **UNVERIFIED**: Exact current GraphQL schema, whether Wealthsimple rate-limits/blocks scraper IPs, whether 2FA device fingerprint survives app updates.
- **UNVERIFIED**: Whether Wealthsimple Invest (robo-advisor) holdings report includes look-through ETF holdings or just the wrapper fund.
- **Action**: Implement CSV import (holdings + optional activity) as a "Wealthsimple Import" feature in Settings. Document manual steps for users. Do not pursue unofficial API.