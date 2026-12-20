const { parseIdentity } = require('./identity');
const { allStreams } = require('./aggregate');

const manifest = {
  id: 'community.hungrysturdy.local.streams',
  version: '1.4.10',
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
  const results = await allStreams(identity);
  return results.flatMap(s => {
    const hints = Object.keys(s.headers || {}).length
      ? { notWebReady: true, proxyHeaders: { request: s.headers } } : undefined;
    return [{ name: s.name, title: s.title, url: s.url, ...(hints ? { behaviorHints: hints } : {}) }];
  });
}
module.exports = { manifest, streamsFor };
