const test = require('node:test');
const assert = require('node:assert/strict');
const { createAggregate } = require('../aggregate');

test('returns early results while slow providers continue and shares searches', async () => {
  let release;
  const slow = new Promise(done => { release = done; });
  const calls = [];
  const aggregate = createAggregate({
    entries: [['slow'], ['sflix'], ['other']], concurrency: 2, firstWait: 100, grace: 1,
    search: async id => {
      calls.push(id);
      if (id === 'slow') await slow;
      return [{ url: 'https://example.org/' + id }];
    }
  });
  const identity = { type: 'movie', id: '123' };
  const first = await aggregate(identity);
  assert.ok(first.some(s => s.url.endsWith('/sflix')));
  const second = await aggregate(identity);
  assert.ok(second.length >= first.length);
  assert.equal(calls.filter(x => x === 'sflix').length, 1);
  release();
});

test('empty searches time out and duplicate URLs are removed', async () => {
  const aggregate = createAggregate({
    entries: [['a'], ['b']], firstWait: 20, grace: 1,
    search: async () => [{ url: 'https://example.org/shared' }]
  });
  assert.equal((await aggregate({ id: '1' })).length, 1);
  const hanging = createAggregate({
    entries: [['a']], firstWait: 5, search: () => new Promise(() => {})
  });
  assert.deepEqual(await hanging({ id: '2' }), []);
});

test('a hanging provider does not prevent later providers from being searched', async () => {
  const aggregate = createAggregate({
    entries: [['hang'], ['available']], concurrency: 1, providerWait: 10,
    firstWait: 100, grace: 1,
    search: id => id === 'hang' ? new Promise(() => {}) : Promise.resolve([{ url: 'https://example.org/available' }])
  });
  assert.equal((await aggregate({ id: '3' }))[0].url, 'https://example.org/available');
});
