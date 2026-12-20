const { parentPort, workerData } = require('node:worker_threads');
const { lookup } = require('node:dns');
const { Agent, Headers, Response, fetch: httpFetch } = require('undici');
const ipaddr = require('ipaddr.js');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

function publicAddress(address) {
  try { return ipaddr.process(address).range() === 'unicast'; } catch { return false; }
}
function publicHost(host) {
  const h = host.replace(/^\[|\]$/g, '').toLowerCase();
  if (!h || h === 'localhost' || /\.(?:localhost|local|internal|lan|home|test)$/.test(h)) return false;
  if (ipaddr.isValid(h)) return publicAddress(h);
  return h.includes('.');
}
const agent = new Agent({ connect: { lookup(host, options, cb) {
  if (!publicHost(host)) return cb(Error('Non-public host'));
  lookup(host, { all: true, verbatim: true }, (err, addresses) => {
    if (err) return cb(err);
    if (!addresses.length || addresses.some(a => !publicAddress(a.address))) return cb(Error('Non-public address'));
    if (options && options.all) return cb(null, addresses);
    cb(null, addresses[0].address, addresses[0].family);
  });
} } });
const context = workerData.context;
function metadataResponse(url) {
  const m = /^\/3\/(movie|tv)\/(\d+)\/?$/.exec(url.pathname);
  if (!m || m[2] !== String(context.tmdbId) || (m[1] === 'tv') !== (context.type === 'series'))
    return new Response('{}', { status: 404 });
  const date = context.year ? context.year + '-01-01' : '';
  return new Response(JSON.stringify({
    id: Number(context.tmdbId), title: context.title, name: context.title,
    original_title: context.originalTitle || context.title, original_name: context.originalTitle || context.title,
    release_date: date, first_air_date: date, imdb_id: context.imdbId || '',
    external_ids: { imdb_id: context.imdbId || '' }, alternative_titles: { titles: [], results: [] }
  }), { headers: { 'content-type': 'application/json' } });
}
async function safeFetch(input, init = {}) {
  let url = new URL(String(input));
  let options = { ...init, headers: new Headers(init.headers), redirect: 'manual',
    dispatcher: agent, signal: AbortSignal.timeout(12000) };
  delete options.credentials;
  for (let i = 0; i < 6; i++) {
    if (!['http:', 'https:'].includes(url.protocol) || url.username || url.password || !publicHost(url.hostname))
      throw Error('Non-public URL');
    if (url.hostname === 'api.themoviedb.org') return metadataResponse(url);
    const response = await httpFetch(url, options);
    const location = response.headers.get('location');
    if (init.redirect === 'manual' || ![301, 302, 303, 307, 308].includes(response.status) || !location) return response;
    await response.body?.cancel();
    const next = new URL(location, url);
    if (next.origin !== url.origin) {
      const headers = new Headers(options.headers);
      for (const key of ['authorization', 'cookie', 'x-vb-token']) headers.delete(key);
      options.headers = headers;
    }
    if (response.status === 303 || ([301, 302].includes(response.status) && String(options.method).toUpperCase() === 'POST')) {
      options.method = 'GET'; delete options.body;
      options.headers.delete('content-type');
    }
    url = next;
  }
  throw Error('Too many redirects');
}
(async () => {
  try {
    if (!/^[a-z0-9-]+$/.test(workerData.source)) throw Error('Invalid source');
    const code = fs.readFileSync(path.join(__dirname, 'vendor', 'eclipsia', workerData.source + '.js'), 'utf8');
    const sandbox = vm.createContext({
      module: { exports: {} }, fetch: safeFetch, URL, URLSearchParams, TextEncoder, TextDecoder,
      atob, btoa, crypto: globalThis.crypto, setTimeout, clearTimeout,
      TMDB_API_KEY: 'local-metadata', SCRAPER_SETTINGS: {}, console: { log() {}, warn() {}, error() {}, debug() {}, info() {} }
    }, { codeGeneration: { strings: false, wasm: false } });
    new vm.Script(code, { filename: workerData.source + '.js' }).runInContext(sandbox, { timeout: 1000 });
    const fn = sandbox.module.exports.getStreams;
    if (typeof fn !== 'function') throw Error('Missing entry point');
    const result = await fn(String(context.tmdbId), context.type === 'series' ? 'tv' : 'movie', context.season, context.episode);
    const streams = [];
    for (const s of Array.isArray(result) ? result : []) {
      try {
        const u = new URL(s.url);
        if (!['http:', 'https:'].includes(u.protocol) || u.username || u.password || !publicHost(u.hostname)) continue;
        streams.push({ url: u.href, name: String(s.name || ''), title: String(s.title || s.name || ''),
          quality: s.quality, headers: s.headers || s.behaviorHints?.proxyHeaders?.request || {} });
      } catch {}
    }
    parentPort.postMessage(streams);
  } catch { parentPort.postMessage([]); }
})().finally(() => agent.close().catch(() => {}));
