import assert from 'node:assert/strict';
import { test } from 'node:test';
import { decodeYahoo, parseCoinbase } from './feeds.js';
import { check, sanitize } from './rules.js';

const ladder = { id: 'A1B2C3D4', symbol: 'BTC-USD', low: 60000, high: 100000, step: 500, repeats: true, enabled: true };

test('ladder crossings match the iOS app', () => {
  const s = {};
  const at = (price, now = 0) => check(ladder, s, price, now)?.level ?? null;
  assert.equal(at(59800), null); // first price is only a reference
  assert.equal(at(59900), null);
  assert.deepEqual(check(ladder, s, 60010, 0), { level: 60000, rising: true });
  assert.equal(at(60400), null);
  assert.equal(at(61700), 61500); // a jump reports the furthest level
  assert.equal(at(61500), null); // same level inside the quiet period
  assert.equal(at(61600), null);
  assert.equal(at(61400, 400_000), 61500);
  assert.equal(at(60900, 400_000), 61000);
  assert.equal(at(59000, 400_000), 60000);
  assert.equal(at(58000, 400_000), null);
  assert.equal(at(101000, 900_000), 100000);
  assert.equal(at(102000, 900_000), null);
  assert.equal(at(100000, 1_900_000), 100000);
  assert.equal(at(60500, 2_900_000), 60500);
});

test('single price', () => {
  const rule = { ...ladder, low: 200, high: 200, step: 0, repeats: true };
  const s = {};
  check(rule, s, 210, 0);
  assert.deepEqual(check(rule, s, 199, 0), { level: 200, rising: false });
  assert.deepEqual(check(rule, s, 201, 301_000), { level: 200, rising: true });
});

test('sanitize rejects bad input', () => {
  assert.ok(sanitize(ladder));
  assert.equal(sanitize({ ...ladder, symbol: 'btc usd' }), null);
  assert.equal(sanitize({ ...ladder, step: 1 }), null); // 40001 levels
  assert.equal(sanitize({ ...ladder, low: 'x' }), null);
  assert.equal(sanitize({ ...ladder, id: '../etc' }), null);
});

test('feed parsers', () => {
  // field 1 "BTC-USD", field 2 float 59831.97
  const price = Buffer.alloc(4);
  price.writeFloatLE(59831.97);
  const message = Buffer.concat([Buffer.from([0x0a, 7]), Buffer.from('BTC-USD'), Buffer.from([0x15]), price, Buffer.from([0x18, 0x01])]);
  assert.deepEqual(decodeYahoo(message), { symbol: 'BTC-USD', price: 59831.97 });
  assert.deepEqual(parseCoinbase('{"type":"ticker","product_id":"BTC-USD","price":"60000.5"}'), { symbol: 'BTC-USD', price: 60000.5 });
  assert.equal(parseCoinbase('{"type":"heartbeat","product_id":"BTC-USD"}'), null);
});

import { due, livePayload } from './live.js';

test('live activity payload carries price and day change', () => {
  const payload = livePayload(110, 100, 1_700_000_000_000);
  assert.equal(payload.aps.event, 'update');
  assert.equal(payload.aps['content-state'].price, 110);
  assert.equal(payload.aps['content-state'].change, 10);
  assert.equal(payload.aps['content-state'].changePercent, 10);
  assert.equal(payload.aps['content-state'].updated, 1_700_000_000);
  assert.equal(payload.aps['stale-date'], 1_700_000_300);
  assert.equal(livePayload(5, null).aps['content-state'].change, undefined);
});

test('live activity updates are throttled and skip unchanged prices', () => {
  const entry = { lastSent: 1000, lastPrice: 10 };
  assert.equal(due(entry, 11, 3000, 5000), false);
  assert.equal(due(entry, 10, 9000, 5000), false);
  assert.equal(due(entry, 11, 9000, 5000), true);
});
