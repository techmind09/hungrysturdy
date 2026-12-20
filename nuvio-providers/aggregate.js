const { providers } = require('./config');
const { resolve } = require('./resolver');

async function allStreams(identity) {
  const results = await Promise.allSettled(providers.map(([id]) => Promise.race([
    resolve(id, identity),
    new Promise(done => { const timer = setTimeout(() => done([]), 55000); timer.unref(); })
  ])));
  const seen = new Set();
  return results.flatMap(r => r.status === 'fulfilled' ? r.value : []).filter(s => {
    if (!s.url || seen.has(s.url)) return false;
    seen.add(s.url);
    return true;
  });
}
module.exports = { allStreams };
