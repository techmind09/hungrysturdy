const test = require('node:test');
const assert = require('node:assert/strict');
const { episodeLinks } = require('../upstream/providers/desi-wp');
const { episodeStream } = require('../upstream/providers/watchdrama');
const { manifest } = require('../stremio');
test('episode links remain in the requested season and episode', () => {
  const html = '<h3>Season 1</h3><h4>Ep01</h4><a href="https://example.org/1">Mirror</a><h4>Ep02</h4><a href="https://example.org/2">Mirror</a><h3>Season 2</h3><h4>Ep01</h4><a href="https://example.org/3">Mirror</a>';
  assert.deepEqual(episodeLinks(html, 2, 1).map(x => x.href), ['https://example.org/3']);
});
test('WatchDrama selects the requested episode', () => {
  const html = '{"episodes":[{"number":0,"episodeId":"a","title":"One","thumbnailUrl":"","streamUrl":"https://example.org/1"},{"number":1,"episodeId":"b","title":"Two","thumbnailUrl":"","streamUrl":"https://example.org/2"}]}';
  assert.equal(episodeStream(html, 2), 'https://example.org/2');
  assert.equal(episodeStream(html, 3), null);
});
test('Stremio manifest accepts IMDb and TMDB IDs', () => {
  assert.equal(manifest.resources[0].name, 'stream');
  assert.ok(manifest.idPrefixes.includes('tt'));
  assert.ok(manifest.idPrefixes.includes('tmdb:series:'));
});
