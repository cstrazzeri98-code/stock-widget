# quoteSummary fixtures

One sample per instrument family: `aapl.json` (equity), `spy.json` (ETF), `gspc.json`
(index) and `btc-usd.json` (crypto). Each is a live `v10/finance/quoteSummary` response
captured verbatim (all requested modules, all fields, `fmt` strings included) so
`QuoteSummaryParserTest` pins the field names Yahoo actually sends. `earningsHistory` was
added to `QuoteSummaryParser.MODULES` after these snapshots were taken, so they do not
contain it; that module is exercised by the hand-written payloads in the test instead.

Capture procedure (public symbols only, no personal data, no credentials in the repo):

1. `GET https://fc.yahoo.com` and keep the `Set-Cookie` pairs. Its 404 is the normal answer.
2. `GET https://query2.finance.yahoo.com/v1/test/getcrumb` with those cookies. The endpoint
   serves plain text and answers **406** when the request only accepts `application/json`,
   which is why `YahooClient` sends `Accept: application/json, */*`.
3. `GET https://query2.finance.yahoo.com/v10/finance/quoteSummary/AAPL?modules=…&crumb=…`
   with the cookie and the crumb, and store the response body unchanged.

The files are frozen snapshots: the tests assert on their values, never on the formatting
strings. A re-capture means updating the expected values in `QuoteSummaryParserTest`.
