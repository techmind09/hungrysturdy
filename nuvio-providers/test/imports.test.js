const test = require('node:test');
const assert = require('node:assert/strict');
const { multiHits, driveLinks } = require('../raghav');
const { searchCards, decodeTarget } = require('../wordpress');
const { normalizeStreams } = require('../resolver');
const { createProvider } = require('../eclipsia');

test('WordPress search cards stay on the search origin', () => {
  const html = '<div class="post-cards"><article><a title="Download Inception (2010)" href="/inception/">x</a></article><article><a title="Download Other" href="https://other.example/x">x</a></article></div>';
  assert.deepEqual(searchCards(html, 'https://site.example'), [
    { title: 'Inception (2010)', url: 'https://site.example/inception/' }
  ]);
  const encoded = Buffer.from('https://example.org/file.mp4').toString('base64');
  assert.equal(decodeTarget('https://site.example/?url=' + encodeURIComponent(encoded)), 'https://example.org/file.mp4');
});
test('MultiMovies search filters media type and external URLs', () => {
  const hits = multiHits({ results: [
    { type: 'movie', title: 'Inception', year: 2010, url: '/movie/1' },
    { type: 'tv', title: 'Other', url: '/tv/1' },
    { type: 'movie', title: 'External', url: 'https://other.example/' }
  ] }, 'https://example.org', 'movie');
  assert.deepEqual(hits, [{ title: 'Inception (2010)', url: 'https://example.org/movie/1' }]);
});
test('TheMoviesFlix selects the requested episode from encoded drive pages', () => {
  const html = '<h4>Episode 1</h4><p><a href="https://example.org/1">one</a></p><h4>Episode 2</h4><p><a href="https://example.org/2">two</a></p>';
  const encoded = '<script>const encoded = "' + Buffer.from(html).toString('base64') + '";</script>';
  assert.deepEqual(driveLinks(encoded, 2), ['https://example.org/2']);
});
test('normalization handles provider punctuation and explicit quality', () => {
  const [stream] = normalizeStreams([{ url: 'https://example.org/v', title: 'VixSrc (Eclipsia) • English', quality: '1080p' }], 'VixSrc (Eclipsia)');
  assert.equal(stream.quality, '1080p');
  assert.doesNotMatch(stream.name, /Eclipsia.*Eclipsia/);
  assert.throws(() => createProvider('../../outside'));
});
