const { providers } = require('../config');
const base = (process.env.TEST_BASE_URL || 'http://127.0.0.1:7001').replace(/\/$/, '');
const type = process.env.TEST_TYPE || 'movie';
const id = process.env.TEST_ID || '27205';
const season = process.env.TEST_SEASON || '1';
const episode = process.env.TEST_EPISODE || '1';
async function probe(stream) {
  try {
    const headers = { ...(stream.headers || {}), Range: 'bytes=0-4095' };
    const r = await fetch(stream.url, { headers, signal: AbortSignal.timeout(15000) });
    const type = r.headers.get('content-type') || '';
    let bytes = new Uint8Array();
    const reader = r.body?.getReader();
    if (reader) { const part = await reader.read(); bytes = part.value || bytes; await reader.cancel(); }
    const prefix = new TextDecoder().decode(bytes.slice(0, 300));
    const mp4 = String.fromCharCode(...bytes.slice(4, 8)) === 'ftyp';
    const mkv = bytes[0] === 0x1a && bytes[1] === 0x45 && bytes[2] === 0xdf && bytes[3] === 0xa3;
    const recognized = mp4 || mkv || /#EXTM3U|<MPD\b/i.test(prefix) || /^video\//i.test(type);
    return `first link HTTP ${r.status}, ${r.ok && recognized ? 'media response' : 'unverified response'} (${type || 'no content type'})`;
  } catch (e) { return 'first link probe failed: ' + e.message; }
}
async function main() {
  const health = await fetch(base + '/health').then(r => r.json());
  if (!health.ok) throw Error('Resolver unavailable');
  const results = await Promise.all(providers.map(async ([idName]) => {
    try {
      const r = await fetch(`${base}/resolve/${idName}/${type}/${encodeURIComponent(id)}.json?season=${season}&episode=${episode}`, { signal: AbortSignal.timeout(75000) });
      const body = await r.json();
      const check = process.env.CHECK_PLAYBACK === '1' && body.streams?.length ? ', ' + await probe(body.streams[0]) : '';
      return `${idName}: HTTP ${r.status}, ${body.streams?.length || 0} links${check}`;
    } catch (e) { return `${idName}: ${e.message}`; }
  }));
  console.log(results.join('\n'));
  console.log('Link counts do not verify playback.');
}
main().catch(e => { console.error(e.message); process.exitCode = 1; });
