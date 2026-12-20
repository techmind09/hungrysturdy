const { getSearchVariants, scoreCandidate } = require('./matcher');

const FIREBASE_URL = 'https://cloudstreampluginhelper-default-rtdb.firebaseio.com/.json';
const SEAL_PREFIX = 'pa!~';
const DEFAULT_SEAL_KEY = 'pa4u-stream-seal-v1';
const UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';

let mainUrl = 'https://play4u.org';
let domainCheckedAt = 0;

async function fetchWithTimeout(url, options = {}, timeoutMs = 10000) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, { ...options, signal: controller.signal });
  } finally {
    clearTimeout(timer);
  }
}

function browserHeaders() {
  return {
    'User-Agent': UA,
    Accept: 'text/html,application/json;q=0.9,*/*;q=0.8',
    'Accept-Language': 'en-US,en;q=0.9',
    Referer: `${mainUrl}/`,
  };
}

async function refreshDomain() {
  if (Date.now() - domainCheckedAt < 5 * 60 * 1000) return;
  domainCheckedAt = Date.now();
  try {
    const res = await fetchWithTimeout(FIREBASE_URL, {}, 5000);
    if (!res.ok) return;
    const data = await res.json();
    const raw = data && (data.play4u || data.play4u_url || data.play4u_domain);
    if (typeof raw === 'string' && raw.includes('play4u')) {
      mainUrl = raw.trim().replace(/^['"]|['"]$/g, '').replace(/\/+$/, '');
    }
  } catch {
    // keep fallback
  }
}

function unseal(value, key = DEFAULT_SEAL_KEY) {
  if (!value || typeof value !== 'string') return '';
  if (!value.startsWith(SEAL_PREFIX)) return value;
  let b64 = value.slice(SEAL_PREFIX.length).replace(/-/g, '+').replace(/_/g, '/');
  const rem = b64.length % 4;
  if (rem === 1) return '';
  if (rem === 2) b64 += '==';
  if (rem === 3) b64 += '=';
  try {
    const raw = Buffer.from(b64, 'base64');
    const kb = Buffer.from(key, 'utf8');
    let out = '';
    for (let i = 0; i < raw.length; i++) {
      const ch = raw[i] ^ kb[i % kb.length];
      // Match Play4u's client-side decoder: only printable ASCII is a valid
      // decoded URL. This prevents corrupted seals from becoming fake links.
      if (ch < 0x20 || ch > 0x7e) return '';
      out += String.fromCharCode(ch);
    }
    return out.trim();
  } catch {
    return '';
  }
}

function sealKeyOf(html) {
  const m = /window\.__PA_SEAL_KEY__\s*=\s*"([^"]*)"/.exec(html);
  return m && m[1] ? m[1] : DEFAULT_SEAL_KEY;
}

function extractVar(html, name) {
  const markers = [`window.${name} = `, `window.${name}=`, `${name} = `, `${name}=`];
  let at = -1;
  for (const m of markers) {
    const idx = html.indexOf(m);
    if (idx >= 0) {
      at = idx;
      break;
    }
  }
  if (at < 0) return null;
  let start = html.indexOf('=', at) + 1;
  while (start < html.length && /\s/.test(html[start])) start++;
  if (html[start] !== '{') return null;

  let depth = 0;
  let inStr = false;
  let escaped = false;
  for (let i = start; i < html.length; i++) {
    const c = html[i];
    if (escaped) {
      escaped = false;
      continue;
    }
    if (c === '\\') escaped = true;
    else if (c === '"') inStr = !inStr;
    else if (!inStr && (c === '{' || c === '[')) depth++;
    else if (!inStr && (c === '}' || c === ']')) {
      depth--;
      if (depth === 0) return html.slice(start, i + 1);
    }
  }
  return null;
}

function usableLink(raw) {
  if (!raw) return null;
  if (raw.startsWith('https://') || raw.startsWith('http://')) return raw;
  if (raw.startsWith('//')) return `https:${raw}`;
  if (raw.startsWith('/')) return `${mainUrl}${raw}`;
  return null;
}

function maxHeight(list) {
  if (!Array.isArray(list)) return 0;
  let best = 0;
  for (const q of list) {
    const h =
      (q && Number(q.height)) ||
      (q && typeof q.slug === 'string' && parseInt(q.slug.replace(/p$/i, ''), 10)) ||
      0;
    if (h > best) best = h;
  }
  return best;
}

async function searchPlay4u(query, type, trace = null) {
  const url = `${mainUrl}/api/search.php?q=${encodeURIComponent(query)}&page=1&per_page=20${
    type ? `&type=${encodeURIComponent(type)}` : ''
  }`;
  try {
    const res = await fetchWithTimeout(url, { headers: browserHeaders() }, 15000);
    if (trace) trace.searchStatus = res.status;
    if (!res.ok) return [];
    const data = await res.json();
    return (data && Array.isArray(data.items) && data.items) || [];
  } catch (e) {
    if (trace) trace.searchError = e.message;
    return [];
  }
}

