'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const { KronicleBrainClient } = require('../packages/brain-api/dist/index.cjs');

test('built web panel assets exist and use Kompile palette', () => {
  const distDir = path.resolve(__dirname, '../apps/kronicle-brain-panels/dist');
  for (const f of ['index.html', 'main.js', 'styles.css']) {
    assert.ok(fs.existsSync(path.join(distDir, f)), `missing built asset: ${f}`);
  }
  const css = fs.readFileSync(path.join(distDir, 'styles.css'), 'utf8');
  assert.match(css, /#2563EB/);
  assert.match(css, /#1E3A8A/);
});

test('KronicleBrainClient sends runtime header and parses dashboard', async () => {
  let seenHeader = '';
  let seenUrl = '';
  const client = new KronicleBrainClient({
    baseUrl: 'http://127.0.0.1:9999',
    runtimeId: 'kronicle-test',
    fetchImpl: async (url, init) => {
      seenUrl = String(url);
      seenHeader = init.headers['X-Kronicle-Runtime-Id'];
      return {
        ok: true,
        status: 200,
        json: async () => ({
          workspaceRoot: '/tmp/kronicle',
          totalEntries: 3,
          inboxCount: 1,
          linkCount: 2,
          openThreadCount: 1,
          countsByKind: { note: 2, voice: 1 },
          recentEntries: [],
          topTopics: [],
          enabledIntegrations: ['obsidian', 'notion']
        }),
        text: async () => ''
      };
    }
  });

  const dash = await client.getDashboard();
  assert.equal(seenUrl, 'http://127.0.0.1:9999/api/kronicle/dashboard');
  assert.equal(seenHeader, 'kronicle-test');
  assert.equal(dash.totalEntries, 3);
});
