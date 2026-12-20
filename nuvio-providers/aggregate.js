const { providers } = require('./config');
const { resolve, canonicalIdentity } = require('./resolver');

// Return the first available sources promptly while the remaining searches warm the cache.
function createAggregate({ search = resolve, entries = providers, firstWait = 14000,
  grace = 1600, concurrency = 8, providerWait = 15000, searchWindow = 60000,
  ttl = 90000, emptyTtl = 2000 } = {}) {
  const cache = new Map();
  const priority = ['hdhub4u', 'sflix', 'vegamovies', 'rogmovies', 'play4u', 'kmmovies', 'india4movies', 'prmovies', 'eclkarnis', 'eclfyron', 'eclesvyl'];
  const ordered = [...entries].sort(([a], [b]) => {
    const rank = id => { const i = priority.indexOf(id); return i < 0 ? priority.length : i; };
    return rank(a) - rank(b);
  });
  function snapshot(job) {
    const seen = new Set();
    return job.results.flat().filter(s => {
      if (!s || !s.url || seen.has(s.url)) return false;
      seen.add(s.url); return true;
    });
  }
  function start(identity) {
    let notify;
    const first = new Promise(done => { notify = done; });
    const job = { results: [], first, finished: false, until: Date.now() + ttl };
    let next = 0, found = false;
    const searchUntil = Date.now() + searchWindow;
    async function worker() {
      while (next < ordered.length && Date.now() < searchUntil) {
        const index = next++;
        let timer;
        try {
          const streams = await Promise.race([
            search(ordered[index][0], identity),
            new Promise(done => { timer = setTimeout(() => done([]), providerWait); })
          ]);
          if (Array.isArray(streams) && streams.length) {
            job.results[index] = streams;
            if (!found) { found = true; notify(); }
          }
        } catch {} finally { clearTimeout(timer); }
      }
    }
    Promise.all(Array.from({ length: Math.min(concurrency, ordered.length) }, worker)).then(() => {
      job.finished = true;
      job.until = Date.now() + (found ? ttl : emptyTtl);
      notify();
    });
    return job;
  }
  return async function allStreams(identity) {
    if (/^tt[0-9]+$/.test(identity.id)) {
      let timer;
      try {
        identity = await Promise.race([
          canonicalIdentity(identity),
          new Promise(done => { timer = setTimeout(() => done(identity), 2500); })
        ]);
      } finally { clearTimeout(timer); }
    }
    const key = JSON.stringify(identity);
    let job = cache.get(key);
    if (!job || job.until <= Date.now()) {
      if (cache.size >= 80) cache.delete(cache.keys().next().value);
      job = start(identity);
      cache.set(key, job);
    }
    if (job.finished) return snapshot(job);
    let timer;
    if (!snapshot(job).length) {
      try {
        await Promise.race([job.first, new Promise(done => { timer = setTimeout(done, firstWait); })]);
      } finally { clearTimeout(timer); }
    }
    if (!job.finished && snapshot(job).length) {
      await new Promise(done => setTimeout(done, grace));
    }
    return snapshot(job);
  };
}
const allStreams = createAggregate();
module.exports = { allStreams, createAggregate };
