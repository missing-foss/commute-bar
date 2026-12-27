// SPDX-License-Identifier: Apache-2.0
// The manifest: the plugin's identity, what it may ask Kiosk Satellite for,
// and its icon in place and to the directory's rules.
'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');

const root = path.join(__dirname, '..');
const manifest = JSON.parse(fs.readFileSync(path.join(root, 'kiosk-satellite-plugin.json'), 'utf8'));

test('the manifest names the plugin, its entry class and the app version it needs', () => {
  assert.strictEqual(manifest.id, 'commute-bar');
  assert.strictEqual(manifest.name, 'Commute Bar');
  assert.match(manifest.version, /^\d+\.\d+\.\d+$/);
  // The dashboard card's data and the dashboard.cards event arrived by 2026.12.8.
  assert.strictEqual(manifest.minAppVersion, '2026.12.8');
  const entry = path.join(root, 'src', ...manifest.entryClass.split('.')) + '.java';
  assert.ok(fs.existsSync(entry), `${manifest.entryClass} has a source file`);
  assert.ok(!manifest.headless, 'the bar needs a screen');
});

test('the bar asks for overlays, passive reads, Home Assistant commands, its own readings and its card', () => {
  // host.read: the screen, presence and the HA sensors. ha: the entity registry and fetch_connections.
  // entities: the commutes' readings and leave_now. dashboard.card: the card and its data.
  assert.deepStrictEqual(manifest.capabilities, ['overlay', 'host.read', 'ha', 'entities', 'dashboard.card']);
});

test('the commands and the trigger the plugin answers to', () => {
  assert.deepStrictEqual(manifest.commands.map((c) => c.id), ['show', 'hide', 'refresh']);
  assert.deepStrictEqual(manifest.triggers.map((t) => t.id), ['leaveNow']);
});

