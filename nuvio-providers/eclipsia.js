const { Worker } = require('node:worker_threads');
const path = require('node:path');
const { titleMatches } = require('./matching');
const registry = require('./vendor/eclipsia/registry.json');

const jobs = [];
let active = 0;
const hosted = Boolean(process.env.RENDER || process.env.VERCEL);
// Eclipsia sources share a bounded worker pool. Queued searches must be allowed
// to reach a worker even when earlier sources are slow.
const MAX_WORKERS = Math.max(1, Math.min(8, Number(process.env.ECLIPSIA_WORKERS) || (hosted ? 4 : 8)));
const JOB_TIMEOUT = hosted ? 12000 : 18000;
const MAX_QUEUED = 256;
const ids = new Map();

async function json(url) {
  const r = await fetch(url, { signal: AbortSignal.timeout(12000) });
  return r.ok ? r.json() : null;
}
async function tmdbIdFor(ctx) {
  if (ctx.tmdbId && /^\d+$/.test(String(ctx.tmdbId))) return String(ctx.tmdbId);
  const key = JSON.stringify([ctx.type, ctx.imdbId, ctx.title, ctx.year]);
  const old = ids.get(key);
  if (old && old.until > Date.now()) return old.promise;
  const promise = (async () => {
    const type = ctx.type === 'series' ? 'series' : 'movie';
    const lookup = async id => {
      const m = (await json('https://v3-cinemeta.strem.io/meta/' + type + '/' + encodeURIComponent(id) + '.json'))?.meta;
      if (!m || !titleMatches(m.name, [ctx.title, ...(ctx.altTitles || [])], ctx.year)) return null;
      const year = String(m.releaseInfo || m.year || '').match(/\b(?:19|20)\d{2}\b/)?.[0];
      if (ctx.year && year && String(ctx.year) !== year) return null;
      return /^\d+$/.test(String(m.moviedb_id || '')) ? String(m.moviedb_id) : null;
    };
    if (ctx.imdbId) return lookup(ctx.imdbId);
    const data = await json('https://v3-cinemeta.strem.io/catalog/' + type + '/top/search=' + encodeURIComponent(ctx.title) + '.json');
    for (const hit of (data?.metas || []).slice(0, 5)) {
      if (!hit.id?.startsWith('tt') || !titleMatches(hit.name, [ctx.title, ...(ctx.altTitles || [])], ctx.year)) continue;
      const id = await lookup(hit.id);
      if (id) return id;
    }
    return null;
  })().catch(() => null);
  const entry = { promise, until: Date.now() + 600000 };
  ids.set(key, entry);
  promise.then(id => { if (!id) entry.until = Date.now() + 15000; });
  if (ids.size > 200) ids.delete(ids.keys().next().value);
  return promise;
}
function pump() {
  while (active < MAX_WORKERS && jobs.length) {
    const job = jobs.shift();
    active++;
    let worker, timer, finished = false;
    function done(value) {
      if (finished) return;
      finished = true; clearTimeout(timer); active--;
      if (worker) worker.terminate().catch(() => {});
      job.resolve(Array.isArray(value) ? value : []);
      pump();
    }
    try {
      worker = new Worker(path.join(__dirname, 'eclipsia-worker.js'), {
        workerData: { source: job.source, context: job.context },
        resourceLimits: { maxOldGenerationSizeMb: 64 }
      });
      timer = setTimeout(() => done([]), JOB_TIMEOUT);
      worker.once('message', done);
      worker.once('error', () => done([]));
      worker.once('exit', () => done([]));
    } catch { done([]); }
  }
}
function createProvider(source) {
  if (!registry.some(r => r.source === source)) throw Error('Unknown source');
  const keyFor = ctx => JSON.stringify([source, ctx.type, String(ctx.tmdbId), ctx.season || null, ctx.episode || null]);
  return { async prioritize(ctx) {
    const tmdbId = await tmdbIdFor(ctx);
    if (!tmdbId) return;
    const key = keyFor({ ...ctx, tmdbId });
    const index = jobs.findIndex(job => job.key === key);
    if (index > 0) jobs.unshift(...jobs.splice(index, 1));
  }, async getStreamsForTitle(ctx, trace, priority = false) {
    const tmdbId = await tmdbIdFor(ctx);
    if (!tmdbId || (ctx.type === 'series' && (!ctx.season || !ctx.episode))) return [];
    return new Promise((resolve, reject) => {
      if (jobs.length >= MAX_QUEUED) return reject(Error('Source queue is full; retry later'));
      const job = { source, key: keyFor({ ...ctx, tmdbId }), context: { ...ctx, tmdbId }, resolve };
      if (priority) jobs.unshift(job); else jobs.push(job);
      pump();
    });
  } };
}
module.exports = { createProvider, tmdbIdFor };
