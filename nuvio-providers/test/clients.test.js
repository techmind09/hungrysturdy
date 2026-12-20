const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

for (const platform of ['pc', 'mobile']) {
  test(platform + ' Streams and Providers have separate manifests', async () => {
    const dir = path.join(__dirname, '..', 'clients', platform);
    const providers = JSON.parse(fs.readFileSync(path.join(dir, 'manifest.json'), 'utf8'));
    const streamsDir = path.join(dir, 'streams');
    const streams = JSON.parse(fs.readFileSync(path.join(streamsDir, 'manifest.json'), 'utf8'));
    assert.equal(providers.name, 'HungrySturdy Providers');
    assert.equal(providers.scrapers.length, require('../manifest.json').scrapers.length);
    assert.equal(streams.name, 'HungrySturdy Streams');
    assert.equal(streams.scrapers.length, 1);
    let url;
    const context = { module: { exports: {} }, setTimeout: done => done(), fetch: async u => {
      url = u; return { ok: true, json: async () => ({ streams: [] }) };
    } };
    const code = fs.readFileSync(path.join(streamsDir, streams.scrapers[0].filename), 'utf8');
    const origin = /var BASE = "([^"]+)"/.exec(code)[1];
    const hosted = 'https://nuvio-hungrysturdy.onrender.com/hungrysturdy';
    if (platform === 'pc') assert.ok([hosted, 'http://127.0.0.1:7001'].includes(origin));
    else assert.ok(origin === hosted || /^http:\/\/[\d.]+:\d+$/.test(origin));
    vm.runInNewContext(code, context);
    await context.module.exports.getStreams('1396', 'tv', 2, 3);
    assert.equal(url, origin + '/aggregate/series/1396.json?season=2&episode=3');
  });
}
