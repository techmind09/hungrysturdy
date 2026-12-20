const test = require('node:test');
const assert = require('node:assert/strict');
const { firstSuccessful } = require('../concurrency');

test('returns a successful mirror without waiting for a slow one', async () => {
  let release;
  const slow = new Promise(done => { release = done; });
  const result = await firstSuccessful(['slow', 'bad', 'good'], 2, async item => {
    if (item === 'slow') await slow;
    if (item === 'bad') throw Error('unavailable');
    return item === 'good' ? item : null;
  });
  assert.equal(result, 'good');
  release();
});

test('returns null when all mirrors fail', async () => {
  assert.equal(await firstSuccessful(['a', 'b'], 2, async () => null), null);
});
