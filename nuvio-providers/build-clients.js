// Generate static Nuvio manifests and scripts for a GitHub repository.
const fs = require('node:fs');
const path = require('node:path');
const net = require('node:net');
const [, , repo, lan, port = '7002'] = process.argv;
if (!['nuvio-hungrysturdy', 'hungrysturdy'].includes(repo) ||
    net.isIP(lan || '') !== 4 ||
    !/^(?:10\.|192\.168\.|172\.(?:1[6-9]|2\d|3[01])\.)/.test(lan) ||
    !/^\d+$/.test(port) || +port < 1024 || +port > 65535) {
  console.error('Usage: node build-clients.js <nuvio-hungrysturdy|hungrysturdy> <private-LAN-IPv4> [port]');
  process.exit(1);
}
const root = path.join(__dirname, 'clients');
const manifest = JSON.parse(fs.readFileSync(path.join(__dirname, 'manifest.json'), 'utf8'));
for (const [platform, origin] of [['pc', 'http://127.0.0.1:7001'], ['mobile', 'http://' + lan + ':' + port]]) {
  const dir = path.join(root, platform);
  fs.mkdirSync(path.join(dir, 'providers'), { recursive: true });
  const client = { ...manifest, name: 'HungrySturdy Providers (' + platform + ')',
    description: platform === 'pc' ? 'Uses the local PC resolver on port 7001' : 'Uses the PC resolver on the same Wi-Fi network',
    scrapers: manifest.scrapers.map(s => ({ ...s, filename: 'providers/' + s.id + '.js' })) };
  fs.writeFileSync(path.join(dir, 'manifest.json'), JSON.stringify(client, null, 2) + '\n');
  for (const s of manifest.scrapers) {
    const code = fs.readFileSync(path.join(__dirname, 'providers', s.id + '.js'), 'utf8')
      .replace('__HUNGRY_RESOLVER_ORIGIN__', origin);
    fs.writeFileSync(path.join(dir, 'providers', s.id + '.js'), code);
  }
}
