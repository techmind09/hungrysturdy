const { providers } = require('./config');
const { parseIdentity } = require('./identity');
const { resolve } = require('./resolver');

const manifest = {
  id: 'community.hungrysturdy.local.streams',
  version: '1.1.0',
  name: 'HungrySturdy Streams',
  description: 'Local streams for titles from compatible IMDb and TMDB catalogs.',
  types: ['movie', 'series'],
  resources: [{ name: 'stream', types: ['movie', 'series'], idPrefixes: ['tt', 'tmdb:movie:', 'tmdb:series:'] }],
  idPrefixes: ['tt', 'tmdb:movie:', 'tmdb:series:'],
  catalogs: []
};

async function streamsFor(type, rawId) {
  const identity = parseIdentity(type, rawId);
  if (!identity || identity.id.startsWith('vega:')) return [];
  const results = await Promise.allSettled(providers.map(([id]) => Promise.race([
    resolve(id, identity),
    new Promise(resolve => { const timer = setTimeout(() => resolve([]), 55000); timer.unref(); })
  ])));
  const seen = new Set();
  return results.flatMap(r => r.status === 'fulfilled' ? r.value : []).flatMap(s => {
    if (!s.url || seen.has(s.url)) return [];
    seen.add(s.url);
    const hints = Object.keys(s.headers || {}).length
      ? { notWebReady: true, proxyHeaders: { request: s.headers } } : undefined;
    return [{ name: s.name, title: s.title, url: s.url, ...(hints ? { behaviorHints: hints } : {}) }];
  });
}
module.exports = { manifest, streamsFor };
