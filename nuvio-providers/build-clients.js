// Generate static Nuvio manifests and scripts for a GitHub repository.
const fs = require('node:fs');
const path = require('node:path');
const net = require('node:net');
const [, , repo, lan, port = '7002'] = process.argv;
const hosted = lan === 'hosted';
const hostedOrigin = 'https://nuvio-hungrysturdy.onrender.com/hungrysturdy';
if (!['nuvio-hungrysturdy', 'hungrysturdy'].includes(repo) ||
    (!hosted && (net.isIP(lan || '') !== 4 ||
    !/^(?:10\.|192\.168\.|172\.(?:1[6-9]|2\d|3[01])\.)/.test(lan))) ||
    !/^\d+$/.test(port) || +port < 1024 || +port > 65535) {
  console.error('Usage: node build-clients.js <nuvio-hungrysturdy|hungrysturdy> <hosted|private-LAN-IPv4> [port]');
  process.exit(1);
}
const root = path.join(__dirname, 'clients');
const manifest = JSON.parse(fs.readFileSync(path.join(__dirname, 'manifest.json'), 'utf8'));
for (const [platform, origin] of [['pc', 'http://127.0.0.1:7001'], ['mobile', 'http://' + lan + ':' + port]]) {
  const resolver = hosted ? hostedOrigin : origin;
  const dir = path.join(root, platform);
  fs.mkdirSync(path.join(dir, 'providers'), { recursive: true });
  const client = { ...manifest, name: 'HungrySturdy Providers', version: '1.4.0',
    description: hosted ? 'Uses the HTTPS HungrySturdy resolver' : 'Uses the local HungrySturdy resolver',
    scrapers: manifest.scrapers.map(s => ({ ...s, version: '1.4.0', filename: 'providers/' + s.id + '.js' })) };
  fs.writeFileSync(path.join(dir, 'manifest.json'), JSON.stringify(client, null, 2) + '\n');
  for (const s of manifest.scrapers) {
    const code = fs.readFileSync(path.join(__dirname, 'providers', s.id + '.js'), 'utf8')
      .replace('__HUNGRY_RESOLVER_ORIGIN__', resolver);
    fs.writeFileSync(path.join(dir, 'providers', s.id + '.js'), code);
  }
  const streamsDir = path.join(dir, 'streams');
  fs.mkdirSync(path.join(streamsDir, 'providers'), { recursive: true });
  const streamsManifest = {
    name: 'HungrySturdy Streams', version: '1.4.0',
    description: 'Combined streams from HungrySturdy Providers',
    scrapers: [{
      id: 'hungrysturdystreams', name: 'HungrySturdy Streams',
      description: 'Combined HungrySturdy sources', version: '1.4.0',
      author: 'HungrySturdy community', supportedTypes: ['movie', 'tv'],
      filename: 'providers/streams.js', enabled: true, formats: ['mp4', 'm3u8', 'mkv']
    }]
  };
  const code = `var BASE = ${JSON.stringify(resolver)};
function getStreams(tmdbId, mediaType, seasonNum, episodeNum) {
  var type = mediaType === "tv" || mediaType === "series" ? "series" : "movie";
  var id = String(tmdbId || "").trim();
  if (!id) return Promise.resolve([]);
  var url = BASE + "/aggregate/" + type + "/" + encodeURIComponent(id) + ".json?season=" +
    encodeURIComponent(String(seasonNum || 1)) + "&episode=" + encodeURIComponent(String(episodeNum || 1));
  return fetch(url, { headers: { Accept: "application/json" } }).then(function(r) {
    return r.ok ? r.json() : { streams: [] };
  }).then(function(body) { return body && Array.isArray(body.streams) ? body.streams : []; })
    .catch(function() { return []; });
}
if (typeof module !== "undefined" && module.exports) module.exports = { getStreams: getStreams };
else if (typeof global !== "undefined") global.getStreams = getStreams;
`;
  fs.writeFileSync(path.join(streamsDir, 'manifest.json'), JSON.stringify(streamsManifest, null, 2) + '\n');
  fs.writeFileSync(path.join(streamsDir, 'providers', 'streams.js'), code);
}
