const { providers } = require('./config');
const { resolve } = require('./resolver');

async function allStreams(identity) {
  const results = new Array(providers.length);
  const deadline = process.env.RENDER || process.env.VERCEL ? 25000 : 55000;
  let timer;
  const tasks = providers.map(([id], index) => resolve(id, identity)
    .then(streams => { results[index] = streams; }).catch(() => {}));
  try {
    await Promise.race([
      Promise.all(tasks),
      new Promise(done => { timer = setTimeout(done, deadline); timer.unref(); })
    ]);
  } finally { clearTimeout(timer); }
  const seen = new Set();
  return results.filter(Boolean).flat().filter(s => {
    if (!s.url || seen.has(s.url)) return false;
    seen.add(s.url);
    return true;
  });
}
module.exports = { allStreams };