test('the settings: the commutes list and the bar, with the defaults the proposal chose', () => {
  const byKey = Object.fromEntries(manifest.settings.map((s) => [s.key, s]));
  assert.deepStrictEqual(Object.keys(byKey), ['defaultNetwork', 'commutes', 'layout', 'edge', 'barForm', 'presence', 'overScreensaver']);
  // Starts on no network: no country is assumed. Each choice is a network a row can name itself.
  const network = byKey.defaultNetwork;
  assert.deepStrictEqual([network.type, network.group, network.default], ['select', 'Commutes', 'Choose a network']);
  assert.deepStrictEqual(network.options, ['Choose a network', 'Swiss open transport', 'Belgian rail (iRail)', 'Norway (Entur)']);
  const commutes = byKey.commutes;
  for (const option of network.options.slice(1)) assert.ok(commutes.fields.find((f) => f.key === 'source').options.includes(option), option);
  assert.strictEqual(commutes.type, 'list');
  assert.strictEqual(commutes.maxItems, 3);
  // Kiosk Satellite shows Duplicate next to Delete in the row editor; older
  // apps ignore the field.
  assert.strictEqual(commutes.duplicate, true);
  assert.deepStrictEqual(commutes.default, []);
  const row = Object.fromEntries(commutes.fields.map((f) => [f.key, f]));
  assert.deepStrictEqual(Object.keys(row), ['name', 'icon', 'source', 'haConnection', 'from', 'to', 'lines', 'arrival', 'walk', 'buffer', 'days',
    'window', 'condition', 'conditionState', 'minutes', 'tap']);
  // A new row follows Default network, so no country is assumed; saved rows keep the network they stored.
  assert.deepStrictEqual(row.source.options, ['Default network', 'Home Assistant', 'Swiss open transport', 'Belgian rail (iRail)', 'Norway (Entur)']);
  assert.strictEqual(row.source.default, 'Default network');
  assert.deepStrictEqual(row.haConnection.visibleWhen, { key: 'source', equals: 'Home Assistant' });
  assert.deepStrictEqual(row.lines.visibleWhen, { key: 'source', notEquals: 'Home Assistant' });
  assert.deepStrictEqual([row.arrival.type, row.arrival.default], ['boolean', false]);
  assert.deepStrictEqual(row.arrival.visibleWhen, { key: 'source', notEquals: 'Home Assistant' });
  assert.deepStrictEqual([row.lines.type, row.lines.default, row.lines.required], ['string', '', undefined]);
  for (const key of ['from', 'to']) {
    assert.deepStrictEqual([row[key].type, row[key].choices, row[key].required], ['string', undefined, true], key);
    assert.deepStrictEqual(row[key].visibleWhen, { key: 'source', notEquals: 'Home Assistant' }, key);
  }
  assert.deepStrictEqual([row.haConnection.type, row.haConnection.required, row.haConnection.includeHidden], ['entity', true, true]);
  // Connection offers sensors alone; Only when can follow any entity.
  assert.deepStrictEqual(row.haConnection.domains, ['sensor']);
  assert.deepStrictEqual([row.condition.type, row.condition.default, row.condition.includeHidden], ['entity', '', true]);
  assert.strictEqual(row.condition.domains, undefined);
  assert.deepStrictEqual(row.conditionState.visibleWhen, { key: 'condition', notEmpty: true });
  assert.strictEqual(row.conditionState.default, 'on');
  assert.ok(commutes.fields.length <= 16, 'a row has at most 16 fields');
  assert.strictEqual(row.icon.default, 'mdi:train');
  for (const [key, min, max, def] of [['walk', 0, 60, 5], ['buffer', 0, 15, 2], ['minutes', 1, 30, 15]]) {
    assert.deepStrictEqual([row[key].min, row[key].max, row[key].default, row[key].input], [min, max, def, 'field'], key);
  }
  // The same eleven options, in the same order, as Schedule.DAY_OPTIONS.
  assert.deepStrictEqual(row.days.options, ['Every day', 'Mon–Fri', 'Mon–Sat', 'Sat–Sun',
    'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday']);
  assert.strictEqual(row.days.default, 'Every day');
  assert.strictEqual(row.window.default, '06:45-08:15');
  assert.ok(row.name.required && row.window.required);
  assert.deepStrictEqual([row.tap.type, row.tap.default], ['action', {}]);
  assert.deepStrictEqual(byKey.layout.options, ['One line per commute', 'One rotating line']);
  assert.strictEqual(byKey.layout.default, 'One line per commute');
  assert.deepStrictEqual(byKey.edge.options, ['Top', 'Bottom']);
  assert.strictEqual(byKey.edge.default, 'Top');
  assert.deepStrictEqual(byKey.barForm.options, ['Always expanded', 'Small tab until tapped', 'Expand when someone is there', 'Off']);
  assert.strictEqual(byKey.barForm.default, 'Expand when someone is there');
  // The old switch stays declared, or an update would forget it was saved off, and never shows.
  assert.strictEqual(byKey.presence.default, true);
  assert.ok(!byKey.barForm.options.includes(byKey.presence.visibleWhen.equals));
  assert.strictEqual(byKey.overScreensaver.default, false);
  const all = [...manifest.settings, ...commutes.fields];
  for (const s of all) assert.ok(s.options === undefined || s.options.includes(s.default), `${s.key}: default is an option`);
});

test('the icon is a 256 by 256 PNG of at most 256 KB under assets/, with its SVG source', () => {
  const png = fs.readFileSync(path.join(root, 'assets', manifest.icon));
  assert.ok(png.length <= 256 * 1024, `${png.length} bytes`);
  assert.deepStrictEqual([...png.subarray(0, 8)], [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a], 'a PNG');
  assert.strictEqual(png.toString('ascii', 12, 16), 'IHDR');
  assert.deepStrictEqual([png.readUInt32BE(16), png.readUInt32BE(20)], [256, 256]);
  assert.ok(fs.existsSync(path.join(root, 'art', 'icon.svg')), 'the source is kept');
});

test('the description always credits Entur and its licence, which NLOD 2.0 asks for', () => {
  assert.match(manifest.description, /Norwegian data from Entur, under the Norwegian Licence for Open Government Data \(NLOD\) 2\.0\./);
});