async function getStreamsForTitle({ type, title, year, imdbId, season = null, episode = null }, trace = null) {
  if (!title) return [];
  await refreshDomain();
  if (trace) trace.domain = mainUrl;

  const targetType = type === 'series' ? 'series' : 'movie';
  const variants = getSearchVariants(title);
  let items = [];

  for (const q of variants) {
    items = await searchPlay4u(q, targetType, trace);
    if (!items.length) items = await searchPlay4u(q, null, trace);
    if (items.length) break;
  }
  if (trace) trace.searchHits = items.length;
  if (!items.length) return [];

  const scored = items
    .filter((it) => it && typeof it.watch === 'string' && it.watch.trim())
    .map((it) => ({
      it,
      score: scoreCandidate(it.year ? `${it.title} (${it.year})` : it.title, title, {
        targetYear: year,
        targetType: type,
        candIsSeries: it.media_type === 'series' || it.watch.includes('/series/'),
        targetImdb: imdbId,
        candImdb: it.imdb_id,
      }),
    }))
    .filter((x) => x.score >= 60)
    .sort((a, b) => b.score - a.score);

  const match = scored[0] ? scored[0].it : null;
  if (trace) trace.matched = match ? `${match.title} (${match.year}) -> ${match.watch}` : null;
  if (!match) return [];

  const pageUrl = usableLink(match.watch);
  if (!pageUrl) return [];

  let html = '';
  try {
    const res = await fetchWithTimeout(pageUrl, { headers: browserHeaders() }, 15000);
    if (trace) trace.pageStatus = res.status;
    if (!res.ok) return [];
    html = await res.text();
  } catch (e) {
    if (trace) trace.pageError = e.message;
    return [];
  }

  const sealKey = sealKeyOf(html);
  const streamHeaders = { Referer: `${mainUrl}/`, Origin: mainUrl, 'User-Agent': UA };
  const streams = [];
  const seen = new Set();

  const pushHls = (label, link, q, audio) => {
    if (!link || !link.startsWith('http') || seen.has(link)) return;
    seen.add(link);
    const qLabel = q > 0 ? `${q}p` : '1080p';
    streams.push({
      name: `Play4u\n${qLabel}`,
      title: `${label} ${qLabel}${audio ? ` • ${audio}` : ''}\n${match.title || title}`,
      url: link,
      behaviorHints: { notWebReady: true, proxyHeaders: { request: streamHeaders } },
    });
  };

  if (pageUrl.includes('/watch/')) {
    const rawVar = extractVar(html, '__PA_PLAY__') || extractVar(html, '__PA_DATA__');
    if (rawVar) {
      try {
        const play = JSON.parse(rawVar);
        for (const s of (play && play.streams) || []) {
          let link = usableLink(unseal(s.m3u8_url, sealKey));
          if (!link && s.domain_name && typeof s.m3u8_path === 'string' && s.m3u8_path.startsWith('/')) {
            const host = String(s.domain_name).replace(/^https?:\/\//i, '').replace(/\/+$/, '');
            link = `https://${host}${s.m3u8_path}`;
          }
          const audio = Array.isArray(s.languages)
            ? s.languages.map((l) => l && l.name).filter(Boolean).join(' / ')
            : '';
          pushHls((s.label || 'Play4u').trim(), link, maxHeight(s.qualities) || 1080, audio);
        }
      } catch {
        // fallback below
      }
    }

    if (!streams.length) {
      for (const m of html.matchAll(/["'](pa!~[A-Za-z0-9+/_=-]+)["']/g)) {
        const link = usableLink(unseal(m[1], sealKey));
        if (link && (link.includes('.m3u8') || link.includes('.mp4'))) {
          pushHls('Play4u HLS', link, 1080, '');
        }
      }
    }
    // New Play4u pages expose the primary link on `item.video_url` instead of
    // the legacy streams array. Prefer it when present; it is already a normal
    // URL or a site-sealed value and still goes through the same validation.
    if (!streams.length) {
      try {
        const rawItem = rawVar ? JSON.parse(rawVar).item : null;
        const itemLink = rawItem && usableLink(unseal(rawItem.video_url, sealKey));
        if (itemLink && /\.(m3u8|mp4)(?:$|\?)/i.test(itemLink)) {
          pushHls('Play4u Primary', itemLink, maxHeight(rawItem.qualities) || 1080, '');
        }
      } catch {
        // keep an empty result if the page has no usable media URL
      }
    }
    return streams;
  }

  const rawSeries = extractVar(html, '__PA_SERIES__');
  if (!rawSeries) return [];
  let series;
  try {
    series = JSON.parse(rawSeries);
  } catch {
    return [];
  }
  const seasons = (series && series.seasons) || {};
  const targetS = Number(season || 1);
  const targetE = Number(episode || 1);

  const seasonObj =
    seasons[String(targetS)] ||
    Object.values(seasons).find((s) => s && Number(s.number) === targetS);
  if (!seasonObj || !seasonObj.episodes) return [];

  const epObj =
    seasonObj.episodes[String(targetE)] ||
    Object.values(seasonObj.episodes).find((e) => e && Number(e.number) === targetE);
  if (!epObj) return [];

  const rawStream = epObj.hls || epObj.m3u8_url || epObj.url;
  const link = usableLink(unseal(rawStream, sealKey));
  if (link) {
    const audio = Array.isArray(epObj.languages)
      ? epObj.languages.map((l) => l && l.name).filter(Boolean).join(' / ')
      : '';
    pushHls(`Play4u S${targetS}E${targetE}`, link, maxHeight(epObj.qualities) || 1080, audio);
  }
  return streams;
}

module.exports = {
  name: 'Play4u',
  getStreamsForTitle,
};
