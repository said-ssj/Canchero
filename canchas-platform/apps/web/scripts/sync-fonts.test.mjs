import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { collectAppIcons, syncPreloadVersions } from './sync-fonts.mjs';

test('includes every current weather condition in the local font request', () => {
  const icons = collectAppIcons();
  for (const icon of ['cloud', 'clear_day', 'clear_night', 'partly_cloudy_day',
    'partly_cloudy_night', 'foggy', 'rainy', 'weather_snowy', 'thunderstorm', 'umbrella']) {
    assert.ok(icons.includes(icon), `Missing weather glyph: ${icon}`);
  }
});

test('collects conditional icon branches without collecting conditions or visible labels', () => {
  const prefix = path.join(tmpdir(), 'canchero-icon-test-');
  const directory = mkdtempSync(prefix);
  try {
    writeFileSync(path.join(directory, 'weather.ts'), `
      const weather = {icon: condition === 'not_an_icon' ? 'cloud' : (day ? 'light_mode' : 'dark_mode'), text: 'not_a_glyph'};
      const statusIcon = enabled ? 'check_circle' : 'cancel';
    `);
    writeFileSync(path.join(directory, 'view.html'), `<mat-icon>{{ active ? 'toggle_on' : 'toggle_off' }}</mat-icon>`);
    const icons = collectAppIcons(directory);
    for (const icon of ['cloud', 'light_mode', 'dark_mode', 'check_circle', 'cancel', 'toggle_on', 'toggle_off']) {
      assert.ok(icons.includes(icon), icon);
    }
    assert.ok(!icons.includes('not_an_icon'));
    assert.ok(!icons.includes('not_a_glyph'));
  } finally {
    assert.ok(path.resolve(directory).startsWith(path.resolve(prefix)));
    rmSync(directory, { recursive: true, force: true });
  }
});

test('el preload usa la misma URL versionada que @font-face', () => {
  const css = "src: url('/fonts/a-b.woff2?v=abc123') format('woff2');";
  const html = '<link rel="preload" href="/fonts/a-b.woff2" /><link href="/fonts/otra.woff2?v=111" />';
  assert.equal(
    syncPreloadVersions(html, css),
    '<link rel="preload" href="/fonts/a-b.woff2?v=abc123" /><link href="/fonts/otra.woff2?v=111" />',
  );
});
