const test = require('node:test');
const assert = require('node:assert/strict');
const { resolveMetadata, setContextResolvers } = require('../metadata');

test('TMDB lookup retries and retains the original title', async () => {
  let calls = 0;
  setContextResolvers(async () => ++calls === 1 ? null : {
    title: 'Example', originalTitle: 'Original', year: '2003', imdbId: 'tt123'
  });
  const context = await resolveMetadata({ type: 'movie', id: 'tmdb:movie:122', season: null, episode: null });
  assert.equal(calls, 2);
  assert.equal(context.title, 'Example');
  assert.deepEqual(context.altTitles, ['Original']);
});

test('failed mounted lookup does not call its own HTTP endpoint', async () => {
  let calls = 0;
  setContextResolvers(async () => { calls++; return null; });
  assert.equal(await resolveMetadata({ type: 'movie', id: 'tmdb:movie:122' }), null);
  assert.equal(calls, 2);
});
