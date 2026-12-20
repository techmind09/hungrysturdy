const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const { providers } = require('./config');
const { parseIdentity } = require('./identity');
const { resolve } = require('./resolver');
const stremio = require('./stremio');
const { allStreams } = require('./aggregate');

const port = Number(process.env.PORT || 7001);
const origin = (process.env.PUBLIC_BASE_URL || `http://127.0.0.1:${port}`).replace(/\/$/, '');
const parsedOrigin = new URL(origin);
if (!['http:', 'https:'].includes(parsedOrigin.protocol) || parsedOrigin.pathname !== '/' || parsedOrigin.search || parsedOrigin.hash || parsedOrigin.username) {
  throw Error('PUBLIC_BASE_URL must be an HTTP(S) origin without a path or credentials');
}
const ids = new Set(providers.map(([id]) => id));
const server = http.createServer(async (req, res) => {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Headers', 'Accept, Content-Type');
  res.setHeader('Access-Control-Allow-Methods', 'GET, HEAD, OPTIONS');
  if (req.method === 'OPTIONS') { res.writeHead(204); return res.end(); }
  function send(status, content, contentType = 'application/json; charset=utf-8') {
    res.writeHead(status, { 'Content-Type': contentType, 'Cache-Control': 'no-store' });
    res.end(req.method === 'HEAD' ? undefined : content);
  }
  if (!['GET', 'HEAD'].includes(req.method)) return send(405, '{}');
  try {
    const url = new URL(req.url, 'http://localhost');
    if (url.pathname === '/health') return send(200, JSON.stringify({ ok: true, version: '1.4.10', providers: [...ids] }));
    if (url.pathname === '/stremio/manifest.json') return send(200, JSON.stringify(stremio.manifest));
    const aggregateRoute = /^\/aggregate\/(movie|series)\/(.+)\.json$/.exec(url.pathname);
    if (aggregateRoute) {
      const identity = parseIdentity(aggregateRoute[1], decodeURIComponent(aggregateRoute[2]), url.searchParams.get('season'), url.searchParams.get('episode'));
      if (!identity) return send(400, '{"streams":[]}');
      return send(200, JSON.stringify({ streams: await allStreams(identity) }));
    }
    const addonRoute = /^\/stremio\/stream\/(movie|series)\/(.+)\.json$/.exec(url.pathname);
    if (addonRoute) {
      const streams = await Promise.race([
        stremio.streamsFor(addonRoute[1], decodeURIComponent(addonRoute[2])),
        new Promise(resolve => { const timer = setTimeout(() => resolve([]), 65000); timer.unref(); })
      ]);
      return send(200, JSON.stringify({ streams }));
    }
    if (url.pathname === '/manifest.json') return send(200, fs.readFileSync(path.join(__dirname, 'manifest.json')));
    const file = /^\/providers\/([a-z0-9]+)\.js$/.exec(url.pathname);
    if (file && ids.has(file[1])) {
      const code = fs.readFileSync(path.join(__dirname, 'providers', file[1] + '.js'), 'utf8')
        .replace('__HUNGRY_RESOLVER_ORIGIN__', origin);
      return send(200, code, 'application/javascript; charset=utf-8');
    }
    const route = /^\/resolve\/([a-z0-9]+)\/(movie|series)\/(.+)\.json$/.exec(url.pathname);
    if (!route || !ids.has(route[1])) return send(404, '{"streams":[]}');
    const identity = parseIdentity(route[2], decodeURIComponent(route[3]), url.searchParams.get('season'), url.searchParams.get('episode'));
    if (!identity) return send(400, '{"streams":[]}');
    let timer;
    try {
      const streams = await Promise.race([
        resolve(route[1], identity, true),
        new Promise((_, reject) => { timer = setTimeout(() => reject(Error('Resolver timeout')), process.env.RENDER || process.env.VERCEL ? 30000 : 65000); })
      ]);
      console.log('Resolved:', route[1], route[2], streams.length, 'links');
      return send(200, JSON.stringify({ streams }));
    } finally { clearTimeout(timer); }
  } catch (error) {
    console.error('Request failed:', error.message);
    if (!res.headersSent) return send(502, '{"streams":[]}');
    res.end();
  }
});
if (require.main === module) {
  server.listen(port, process.env.HOST || '127.0.0.1', () => console.log('Nuvio manifest: ' + origin + '/manifest.json'));
}
module.exports = { server };
