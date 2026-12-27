// SPDX-License-Identifier: Apache-2.0
// The dashboard card's template. The app draws it, not these tests: they work
// out its expressions as the app's docs describe them and look at what is left.
'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');

const root = path.join(__dirname, '..');
const entry = JSON.parse(fs.readFileSync(path.join(root, 'kiosk-satellite-plugin.json'), 'utf8')).dashboard.cards[0];
const source = fs.readFileSync(path.join(root, 'assets', entry.template), 'utf8');
const template = JSON.parse(source);

// A key read from null is null in a template, where JavaScript throws.
function value(v, scope) {
  if (typeof v !== 'string' || v[0] !== '=') return v;
  const js = v.slice(1).replace(/\.(?=[a-z])/g, '?.').replace(/\[/g, '?.[');
  return new Function(...Object.keys(scope), 'return ' + js)(...Object.values(scope));
}
const SKIN = { text: 'text', muted: 'muted', primary: 'primary', border: 'border', dark: false };
const EMPTY = { name: 'To work', icon: 'mdi:train', calm: false, big: '', tone: 'normal', time: '', late: '', away: '', platform: '',
  note: '', small: '', cancelled: '', after: '', credit: '', fit: 22 };
const LARGE = { columns: 12, rows: 3 };
const scopeOf = (face, grid_options, commute = 'urgent') =>
  ({ config: { commute, grid_options }, skin: SKIN, size: { row: 56 }, data: { commutes: { [commute]: { ...EMPTY, ...face } } } });

// The texts a card draws, in order.
function texts(block, scope, out = []) {
  if (block.visible !== undefined && !value(block.visible, scope)) return out;
  if (block.type === 'text') {
    const t = Object.fromEntries(Object.entries(block).map(([k, v]) => [k, value(v, scope)]));
    if (t.text) out.push(t);
  }
  for (const child of [...(block.children || []), ...(block.child ? [block.child] : [])]) texts(child, scope, out);
  return out;
}
const words = (...args) => texts(template, scopeOf(...args)).map((t) => t.text);
const HINT = { big: 'leave in 4', tone: 'primary', time: '07:32', late: '+6', away: 'in 11 min', platform: 'pl. 3', small: 'pl. 3', after: 'then 07:47 · arrives 08:04' };

test('the card in the manifest: one setting, and the size it is added at', () => {
  assert.strictEqual(entry.name, 'Commute');
  assert.deepStrictEqual(entry.size, { columns: 6, rows: 2 });
  assert.strictEqual(entry.settings.length, 1);
  assert.strictEqual(entry.settings[0].default, 'urgent');
  assert.deepStrictEqual(entry.settings[0].options.map((o) => o.value), ['urgent', 'first', 'second', 'third'], 'as Card.URGENT and Card.PLACES');
  assert.ok(Buffer.byteLength(source) <= 64 * 1024, 'the limit for a template');
});

test('the template reads only what the plugin publishes', () => {
  const java = fs.readFileSync(path.join(root, 'src/org/missing_foss/commutebar/Card.java'), 'utf8');
  assert.match(java, /DATA = "commutes"/);
  const read = new Set([...source.matchAll(/data\.commutes\[config\.commute\]\.(\w+)/g)].map((m) => m[1]));
  assert.deepStrictEqual([...read].sort(), Object.keys(EMPTY).sort());
  for (const key of read) assert.ok(java.includes(`"${key}"`), key);
});

test('the small card: what to do, the departure, its delay and platform', () => {
  assert.deepStrictEqual(words(HINT, { columns: 6, rows: 2 }), ['To work', 'leave in 4', '07:32', '+6', 'pl. 3']);
  assert.deepStrictEqual(words(HINT, undefined), words(HINT, { columns: 6, rows: 2 }), 'no size stored: small');
  assert.deepStrictEqual(words(HINT, { columns: 12, rows: 2 }), words(HINT, { columns: 6, rows: 2 }), 'wide but low: small');
  assert.deepStrictEqual(words({ ...HINT, late: '', cancelled: '07:32 cancelled' }), ['To work', 'leave in 4', '07:32', '07:32 cancelled'], 'cancelled instead of the platform');
  assert.deepStrictEqual(words({ ...HINT, credit: 'Data from Entur' }).at(-1), 'Data from Entur');
});

test('the main line keeps its end: a small card takes the size the plugin worked out, a wide one has room', () => {
  const size = (grid) => texts(template, scopeOf({ ...HINT, big: 'partez dans 14', fit: 17 }, grid))[1].size;
  assert.deepStrictEqual([{ columns: 6, rows: 2 }, undefined, { columns: 12, rows: 2 }, { columns: 'full', rows: 2 }, LARGE].map(size), [17, 17, 22, 22, 34]);
});

test('a sentence in the last line wraps rather than lose its end', () => {
  const note = { big: 'today', small: 'dalle 17:00 alle 18:30', note: 'dalle 17:00 alle 18:30' };
  for (const grid of [{ columns: 6, rows: 2 }, LARGE]) assert.deepStrictEqual(texts(template, scopeOf(note, grid)).map((t) => t.max_lines), [undefined, undefined, 2]);
});

test('a compact dashboard draws its lines closer, so a wrapped note leaves room for the credit', () => {
  const heights = (row) => texts(template, { ...scopeOf({ big: '–', small: 'warte auf Abfahrten', credit: 'Daten: Entur' }), size: { row } }).map((t) => t.line_height);
  assert.deepStrictEqual(heights(48), [undefined, 1.15, 1.15, 1.15]);
  assert.deepStrictEqual(heights(56), [undefined, null, null, null], 'the app\'s own height');
});

test('the large card adds the minutes, the next one and the arrival', () => {
  const all = ['To work', 'leave in 4', '07:32', '+6', 'in 11 min', 'pl. 3', 'then 07:47 · arrives 08:04'];
  assert.deepStrictEqual(words(HINT, LARGE), all);
  assert.deepStrictEqual(words(HINT, { columns: 'full', rows: 3 }), all);
  assert.deepStrictEqual(words({ ...HINT, credit: 'Data from Entur' }, LARGE), [...all, 'Data from Entur'], 'the credit once');
  assert.deepStrictEqual(words({ big: '–', note: 'no departure in reach', small: 'no departure in reach', cancelled: '07:32 cancelled' }, LARGE),
    ['To work', '–', 'no departure in reach', '07:32 cancelled']);
});

test('the colours follow the tone, and leave now is legible on a dark dashboard', () => {
  const big = (tone, dark) => {
    const scope = scopeOf({ big: 'x', tone });
    scope.skin = { ...SKIN, dark };
    return texts(template, scope)[1].color;
  };
  assert.deepStrictEqual(['normal', 'primary', 'muted'].map((t) => big(t, false)), ['text', 'primary', 'muted']);
  assert.deepStrictEqual([big('alert', false), big('alert', true)], ['#ba1a1a', '#ffb4ab']);
});

test('each choice reads its own commute, and no data draws no words', () => {
  assert.deepStrictEqual(words({ big: '07:32' }, undefined, 'second'), ['To work', '07:32']);
  assert.deepStrictEqual(texts(template, { config: { commute: 'urgent' }, skin: SKIN, size: { row: 56 }, data: {} }), []);
});
