# Broker CSV import presets

Formats are auto-detected by header names (case-insensitive, punctuation-insensitive). Where a
column name was uncertain, the importer accepts common variants; the variants it accepts are
listed per preset. No real account numbers appear in the fixtures (`app/src/test/resources/`).

## Wealthsimple (existing)
- Source: Wealthsimple "Request a custom statement" holdings report and activity statement ([help.wealthsimple.com](https://help.wealthsimple.com/hc/en-ca/articles/35654428540571), community docs [looniee.ca](https://looniee.ca/import/wealthsimple), [sched3.ca](https://sched3.ca/guides/broker-import)). Confidence: high for activity, medium for holdings.
- Variants: Activity statement `Action` + `Amount`/`Description` + `Exchange Rate`/`Currency`; holdings report `Book Value` or `Market Value`+`Quantity`+`Account`.

## Questrade (activity / transactions export)
- Source: Questrade "Account Activity" export, columns corroborated by [journalplus.co](https://journalplus.co/integrations/questrade/). Confidence: high.
- Accepted headers: `Transaction Date` (or `Settlement Date` ignored), `Action` (`Buy`/`Sell`/`Dividend`/`Deposit`), `Symbol`, `Quantity` (sign-encoded: negative = sell), `Price`, `Gross Amount`/`Net Amount`, `Commission` (negative charge), `Currency`, `Activity Type`.
- Quirks: commission stored as a negative number is imported as a positive fee; a CAD row with a bare symbol gets `.TO`; cash rows (deposits, FX conversions) are skipped.

## Interactive Brokers (Flex / Activity trades CSV)
- Source: IBKR Activity Flex Query "Trades" section field list ([ibkrguides.com](https://www.ibkrguides.com/reportingreference/reportguide/tradesfq.htm), setup guide [acutic.io](https://acutic.io/blog/interactive-brokers-portfolio-export)). Confidence: high for field names, medium for which CSV the user exports (Flex vs Activity Statement).
- Accepted headers: `Buy/Sell` (side), `Symbol`, `Trade Date`/`Trade Time`, `Quantity` (negative = sell), `Trade Price`, `IB Commission` (or `Commission`, negative charge), `Net Cash`/`Trade Money`, `Currency`, `ListingExchange` (TSE gives `.TO`), `Level of Detail`.
- Quirks: a Flex CSV has one section per run; only Trades rows carry `Buy/Sell`; non-trade rows (`Other`, cash, corporate actions) are reported as unknown type and not imported. An Activity Statement Trades section has no `ListingExchange`, so a trade row with `CAD` currency still gets the `.TO` suffix.

## TD Direct Investing (activity)
- Source: TD WebBroker Activity CSV, 11 columns documented by [activeacb.ca](https://activeacb.ca/guide-td.html). Confidence: high.
- Accepted headers: `Trade Date` (or `Transaction Date`), `Settle Date` (ignored), `Description`, `Symbol`, `Action`, `Quantity`, `Price`, `Commission`, `Net Amount`, `Security Type`, `Currency`.
- Quirks: whole shares exported in scientific notation (`1E+2` = 100) are expanded; the file has no exchange column, so a CAD row's bare symbol gets `.TO`; commission is imported as a positive fee.

## RBC Direct Investing (activity)
- Source: RBC Direct Investing activity export, columns reported in the KDE `csvimporter` thread (community) and cross-checked with [portseido.com](https://support.portseido.com/export-trades/rbc-direct/). Confidence: medium — the exact header set varies between RBC file revisions.
- Accepted headers: `Transaction Date`, `Settlement Date` (ignored), `Activity Description` (side/type), `Description`, `Symbol`, `Quantity`, `Price`, `Price Currency`/`Total Currency`/`Currency`, `Total Amount`, `Commission`.
- Quirks: `Price Currency` decides the currency and the `.TO` suffix; transfer/deposit rows are skipped.

## Yahoo Finance portfolio export
- Source: Yahoo Finance "Download" of a portfolio ([help.yahoo.com](https://help.yahoo.com/kb/SLN15034.html)) and the header order seen in community importers ([gist.github.com/zetavg](https://gist.github.com/zetavg/3069787e24718add60d3d730d46bbfd4)). Confidence: medium — Yahoo's export is a position snapshot, not a transaction history.
- Accepted headers: `Symbol`, `Current Price`, `Date`, `Trade Date`, `Purchase Price`, `Quantity`, `Commission`.
- Quirks: the file is a holdings snapshot, so each row imports as an `OPENING_BALANCE` dated `Trade Date`, or the row's own `Date` when `Trade Date` is blank, and only the import day when both are blank (so a re-import on a later day can duplicate such an undated row); the `Quantity` column is used, not `Volume`; a symbol is taken verbatim (Yahoo suffixes like `.TO` are already present), so no suffix mapping is applied.
