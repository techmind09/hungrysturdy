const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const { parseIdentity } = require('../identity');
const { titleMatches } = require('../matching');
const { normalizeStreams, modules } = require('../resolver');
const { providers } = require('../config');
const { resolveMetadata } = require('../metadata');

test('HungrySturdy catalog IDs resolve to a dated title', async () => {
  const slug = 'https://vegamoviez.cv/inception-2010-hindi-dubbed-full-hd/';
  const id = 'vega:' + Buffer.from(slug).toString('base64url');
  const meta = await resolveMetadata(parseIdentity('movie', id));
  assert.equal(meta.title, 'inception');
  assert.equal(meta.year, '2010');
});

test('movie and series identifiers preserve episode coordinates', () => {
  assert.deepEqual(parseIdentity('movie', 'vega:aHR0cHM6Ly9leGFtcGxlLmNvbS9h'), {
    type: 'movie', id: 'vega:aHR0cHM6Ly9leGFtcGxlLmNvbS9h', season: null, episode: null
  });
  assert.deepEqual(parseIdentity('movie', '27205'), { type: 'movie', id: 'tmdb:movie:27205', season: null, episode: null });
  assert.deepEqual(parseIdentity('tv', 'tmdb:series:1396:2:3'), { type: 'series', id: 'tmdb:series:1396', season: 2, episode: 3 });
  assert.deepEqual(parseIdentity('series', 'tt0903747:2:3'), { type: 'series', id: 'tt0903747', season: 2, episode: 3 });
  assert.equal(parseIdentity('movie', 'tmdb:series:1396'), null);
  assert.equal(parseIdentity('series', '1396', 0, -1), null);
});

test('title matching rejects different titles and years', () => {
  assert.equal(titleMatches('Inception (2010) 1080p Hindi', 'Inception', '2010'), true);
  assert.equal(titleMatches('Inception (2018)', 'Inception', '2010'), false);
  assert.equal(titleMatches('Inception 2 (2010)', 'Inception', '2010'), false);
  assert.equal(titleMatches('The Batman (2022)', ['The Batman', 'Batman'], '2022'), true);
  assert.equal(titleMatches('君の名は。', '君の名は。', '2016'), true);
});

test('stream normalization retains request headers and deduplicates', () => {
  const result = normalizeStreams([
    { url: 'https://example.org/a.m3u8', name: '1080p', behaviorHints: { proxyHeaders: { request: { Referer: 'https://example.org/' } } } },
    { url: 'https://example.org/a.m3u8' }, { url: 'file:///tmp/a' }
  ], 'Test');
  assert.equal(result.length, 1);
  assert.equal(result[0].headers.Referer, 'https://example.org/');
  assert.equal(result[0].quality, '1080p');
});

test('different mirrors and languages remain visible in stream names', () => {
  const streams = normalizeStreams([
    { url: 'https://example.org/a', title: 'Sflix • Hindi dub [MP4 1080p]' },
    { url: 'https://example.org/b', title: 'Sflix • French dub [MP4 1080p]' },
    { url: 'https://example.org/c', title: 'Sflix • Hindi dub [MP4 1080p]' }
  ], 'Sflix');
  assert.match(streams[0].name, /Hindi dub MP4.*1080p/);
  assert.match(streams[1].name, /French dub MP4.*1080p/);
  assert.match(streams[2].name, /#2$/);
});

test('manifest and generated plugins expose all configured providers', async () => {
  const manifest = require('../manifest.json');
  assert.equal(manifest.scrapers.length, providers.length);
  for (const [id] of providers) {
    assert.equal(typeof modules[id].getStreamsForTitle, 'function');
    const code = fs.readFileSync(path.join(__dirname, '..', 'providers', id + '.js'), 'utf8')
      .replace('__HUNGRY_RESOLVER_ORIGIN__', 'http://localhost:7001');
    let url;
    const context = { module: { exports: {} }, fetch: async u => { url = u; return { ok: true, json: async () => ({ streams: [] }) }; } };
    vm.runInNewContext(code, context);
    await context.module.exports.getStreams('123', 'tv', 2, 3);
    assert.equal(url, `http://localhost:7001/resolve/${id}/series/123.json?season=2&episode=3`);
  }
});
