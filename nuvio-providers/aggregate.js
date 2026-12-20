const { providers } = require('./config');
const { resolve, canonicalIdentity } = require('./resolver');

// Collect available sources within the response budget while remaining searches warm the cache.
function createAggregate({ search = resolve, entries = providers, firstWait = 14000,
  grace = 1600, collectWait = 18000, concurrency = 12, eclipsiaConcurrency = 8,
  providerWait = 12000, slowProviderWait = 45000, eclipsiaWait = 180000, searchWindow = 210000,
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
    const job = { results: [], first, finished: false, until: Infinity };
    let found = false;
    const searchUntil = Date.now() + searchWindow;
    const indexed = ordered.map((entry, index) => ({ entry, index }));
    const slowSources = new Set(['hdhub4u', 'sflix', 'rogmovies', 'india4movies', 'prmovies']);
    function runLane(items, limit, wait) {
      let next = 0;
      async function worker() {
        while (next < items.length && Date.now() < searchUntil) {
          const { entry, index } = items[next++];
          let timer;
          try {
            const streams = await Promise.race([
              search(entry[0], identity),
              new Promise(done => { timer = setTimeout(() => done([]), slowSources.has(entry[0]) ? slowProviderWait : wait); })
            ]);
            if (Array.isArray(streams) && streams.length) {
              job.results[index] = streams;
              if (!found) { found = true; notify(); }
            }
          } catch {} finally { clearTimeout(timer); }
        }
      }
      return Array.from({ length: Math.min(limit, items.length) }, worker);
    }
    const eclipsia = indexed.filter(x => x.entry[0].startsWith('ecl'));
    const regular = indexed.filter(x => !x.entry[0].startsWith('ecl'));
    job.done = Promise.all([
      ...runLane(regular, concurrency, providerWait),
      ...runLane(eclipsia, eclipsiaConcurrency, eclipsiaWait)
    ]).then(() => {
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
    let started = false;
    if (!job || job.until <= Date.now()) {
      if (cache.size >= 80) cache.delete(cache.keys().next().value);
      job = start(identity);
      cache.set(key, job);
      started = true;
    }
    if (job.finished) return snapshot(job);
    let timer;
    // Give the initial request time to collect results from every fast source.
    // The remaining searches continue in the shared cache after this deadline.
    if (started && collectWait > 0) {
      try {
        await Promise.race([job.done, new Promise(done => { timer = setTimeout(done, collectWait); })]);
      } finally { clearTimeout(timer); }
      return snapshot(job);
    }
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
