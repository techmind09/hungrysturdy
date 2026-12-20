const { providers } = require('./config');
const { resolveMetadata } = require('./metadata');
const eclipsiaRegistry = require('./vendor/eclipsia/registry.json');
const modules = Object.fromEntries(providers.map(([id]) => {
  const entry = eclipsiaRegistry.find(item => item.id === id);
  if (id === 'multimovies') return [id, require('./raghav').multiProvider()];
  if (id === 'themoviesflix') return [id, require('./raghav').tmfProvider()];
  return [id, require('./wordpress').sites[id] ? require('./wordpress').createProvider(id) : entry ? require('./eclipsia').createProvider(entry.source)
    : require('./upstream/providers/' + (id === 'rogmovies' ? 'vegamovies' : id))];
}));
const inflight = new Map();
const cache = new Map();
const metadataInflight = new Map();
const metadataCache = new Map();

function cached(key, entries, pending, ttl, load, emptyTtl = 0) {
  const hit = entries.get(key);
  if (hit && hit.until > Date.now()) return Promise.resolve(hit.value);
  if (pending.has(key)) return pending.get(key);
  const job = Promise.resolve().then(load).then(value => {
    if (value && (!Array.isArray(value) || value.length || emptyTtl)) {
      entries.set(key, { value, until: Date.now() + (Array.isArray(value) && !value.length ? emptyTtl : ttl) });
      if (entries.size > 200) entries.delete(entries.keys().next().value);
    }
    return value;
  }).finally(() => pending.delete(key));
  pending.set(key, job);
  return job;
}

function normalizeStreams(list, providerName) {
  const seen = new Set();
  const names = new Map();
  return (Array.isArray(list) ? list : []).flatMap(s => {
    if (!s || typeof s.url !== 'string' || !/^https?:\/\//i.test(s.url) || seen.has(s.url)) return [];
    seen.add(s.url);
    const headers = { ...(s.behaviorHints?.proxyHeaders?.request || {}), ...(s.headers || {}) };
    const quality = `${s.quality || ''} ${s.name || ''} ${s.title || ''}`.match(/\b(2160|1440|1080|720|576|480|360|240)p\b/i)?.[0] || 'Unknown';
    const title = String(s.title || providerName).replace(/[\u200B-\u200F\uFEFF]/g, '');
    const detail = title.split(/\r?\n/)[0]
      .replace(new RegExp(providerName.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'), 'ig'), '')
      .replace(/\b(?:2160|1440|1080|720|576|480|360|240)p\b/ig, '')
      .replace(/[\[\]()]/g, ' ')
      .replace(/\s+/g, ' ')
      .replace(/^[\s•·|,()[\]-]+|[\s•·|,()[\]-]+$/g, '').trim().slice(0, 60);
    const base = [providerName, detail, quality].filter(Boolean).join(' · ');
    const count = (names.get(base) || 0) + 1;
    names.set(base, count);
    return [{ name: base + (count > 1 ? ' #' + count : ''), title, url: s.url, quality, headers }];
  });
}

function contextFor(identity) {
  return cached(JSON.stringify(identity), metadataCache, metadataInflight, 600000, () => resolveMetadata(identity));
}

async function canonicalIdentity(identity) {
  if (!/^tt\d+$/.test(identity.id)) return identity;
  try {
    const context = await contextFor(identity);
    if (!/^\d+$/.test(String(context?.tmdbId || ''))) return identity;
    const canonical = { ...identity, id: `tmdb:${identity.type}:${context.tmdbId}` };
    const key = JSON.stringify(canonical);
    if (!metadataCache.has(key)) metadataCache.set(key, { value: context, until: Date.now() + 600000 });
    return canonical;
  } catch { return identity; }
}

function resolve(provider, identity, interactive = false, prioritized = false) {
  if (!modules[provider]) return Promise.resolve([]);
  if (interactive && modules[provider].prioritize && !prioritized) {
    return contextFor(identity).then(async ctx => {
      if (ctx) await modules[provider].prioritize(ctx);
      return resolve(provider, identity, true, true);
    });
  }
  const key = JSON.stringify(identity);
  return cached(provider + ':' + key, cache, inflight, 60000, async () => {
    const context = await contextFor(identity);
    if (!context) return [];
    const name = providers.find(([id]) => id === provider)[1];
    const siteId = provider === 'vegamovies' ? 'v' : provider === 'rogmovies' ? 'r' : undefined;
    const streams = await modules[provider].getStreamsForTitle({ ...context, siteId }, {}, interactive);
    return normalizeStreams(streams, name);
  }, 15000);
}

module.exports = { resolve, normalizeStreams, modules, canonicalIdentity };
