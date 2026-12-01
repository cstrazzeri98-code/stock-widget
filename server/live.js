// Live Activities: keeps one stock's price moving on a phone's Lock Screen and Dynamic Island
// while the app is closed, by sending Live Activity pushes as the price changes.
// The content state matches TickerAttributes.ContentState in ios/Shared/TickerActivity.swift.

const PREVIOUS_CLOSE_TTL = 30 * 60 * 1000;
// iOS ends a Live Activity after 8 hours; stop sending a little after that.
export const LIVE_LIFETIME = 8.5 * 60 * 60 * 1000;

const previousCloses = new Map(); // symbol -> { value, fetched }

/** The previous close from Yahoo, cached for half an hour, so the day's change can be shown. */
export async function previousClose(symbol, fetchImpl = fetch) {
  const cached = previousCloses.get(symbol);
  if (cached && Date.now() - cached.fetched < PREVIOUS_CLOSE_TTL) return cached.value;
  // Remember the attempt first, so a failing lookup isn't retried on every tick.
  previousCloses.set(symbol, { value: cached?.value ?? null, fetched: Date.now() });
  try {
    const response = await fetchImpl(`https://query1.finance.yahoo.com/v8/finance/chart/${encodeURIComponent(symbol)}?range=1d&interval=1d`,
      { headers: { 'user-agent': 'Mozilla/5.0' }, signal: AbortSignal.timeout(10_000) });
    const meta = (await response.json())?.chart?.result?.[0]?.meta;
    const value = meta?.chartPreviousClose ?? meta?.previousClose ?? null;
    if (Number.isFinite(value) && value > 0) previousCloses.set(symbol, { value, fetched: Date.now() });
    return previousCloses.get(symbol).value;
  } catch (error) {
    console.error(`previous close ${symbol}:`, error.message);
    return cached?.value ?? null;
  }
}

/** The Live Activity push body for a price. */
export function livePayload(price, previous, now = Date.now()) {
  const change = previous ? price - previous : null;
  const state = { price, updated: now / 1000 };
  if (change !== null) {
    state.change = Number(change.toFixed(6));
    state.changePercent = Number(((change / previous) * 100).toFixed(4));
  }
  return {
    aps: {
      timestamp: Math.floor(now / 1000),
      event: 'update',
      'content-state': state,
      // Shown as "Not updating" if nothing newer arrives in five minutes.
      'stale-date': Math.floor(now / 1000) + 300,
    },
  };
}

/** Whether an activity is due a new price: it changed, and the last push was long enough ago. */
export function due(entry, price, now, interval) {
  return price !== entry.lastPrice && now - (entry.lastSent ?? 0) >= interval;
}
