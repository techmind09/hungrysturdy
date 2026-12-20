const crypto = require('crypto');
const cheerio = require('cheerio');

const UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';

const STOP_WORDS = new Set([
  'the', 'a', 'an', 'of', 'in', 'on', 'at', 'to', 'for', 'and', 'or', 'is', 'are', 'with', 'by',
]);

const JUNK_VIDEO_RE =
  /\b(8d\s*audio|ambient\s*music|sleep\s*music|melancholic|melody|soundtrack|ost|bgm|lofi|lo-fi|slowed|reverb|remix|ringtone|theme\s*song|piano\s*cover|guitar\s*cover|full\s*album|jukebox|lyrical|video\s*song|official\s*trailer|teaser\s*trailer|ending\s*explained|movie\s*recap|recap|reaction|whatsapp\s*status|fan\s*edit|mashup)\b/i;

function normalizeTitle(str) {
  return String(str || '')
    .normalize('NFKD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/&amp;|&/g, ' and ')
    .replace(/['’`]/g, '')
    .replace(/\bpart\s*[-:]?\s*two\b/g, ' 2 ')
    .replace(/\bpart\s*[-:]?\s*three\b/g, ' 3 ')
    .replace(/\bpart\s*[-:]?\s*four\b/g, ' 4 ')
    .replace(/\bpart\s*[-:]?\s*([2-9])\b/g, ' $1 ')
    .replace(/\bchapter\s*[-:]?\s*([2-9])\b/g, ' $1 ')
    .replace(/\bvol(?:ume)?\.?\s*([2-9])\b/g, ' $1 ')
    .replace(/\bii\b/g, '2')
    .replace(/\biii\b/g, '3')
    .replace(/\biv\b/g, '4')
    .replace(/\bv\b/g, '5')
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function cleanSearchQuery(title) {
  return String(title || '')
    .normalize('NFKD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/\((?:19|20)\d{2}\)/g, ' ')
    .replace(/\[[^\]]*\]/g, ' ')
    .replace(/[:–—|]/g, ' ')
    .replace(/['’`]/g, '')
    .replace(/\s+/g, ' ')
    .trim();
}

function buildSearchQueries(title, altTitles = []) {
  const out = [];
  const add = (q) => {
    const c = cleanSearchQuery(q);
    if (c.length >= 2 && !out.includes(c)) out.push(c);
  };
  add(title);
  const raw = String(title || '');
  if (raw.includes(':')) {
    const before = raw.split(':')[0].trim();
    const after = raw.split(':').slice(1).join(' ').trim();
    if (before.length >= 4 && before.split(/\s+/).length >= 2) add(before);
    if (after.length >= 5) add(after);
  }
  const noThe = cleanSearchQuery(raw).replace(/^the\s+/i, '').trim();
  if (noThe.length >= 3) add(noThe);
  for (const alt of altTitles || []) {
    if (alt && /[a-z0-9]/i.test(alt)) add(alt);
  }
  return out.slice(0, 3);
}

function stripReleaseJunk(raw) {
  let s = String(raw || '')
    .replace(/&#8211;/g, '-')
    .replace(/&#8217;/g, "'")
    .replace(/&#038;|&amp;/g, '&')
    .replace(/^\s*(?:download|watch)\s+/i, '')
    .replace(/^\s*\[[^\]]{1,35}\]\s*/g, '')
    .trim();
  s = s.replace(/\s*\((?:19|20)\d{2}\).*$/i, '');
  s = s.replace(
    /\s+(?:2160p|1440p|1080[pi]|720[pi]|480[pi]|360p|4k|uhd|web-?dl|web-?rip|blu-?ray|hdrip|hdtv|hdts|hdcam|hd ?tc|predvd|camrip|dvdrip|remux|hindi|dual[\s-]?audio|multi[\s-]?audio|english|tamil|telugu|malayalam|kannada|punjabi|bengali|marathi|gujarati|uncut|full\s+movie|watch\s+online|season\s*\d+|s\d{1,2}\b|complete|all\s+episodes|esub|x26[45]|hevc|hq\s+dubbed|dubbed)\b.*$/i,
    ''
  );
  s = s.replace(/\s*[|\[].*$/, '');
  return s.replace(/\s+/g, ' ').trim();
}

function extractSequelNum(normStr) {
  const m = /\b([2-9])\b/.exec(normStr);
  return m ? m[1] : null;
}

function extractYearNum(raw) {
  const m = /\b(19\d{2}|20\d{2})\b/.exec(String(raw || ''));
  return m ? parseInt(m[1], 10) : null;
}

function scoreTitleMatch(candidate, targets, options = {}) {
  return require('../../matching').strictScore(candidate, targets, options);
}

const FIREBASE_URL = 'https://cloudstreampluginhelper-default-rtdb.firebaseio.com/.json';
const FALLBACK_DOMAIN = 'https://new17.hdhub4u.cl';
const TURBO_KEY_HEX = '1d54a1d53c1d56e1d6811d53c1d6831d';
const TURBO_SALT_HEX = '1f5101f5dd1f5111f6aa1f6e126a1';

const STATUS_HOSTS = [
  'https://h4.suncdn.org/host/',
  'https://points.topapii.com/host/',
  'https://ml.theapii.org/host/',
  'https://dns.pingora.fyi/v2/host',
  'https://cdn.hub4u.cloud/host/',
];

const WATCH_HOSTS = ['playdrive', 'play4u', 'hdstream4u', 'vidaraa', 'hubstream', 'turboembed'];
const DOWNLOAD_HOSTS = ['hubcdn', 'hubdrive', 'hubcloud', 'greenmotors', 'hblinks', '4khdhub'];

const LEADING_TAG_RE = /^\s*\[[^\]]{0,40}\]\s*/;
const META_CUT_RE =
  /\s+(?:web-?dl|web-?rip|blu-?ray|hdrip|hdtv|hdts|hdcam|hd ?tc|dvdrip|remux|ds4k|2160p|1440p|1080[pi]|720[pi]|480[pi]|360p|4k|8k|x26[45]|hevc|av1|hindi|dual[ -]audio|multi[ -]audio|complete series|web series|full series|all episodes)\b.*$/i;
const NAME_GROUP_RE =
  /^(.*?)\s*\(\s*((?:19|20)\d{2}|season\s*\d+(?:\s*part\s*-?\s*\d+)?|part\s*\d+|full series|hindi dubbed|english dubbed|dual audio)\s*\)(.*)$/i;
const QUALITY_RE = /\b(2160p|1440p|1080[pi]|720[pi]|480[pi]|360p|4k|8k|uhd|2k|60fps)\b/i;
const JUNK_RE =
  /sugarke|parklogic|linkrit|telegram|t\.me|whatsapp|facebook|twitter|pinterest|google\.com\/search|imdb\.com|youtube\.com|\/tg\/|winexch|a-ads|pixabay|scene-source|vglist|sharethis|catimages|image\.tmdb|fonts\.|gstatic|schema\.org|w\.org|gravatar|myimg|snvhost|bonuscaf|hubcloud\.fans/i;
const NOISE_RE =
  /[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F\u00AD\u200B-\u200F\u202A-\u202E\uFE00-\uFE0F\uE000-\uF8FF\u4E00-\u9FFF\u3400-\u4DBF\u3040-\u30FF\uAC00-\uD7AF\u31C0-\u31EF\u3000-\u303F\uFF00-\uFFEF]+/g;

const domainState = { value: null, at: 0 };
const htmlCache = new Map();
const HTML_TTL = 2 * 60 * 1000;
const HTML_MAX = 32;

function browserHeaders(referer = null, extra = {}) {
  const h = {
    'User-Agent': UA,
    Accept: 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8',
    'Accept-Language': 'en-US,en;q=0.9',
    'Cache-Control': 'no-cache',
    ...extra,
  };
  if (referer) h.Referer = referer;
  return h;
}

async function fetchWithTimeout(url, options = {}, timeoutMs = 10000) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, { ...options, signal: controller.signal });
  } finally {
    clearTimeout(timer);
  }
}

async function fetchText(url, referer = null, timeoutMs = 10000) {
  const cached = htmlCache.get(url);
  if (cached && Date.now() - cached.at < HTML_TTL) return cached.value;

  try {
    const res = await fetchWithTimeout(
      url,
      { headers: browserHeaders(referer), redirect: 'follow' },
      timeoutMs
    );
    if (!res || !res.ok) return null;
    const text = await res.text();
    if (text && text.length <= 500000) {
      htmlCache.set(url, { value: text, at: Date.now() });
      if (htmlCache.size > HTML_MAX) {
        htmlCache.delete(htmlCache.keys().next().value);
      }
    }
    return text;
  } catch {
    return null;
  }
}

async function runPool(items, limit, worker) {
  const results = [];
  let idx = 0;
  const workers = Array.from({ length: Math.min(limit, items.length) }, async () => {
    while (idx < items.length) {
      const cur = idx++;
      try {
        results[cur] = await worker(items[cur], cur);
      } catch {
        results[cur] = null;
      }
    }
  });
  await Promise.all(workers);
  return results;
}

function padB64(value) {
  const clean = String(value || '').trim().replace(/-/g, '+').replace(/_/g, '/');
  const rem = clean.length % 4;
  return rem === 0 ? clean : clean + '='.repeat(4 - rem);
}

function b64Decode(value) {
  return Buffer.from(padB64(value), 'base64').toString('utf8');
}

function hostOf(url) {
  try {
    return new URL(url).host.toLowerCase();
  } catch {
    return '';
  }
}

function absolute(href, base) {
  const value = String(href || '').trim();
  if (!value) return '';
  if (value.startsWith('http')) return value;
  if (value.startsWith('//')) return `https:${value}`;
  try {
    return new URL(value, base).toString();
  } catch {
    return value;
  }
}

async function getFirebaseDomain() {
  try {
    const res = await fetchWithTimeout(FIREBASE_URL, { headers: browserHeaders() }, 4500);
    if (!res || !res.ok) return null;
    const parsed = await res.json();
    const raw = parsed && (parsed.hdhub4u || parsed.justplay_hdhub4u);
    if (typeof raw === 'string' && raw.trim()) {
      const clean = raw.trim().replace(/^['"]|['"]$/g, '').trim().replace(/\/+$/, '');
      if (clean.startsWith('http')) return clean;
    }
  } catch {
    // fallback
  }
  return null;
}

async function getDomain() {
  const now = Date.now();
  if (domainState.value && now - domainState.at < 10 * 60 * 1000) return domainState.value;

  const fb = await getFirebaseDomain();
  if (fb) {
    domainState.value = fb;
    domainState.at = now;
    return fb;
  }

  for (const status of STATUS_HOSTS) {
    try {
      const res = await fetchWithTimeout(
        status,
        { headers: { 'User-Agent': UA, Referer: 'https://hdhub4u.hot/' } },
        5000
      );
      if (!res || !res.ok) continue;
      const json = await res.json();
      if (!json || !json.c) continue;
      const url = b64Decode(json.c).split('?')[0].trim().replace(/\/+$/, '');
      if (url.startsWith('http')) {
        domainState.value = url;
        domainState.at = now;
        return url;
      }
    } catch {
      // next
    }
  }

  for (const ping of ['https://dns.pingora.fyi/v2/ping', 'https://cdn.hub4u.cloud/v2/ping']) {
    try {
      const res = await fetchWithTimeout(ping, { headers: { 'User-Agent': UA } }, 5000);
      if (!res || !res.ok) continue;
      const json = await res.json();
      const encoded = json && json.info && json.info.c;
      if (!encoded) continue;
      const url = b64Decode(encoded).split('?')[0].trim().replace(/\/+$/, '');
      if (url.startsWith('http')) {
        domainState.value = url;
        domainState.at = now;
        return url;
      }
    } catch {
      // next
    }
  }

  domainState.value = FALLBACK_DOMAIN;
  domainState.at = now;
  return FALLBACK_DOMAIN;
}

function cleanText(text) {
  return String(text || '')
    .replace(/\u00a0/g, ' ')
    .replace(NOISE_RE, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function looksLikeSeries(raw) {
  return /\bseason\s*\d|\bS\d{1,2}\s*[- ]?[xE]|\bS\d{1,2}\b.*\bS\d{1,2}\b|complete series|\ball episodes\b|\bepisodes?\b|\bweb[- ]series\b|\bfull series\b|\bS\d{2}\b/i.test(
    String(raw || '')
  );
}

function seasonOf(raw) {
  const s = String(raw || '');
  let m = /season\s*[-]?\s*0*(\d{1,2})/i.exec(s);
  if (m) return parseInt(m[1], 10);
  m = /\bS(\d{1,2})\s*[- ]?E/i.exec(s);
  if (m) return parseInt(m[1], 10);
  m = /\bS(\d{2})\b/i.exec(s);
  if (m) return parseInt(m[1], 10);
  return null;
}

function episodeOf(raw) {
  const s = String(raw || '');
  let m = /\bepisodes?\s*[:\-]?\s*0*(\d{1,3})\b/i.exec(s);
  if (m) return parseInt(m[1], 10);
  m = /\bE(?:P)?\s*[-]?\s*0*(\d{1,3})\b/i.exec(s);
  if (m) return parseInt(m[1], 10);
  m = /\bS\d{1,2}\s*[- ]?E\s*0*(\d{1,3})\b/i.exec(s);
  if (m) return parseInt(m[1], 10);
  return null;
}

function titleOf(raw) {
  let text = cleanText(
    String(raw || '')
      .replace(/&#8211;/g, '-')
      .replace(/&#8217;/g, "'")
      .replace(/&#038;|&amp;/g, '&')
  );
  text = text.replace(/^\s*download\s+/i, '').replace(/^[\s;,:._-]+/, '');
  while (LEADING_TAG_RE.test(text)) {
    text = text.replace(LEADING_TAG_RE, '');
  }
  text = text.replace(/^[\s;,:._-]+/, '').split('|')[0].split('[')[0].trim();
  const group = NAME_GROUP_RE.exec(text);
  if (group) {
    text = group[1];
  } else {
    const cut = META_CUT_RE.exec(text);
    if (cut) text = text.slice(0, cut.index);
  }
  return cleanText(text);
}

function qualityOf(label) {
  if (!label) return 0;
  const m = /(\d{3,4})\s*[pP]/.exec(label);
  if (m) return parseInt(m[1], 10);
  const low = label.toLowerCase();
  if (low.includes('2160') || low.includes('4k') || low.includes('uhd') || low.includes('8k')) return 2160;
  if (low.includes('1440') || low.includes('2k')) return 1440;
  if (low.includes('1080')) return 1080;
  if (low.includes('720')) return 720;
  if (low.includes('480')) return 480;
  if (low.includes('360')) return 360;
  return 0;
}

function isWatchHost(href) {
  const host = hostOf(href);
  return WATCH_HOSTS.some((w) => host.includes(w));
}

function isDownloadHost(href) {
  const host = hostOf(href);
  return DOWNLOAD_HOSTS.some((d) => host.includes(d));
}

function isWatchLink(href, linkText) {
  const low = String(linkText || '').toLowerCase();
  return isWatchHost(href) || low.includes('watch') || low.includes('player');
}

function isJunk(href) {
  return JUNK_RE.test(String(href || ''));
}

function usableLink(href, linkText) {
  if (!href || !href.startsWith('http')) return false;
  if (isJunk(href)) return false;
  if (!linkText || !linkText.trim()) return false;
  return isDownloadHost(href) || isWatchLink(href, linkText) || hostOf(href).includes('4khdhub');
}

function serverName(linkText, href) {
  const low = String(linkText || '').toLowerCase();
  const host = hostOf(href);
  if (low.includes('instant') || host.includes('hubcdn')) return 'Instant';
  if (low.includes('pixel') || host.includes('pixeldrain')) return 'PixelDrain';
  if (low.includes('t3') || host.includes('cloudflarestorage') || host.includes('.r2.dev')) return 'T3 Server';
  if (low.includes('drive') && !host.includes('hubdrive')) return 'Drive';
  if (low.includes('watch') || low.includes('player') || isWatchHost(href)) return 'Watch';
  if (low.includes('hubcloud') || host.includes('hubcloud')) return 'HubCloud';
  if (low.includes('hubdrive') || host.includes('hubdrive')) return 'HubDrive';
  if (low.includes('gdtot')) return 'GDTOT';
  if (host.includes('4khdhub')) return '4K';
  return 'Server';
}

function parseDetail(html, pageUrl) {
  const $ = cheerio.load(html);
  const rawTitle =
    cleanText($('h1').first().text()) ||
    cleanText(($('title').first().text() || '').split('~')[0]);
  if (!rawTitle) return null;
  const title = titleOf(rawTitle);
  if (!title) return null;

  const content = $('section.left-wrapper').first().length
    ? $('section.left-wrapper').first()
    : $('.entry-content').first().length
      ? $('.entry-content').first()
      : $('body').first();

  let section = 'pack';
  let currentEpisode = null;
  let currentQuality = '';
  const entries = [];
  const defaultQ = qualityOf(rawTitle) || 1080;

  function addEntry(anchor) {
    const href = absolute($(anchor).attr('href'), pageUrl);
    const text = cleanText($(anchor).text());
    if (!usableLink(href, text)) return;
    let episode = episodeOf(text);
    if (section === 'episode' && episode === null) episode = currentEpisode;
    if (section === 'pack') episode = null;
    const qualityInt = qualityOf(text) || qualityOf(currentQuality) || defaultQ;
    const quality = qualityInt > 0 ? `${qualityInt}p` : 'HD';
    const server = serverName(text, href);
    const watch = isWatchLink(href, text);
    entries.push({
      episode,
      quality,
      qualityInt,
      server,
      url: href,
      watch,
      label: `${quality} ${server}`.trim(),
    });
  }

  content.find('h2, h3, h4, h5, a[href]').each((_, el) => {
    const tag = (el.tagName || '').toLowerCase();
    if (tag === 'a') {
      addEntry(el);
      return;
    }
    const text = cleanText($(el).text());
    const low = text.toLowerCase();
    if (low.includes('single episode') || low.includes('episode links') || low.includes('per episode')) {
      section = 'episode';
      currentEpisode = null;
      currentQuality = '';
    } else if (low.includes('download links') || low.includes('download link')) {
      section = 'pack';
      currentEpisode = null;
      currentQuality = '';
    } else if (low.includes('special episode')) {
      section = 'episode';
      currentEpisode = 0;
      currentQuality = '';
    } else {
      const ep = episodeOf(text);
      if (ep !== null) {
        section = 'episode';
        currentEpisode = ep;
        if (!QUALITY_RE.test(text)) currentQuality = '';
      }
      if (QUALITY_RE.test(text)) currentQuality = text;
      if (low.includes('season') && low.includes('part') && !QUALITY_RE.test(text)) {
        section = 'pack';
        currentEpisode = null;
        currentQuality = '';
      }
      if ((low.includes('watch') || low.includes('player')) && !QUALITY_RE.test(text)) {
        currentQuality = '';
      }
    }
  });

  const epSeen = new Set();
  const packSeen = new Set();
  const epEntries = [];
  const packEntries = [];

  for (const e of entries) {
    if (e.episode !== null) {
      const k = `${e.url}|${e.episode}|${e.label}|${e.watch}`;
      if (!epSeen.has(k)) {
        epSeen.add(k);
        epEntries.push(e);
      }
    } else {
      const k = `${e.url}|${e.label}|${e.watch}`;
      if (!packSeen.has(k)) {
        packSeen.add(k);
        packEntries.push(e);
      }
    }
  }

  return {
    title,
    rawTitle,
    entries: epEntries,
    packEntries,
    series: looksLikeSeries(rawTitle) || seasonOf(rawTitle) !== null || epEntries.length > 0,
    season: seasonOf(rawTitle),
  };
}

function isSitePage(url) {
  const host = hostOf(url);
  if (!host.includes('hdhub4u')) return false;
  try {
    const p = new URL(url).pathname;
    return p === '/' || p.endsWith('/');
  } catch {
    return false;
  }
}

function unseal(value, key) {
  if (!value || !value.startsWith('pa!~')) return value || '';
  const body = value.slice(4);
  if (body.length % 4 === 1) return '';
  try {
    const raw = Buffer.from(padB64(body), 'base64');
    const keyBytes = Buffer.from(key, 'utf8');
    let out = '';
    for (let i = 0; i < raw.length; i++) {
      out += String.fromCharCode(raw[i] ^ keyBytes[i % keyBytes.length]);
    }
    return out;
  } catch {
    return '';
  }
}

function extractVar(html, name) {
  const marker = `window.${name} = `;
  const at = html.indexOf(marker);
  if (at < 0) return null;
  let start = html.indexOf('=', at) + 1;
  while (start < html.length && /\s/.test(html[start])) start++;
  if (html[start] !== '{') return null;

  let depth = 0;
  let inStr = false;
  let escaped = false;
  for (let i = start; i < html.length; i++) {
    const ch = html[i];
    if (escaped) {
      escaped = false;
      continue;
    }
    if (ch === '\\') escaped = true;
    else if (ch === '"') inStr = !inStr;
    else if (!inStr && (ch === '{' || ch === '[')) depth++;
    else if (!inStr && (ch === '}' || ch === ']')) {
      depth--;
      if (depth === 0) return html.slice(start, i + 1);
    }
  }
  return null;
}

function baseN(num, base) {
  if (num === 0) return '0';
  const digits = '0123456789abcdefghijklmnopqrstuvwxyz';
  let v = num;
  let out = '';
  while (v > 0) {
    out = digits[v % base] + out;
    v = Math.floor(v / base);
  }
  return out;
}

async function paPlayStreams(url) {
  const html = await fetchText(url);
  if (!html) return [];
  const payload = extractVar(html, '__PA_PLAY__');
  if (!payload) return [];
  let obj;
  try {
    obj = JSON.parse(payload);
  } catch {
    return [];
  }
  const key =
    (/window\.__PA_SEAL_KEY__\s*=\s*"([^"]*)"/.exec(html) || [])[1] || 'pa4u-stream-seal-v1';
  const host = hostOf(url);
  const out = [];
  for (const s of obj.streams || []) {
    const sealed = (s && (s.m3u8_url || s.m3u8_path)) || '';
    const link = unseal(sealed, key);
    if (link.startsWith('http')) {
      out.push({
        name: 'PlayDrive',
        url: link,
        headers: { Referer: `https://${host}/`, Origin: `https://${host}` },
        isM3u8: true,
      });
    }
  }
  return out;
}

async function vidaraaStreams(url) {
  const code = url.split('?')[0].split('#')[0].replace(/\/+$/, '').split('/').pop();
  if (!code) return [];
  try {
    const res = await fetchWithTimeout(
      'https://vidaraa.cc/api/stream',
      {
        method: 'POST',
        headers: { 'User-Agent': UA, 'Content-Type': 'application/json', Referer: url },
        body: JSON.stringify({ filecode: code, device: 'android' }),
      },
      9000
    );
    if (!res || !res.ok) return [];
    const obj = await res.json();
    if (!obj || typeof obj.streaming_url !== 'string' || !obj.streaming_url.startsWith('http')) {
      return [];
    }
    return [
      {
        name: 'Vidaraa',
        url: obj.streaming_url,
        headers: { Referer: 'https://vidaraa.cc/' },
        isM3u8: true,
      },
    ];
  } catch {
    return [];
  }
}

async function hdstream4uStreams(url) {
  const html = await fetchText(url);
  if (!html) return [];
  const marker = html.indexOf('return p}(');
  if (marker < 0) return [];
  const segment = html.slice(marker + 'return p}('.length);
  const match = /^([\s\S]*?),(\d+),(\d+),'([^']*)'\.split\('\|'\)/.exec(segment);
  if (!match) return [];

  const radix = parseInt(match[2], 10);
  const keys = match[4].split('|');
  let unpacked = match[1].replace(/\\x([0-9a-fA-F]{2})/g, (_, h) =>
    String.fromCharCode(parseInt(h, 16))
  );
  for (let i = keys.length - 1; i >= 0; i--) {
    if (keys[i]) {
      const token = baseN(i, radix).replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
      unpacked = unpacked.replace(new RegExp(`\\b${token}\\b`, 'g'), keys[i]);
    }
  }

  let urls = [...unpacked.matchAll(/"(https?:\/\/[^"]+\.m3u8[^"]*)"/g)].map((m) => m[1]);
  if (!urls.length) {
    urls = [...unpacked.matchAll(/(https?:\/\/[^"'\s]+\.m3u8[^"'\s]*)/g)].map((m) => m[1]);
  }
  return [...new Set(urls)].map((u) => ({
    name: 'HDStream4u',
    url: u,
    headers: { Referer: 'https://hdstream4u.com/' },
    isM3u8: true,
  }));
}

async function hubstreamTargets(url) {
  const hash = (url.split('#')[1] || '').split('&')[0].trim();
  if (!hash) return [];
  try {
    const res = await fetchWithTimeout(
      `https://hubstream.art/api/public/resolve?file1=${encodeURIComponent(hash)}`,
      { headers: { 'User-Agent': UA, Referer: 'https://hubstream.art/' } },
      9000
    );
    if (!res || !res.ok) return [];
    const json = await res.json();
    return json && typeof json.url === 'string' && json.url.startsWith('http') ? [json.url] : [];
  } catch {
    return [];
  }
}

async function turboStreams(url) {
  const host = hostOf(url) || 'turboembed.com';
  let id;
  try {
    id = new URL(url).pathname.replace(/^\/+|\/+$/g, '').split('/')[0];
  } catch {
    return [];
  }
  if (!id) return [];

  try {
    const key = Buffer.from(TURBO_KEY_HEX, 'hex');
    const ivHex = (TURBO_SALT_HEX + Buffer.from(host, 'utf8').toString('hex'))
      .slice(0, 32)
      .padEnd(32, '0');
    const iv = Buffer.from(ivHex, 'hex');

    const cipher = crypto.createCipheriv('aes-128-cbc', key, iv);
    const encrypted = Buffer.concat([cipher.update(id, 'utf8'), cipher.final()]).toString('hex');

    const res = await fetchWithTimeout(
      `https://${host}/api/stream/tracking?c=${encrypted}`,
      {
        headers: {
          'User-Agent': UA,
          Referer: url,
          Accept: 'application/json, text/plain, */*',
        },
      },
      9000
    );
    if (!res) return [];
    const tracking = res.headers.get('x-tracking');
    if (!tracking) return [];

    const decipher = crypto.createDecipheriv('aes-128-cbc', key, iv);
    const decrypted = Buffer.concat([
      decipher.update(Buffer.from(tracking.trim(), 'hex')),
      decipher.final(),
    ]).toString('utf8');

    const parsed = JSON.parse(decrypted);
    const stream = parsed && parsed.stream;
    if (!stream) return [];

    const out = [];
    for (const k of ['hls', 'tiktok']) {
      if (typeof stream[k] === 'string' && stream[k].startsWith('http')) {
        out.push({
          name: 'TurboEmbed',
          url: stream[k],
          headers: { Referer: `https://${host}/` },
          isM3u8: true,
        });
      }
    }
    return out;
  } catch {
    return [];
  }
}

async function resolveWatch(url, base) {
  const host = hostOf(url);
  if (host.includes('playdrive') || host.includes('play4u')) return paPlayStreams(url);
  if (host.includes('vidaraa')) return vidaraaStreams(url);
  if (host.includes('hdstream4u')) return hdstream4uStreams(url);
  if (host.includes('hubstream')) {
    const targets = await hubstreamTargets(url);
    const out = [];
    for (const t of targets) out.push(...(await resolveWatch(t, base)));
    return out;
  }
  if (host.includes('turboembed')) {
    if (url.includes('/e/')) return [];
    return turboStreams(url);
  }
  if (url.endsWith('.m3u8') || url.includes('master.txt')) {
    return [{ name: 'Watch', url, headers: { Referer: base }, isM3u8: true }];
  }
  return [];
}

async function hubcdnDirect(url, base) {
  const html = await fetchText(url, base);
  if (!html) return null;
  const reurl = (/var\s+reurl\s*=\s*"([^"]+)"/.exec(html) || [])[1];
  if (!reurl) return null;

  let carrier = reurl;
  const rMatch = /[?&]r=([A-Za-z0-9+/=_-]+)/.exec(reurl);
  if (rMatch) {
    try {
      carrier = b64Decode(rMatch[1]);
    } catch {
      carrier = reurl;
    }
  }
  const linkMatch = /link=(https?:\/\/[^&"']+)/.exec(carrier);
  if (linkMatch) {
    try {
      return decodeURIComponent(linkMatch[1]);
    } catch {
      return linkMatch[1];
    }
  }
  return carrier.startsWith('http') ? carrier : null;
}

async function resolveRedirect(url, base) {
  try {
    const res = await fetchWithTimeout(
      url,
      { headers: browserHeaders(base), redirect: 'manual' },
      8000
    );
    const loc = res.headers.get('location') || '';
    return loc.startsWith('http') ? loc : null;
  } catch {
    return null;
  }
}

async function resolveRedirectChain(url, base, depth = 0) {
  if (depth > 3) return null;
  try {
    const res = await fetchWithTimeout(
      url,
      { headers: browserHeaders(base), redirect: 'manual' },
      8000
    );
    const loc = res.headers.get('location') || '';
    if (loc.startsWith('http')) {
      const direct = [
        'r2.cloudflarestorage',
        '.r2.dev',
        'googleusercontent',
        'pixeldrain',
        'fuckingfast',
      ].some((d) => loc.includes(d));
      return direct ? loc : resolveRedirectChain(loc, base, depth + 1);
    }
    if (res.ok) {
      const ct = (res.headers.get('content-type') || '').toLowerCase();
      if (ct.startsWith('video') || ct.includes('mpegurl') || ct.includes('octet-stream')) {
        return url;
      }
    }
  } catch {
    return null;
  }
  return null;
}

function pixelFileUrl(html, href) {
  const m = /var\s+pxl\s*=\s*["']([^"']+)["']/.exec(html);
  const link = m && m[1].startsWith('http') ? m[1] : href;
  if (!link || !link.startsWith('http')) return null;
  if (link.includes('/api/file/')) return link;
  const uMatch = /pixeldrain\.dev\/u\/([A-Za-z0-9]+)/.exec(link);
  if (uMatch) return `https://pixeldrain.dev/api/file/${uMatch[1]}`;
  if (hostOf(link).includes('pixeldrain.dev')) {
    const id = link.split('?')[0].replace(/\/+$/, '').split('/').pop();
    if (id) return `https://pixeldrain.dev/api/file/${id}`;
  }
  if (hostOf(link).includes('pixel.hubcloud')) return null;
  return link.toLowerCase().includes('download') ? link : null;
}

async function hubcloudDirect(url, base) {
  const html = await fetchText(url, base);
  if (!html) return [];
  const $ = cheerio.load(html);
  const header = $('div.card-header').first().text();
  if (/\.(zip|rar|7z)\s*$/i.test(header)) return [];

  let generateUrl = null;
  $('a.btn, a[download]').each((_, el) => {
    if (!generateUrl && /generate/i.test($(el).text())) {
      generateUrl = ($(el).attr('href') || '').trim();
    }
  });

  let generateHtml = null;
  let generateBaseUrl = url;
  if (generateUrl) {
    generateBaseUrl = absolute(generateUrl, `https://${hostOf(url)}`);
    generateHtml = await fetchText(generateBaseUrl, url, 10000);
  }

  const scopes = [];
  if (generateHtml) scopes.push({ html: generateHtml, $: cheerio.load(generateHtml), baseUrl: generateBaseUrl });
  scopes.push({ html, $, baseUrl: url });

  const candidates = [];
  for (const scope of scopes) {
    scope.$('a[href]').each((_, el) => {
      const a = scope.$(el);
      const href = absolute(a.attr('href'), scope.baseUrl);
      if (!href.startsWith('http') || isJunk(href)) return;
      const id = (a.attr('id') || '').toLowerCase();
      const text = a.text().toLowerCase();
      let name = null;
      if (id === 's3' || text.includes('fslv2')) name = 'FSLv2';
      else if (id === 'fsl' || text.includes('fsl server')) name = 'FSL';
      else if (id === 't3dl' || text.includes('t3 server')) name = 'T3';
      else if (id === 'pxl-1' || text.includes('pixelserver')) name = 'PixelDrain';
      else if (text.includes('10gbps')) name = '10Gbps';
      else if (text.includes('buzz')) name = 'Buzz';
      else if (text.includes('instant')) name = 'Instant';
      if (name) candidates.push({ name, href, scopeHtml: scope.html });
    });
  }

  const out = [];
  await runPool(candidates, 5, async (c) => {
    let resolved = c.href;
    if (c.name === 'T3' || c.name === 'Instant') resolved = await resolveRedirect(c.href, base);
    else if (c.name === 'PixelDrain') resolved = pixelFileUrl(c.scopeHtml, c.href);
    else if (c.name === '10Gbps' || c.name === 'Buzz') resolved = await resolveRedirectChain(c.href, base);
    if (resolved && resolved.startsWith('http')) out.push({ name: c.name, url: resolved });
  });

  if (generateHtml) {
    for (const m of generateHtml.matchAll(/"(https?:\/\/[^"\\]+r2\.cloudflarestorage\.com\/[^"\\]+)"/g)) {
      const link = m[1].replace(/\\u0026/g, '&').replace(/\\\//g, '/').replace(/&amp;/g, '&');
      out.push({ name: 'T3', url: link });
    }
  }

  const seen = new Set();
  const dedup = [];
  for (const item of out) {
    if (item.url.startsWith('http') && !seen.has(item.url)) {
      seen.add(item.url);
      dedup.push(item);
    }
  }
  return dedup.slice(0, 10);
}

async function hubdriveLinks(url, base) {
  const html = await fetchText(url, base);
  if (!html) return [];
  const $ = cheerio.load(html);
  const out = [];
  if (url.includes('/packs/')) {
    $('a[href]').each((_, el) => {
      const href = absolute($(el).attr('href'), url);
      if (/\/file\/\d+/.test(href)) out.push(href);
    });
    return [...new Set(out)].slice(0, 15);
  }
  $('a[href]').each((_, el) => {
    const href = absolute($(el).attr('href'), url);
    if (!href.startsWith('http') || href.includes('/tg/')) return;
    const h = hostOf(href);
    if (h.includes('hubcloud') || h.includes('hubcdn')) out.push(href);
  });
  return [...new Set(out)].slice(0, 10);
}

async function hblinksTargets(url, base) {
  const html = await fetchText(url, base);
  if (!html) return [];
  const $ = cheerio.load(html);
  const out = [];
  $('div.entry-content a[href], main a[href], a[href]').each((_, el) => {
    const href = absolute($(el).attr('href'), url);
    if (!href.startsWith('http') || isJunk(href)) return;
    if (isDownloadHost(href) || isWatchHost(href)) out.push(href);
  });
  return [...new Set(out)].slice(0, 10);
}

async function fourKLinks(url, base) {
  const html = await fetchText(url, base);
  if (!html) return [];
  const $ = cheerio.load(html);
  const out = [];
  $('a[href]').each((_, el) => {
    const href = absolute($(el).attr('href'), url);
    if (hostOf(href).includes('greenmotors')) out.push(href);
  });
  return [...new Set(out)].slice(0, 10);
}

function rot13(str) {
  return str.replace(/[a-zA-Z]/g, (c) => {
    const base = c <= 'Z' ? 65 : 97;
    return String.fromCharCode(((c.charCodeAt(0) - base + 13) % 26) + base);
  });
}

async function idLinkTarget(url, base) {
  const html = await fetchText(url, base);
  if (!html) return null;
  const tokens = [
    ...[...html.matchAll(/s\('o','([A-Za-z0-9+/=]+)'/g)].map((m) => m[1]),
    ...[...html.matchAll(/ck\('_wp_http_\d+','([^']+)'/g)].map((m) => m[1]),
  ];
  if (!tokens.length) return null;

  let decodedText;
  try {
    const once = Buffer.from(
      Buffer.from(tokens.join(''), 'base64').toString('latin1'),
      'base64'
    ).toString('latin1');
    decodedText = Buffer.from(rot13(once), 'base64').toString('utf8');
  } catch {
    return null;
  }

  let obj;
  try {
    obj = JSON.parse(decodedText);
  } catch {
    return decodedText.startsWith('http') ? decodedText : null;
  }

  const data = String(obj.data || '').trim();
  const blog = String(obj.blog_url || '').trim();
  if (data && blog) {
    try {
      const res = await fetchWithTimeout(
        `${blog}?re=${data}`,
        { headers: browserHeaders(url), redirect: 'manual' },
        8000
      );
      const body = cheerio.load(await res.text()).text().trim();
      if (body.startsWith('http')) return body;
    } catch {
      // continue
    }
  }

  const encO = String(obj.o || '').trim();
  if (encO) {
    try {
      const dec = b64Decode(encO);
      if (dec.startsWith('http')) return dec;
    } catch {
      if (encO.startsWith('http')) return encO;
    }
  }

  const link = String(obj.l || '').trim();
  if (link.startsWith('http')) return link;
  if (link) {
    try {
      const dec = b64Decode(link);
      if (dec.startsWith('http')) return dec;
    } catch {
      return null;
    }
  }
  return null;
}

async function resolveChain(url, base, depth = 0) {
  if (depth > 4) return [];
  const host = hostOf(url);
  if (host.includes('greenmotors')) {
    const target = await idLinkTarget(url, base);
    return target ? resolveChain(target, base, depth + 1) : [];
  }
  if (host.includes('hblinks')) {
    const links = await hblinksTargets(url, base);
    return (await runPool(links, 4, (u) => resolveChain(u, base, depth + 1))).flat().filter(Boolean);
  }
  if (host.includes('hubdrive')) {
    const links = await hubdriveLinks(url, base);
    return (await runPool(links, 4, (u) => resolveChain(u, base, depth + 1))).flat().filter(Boolean);
  }
  if (host.includes('hubcloud')) {
    const list = await hubcloudDirect(url, base);
    return list.map((x) => ({ name: x.name, url: x.url, headers: {}, isM3u8: false }));
  }
  if (host.includes('hubcdn')) {
    const direct = await hubcdnDirect(url, base);
    return direct ? [{ name: 'Instant', url: direct, headers: {}, isM3u8: false }] : [];
  }
  if (host.includes('4khdhub')) {
    const links = await fourKLinks(url, base);
    return (await runPool(links, 4, (u) => resolveChain(u, base, depth + 1))).flat().filter(Boolean);
  }
  return [
    {
      name: 'Server',
      url,
      headers: {},
      isM3u8: url.endsWith('.m3u8') || url.includes('master.txt'),
    },
  ];
}

async function resolveEntry(entry, base) {
  const out = [];
  const targets = await resolveChain(entry.url, base, 0);
  for (const t of targets) {
    if (!t || !t.url || isSitePage(t.url)) continue;
    if (isWatchHost(t.url) || t.isM3u8) {
      const watchList = await resolveWatch(t.url, base);
      if (watchList.length) {
        out.push(...watchList);
      } else if (t.url.endsWith('.m3u8') || t.url.includes('master.txt')) {
        out.push({ name: t.name, url: t.url, headers: t.headers || {}, isM3u8: true });
      }
    } else {
      out.push({ name: t.name, url: t.url, headers: t.headers || {}, isM3u8: false });
    }
  }
  const seen = new Set();
  return out.filter((x) => {
    if (!x.url || seen.has(x.url)) return false;
    seen.add(x.url);
    return true;
  });
}

// ============================================================================
// Title-First Search (Pingora Typesense: Title + IMDb parallel + WP fallback)
// ============================================================================
async function typesenseSearch(query, base) {
  const url =
    `https://search.pingora.fyi/collections/post/documents/search?q=${encodeURIComponent(query)}` +
    `&query_by=post_title,category,stars,director,imdb_id` +
    `&query_by_weights=4,2,2,2,4&sort_by=sort_by_date:desc` +
    `&limit=20&highlight_fields=none&use_cache=true&page=1`;
  try {
    const res = await fetchWithTimeout(
      url,
      { headers: { 'User-Agent': UA, Referer: `${base}/` } },
      8000
    );
    if (!res || !res.ok) return [];
    const json = await res.json();
    const hits = (json && json.hits) || [];
    const out = [];
    for (const h of hits) {
      const d = h && h.document;
      if (!d || !d.post_title || !d.permalink) continue;
      let postUrl = d.permalink;
      try {
        const p = new URL(d.permalink).pathname;
        if (p) postUrl = `${base}${p}`;
      } catch {
        if (d.permalink.startsWith('/')) postUrl = `${base}${d.permalink}`;
      }
      out.push({
        rawTitle: d.post_title,
        url: postUrl,
        imdbId: d.imdb_id || null,
        series: looksLikeSeries(d.post_title),
        season: seasonOf(d.post_title),
      });
    }
    return out;
  } catch {
    return [];
  }
}

async function wpSearch(query, base) {
  const html = await fetchText(`${base}/?s=${encodeURIComponent(query)}`, `${base}/`, 8000);
  if (!html) return [];
  const $ = cheerio.load(html);
  const out = [];
  const seen = new Set();

  $('ul.recent-movies li.thumb, article').each((_, el) => {
    const node = $(el);
    const a = node.find('figure a[href], h2 a[href], h3 a[href], a[href]').first();
    const href = absolute(a.attr('href'), base);
    const rawTitle =
      (node.find('img.nx-poster').attr('alt') || '').trim() ||
      node.find('figcaption p, h2, h3').first().text().trim() ||
      (a.attr('title') || a.text() || '').trim();
    if (!href || !rawTitle || seen.has(href)) return;
    seen.add(href);
    out.push({
      rawTitle,
      url: href,
      imdbId: null,
      series: looksLikeSeries(rawTitle),
      season: seasonOf(rawTitle),
    });
  });

  return out;
}

async function findMatchingPosts({ type, title, altTitles = [], year, imdbId, season }, base, trace = null) {
  const allTargets = [title, ...(altTitles || [])].filter(Boolean);
  const queries = buildSearchQueries(title, altTitles);
  if (trace) trace.queries = queries;

  const candMap = new Map();
  const addList = (list) => {
    for (const c of list || []) {
      if (c && c.url && !candMap.has(c.url)) candMap.set(c.url, c);
    }
  };

  // Search BOTH cleaned title AND imdbId in parallel so neither misses new releases
  const jobs = [];
  if (queries[0]) jobs.push(typesenseSearch(queries[0], base));
  if (imdbId) jobs.push(typesenseSearch(imdbId, base));
  if (queries[1]) jobs.push(typesenseSearch(queries[1], base));

  (await Promise.all(jobs)).forEach(addList);

  const rankAll = () =>
    [...candMap.values()]
      .map((c) => ({
        item: c,
        score: scoreTitleMatch(c.rawTitle, allTargets, {
          targetYear: year,
          targetType: type,
          candIsSeries: c.series,
          targetImdb: imdbId,
          candImdb: c.imdbId,
          targetSeason: season,
        }),
      }))
      .sort((a, b) => b.score - a.score);

  let ranked = rankAll();

  // WordPress fallback if Pingora Typesense didn't find a strong match
  if ((!ranked.length || ranked[0].score < 85) && queries[0]) {
    addList(await wpSearch(queries[0], base));
    ranked = rankAll();
  }

  if (trace) {
    trace.searchHits = candMap.size;
    trace.topCandidates = ranked.slice(0, 3).map((x) => `${x.item.rawTitle} [${x.score}]`);
  }

  return ranked.filter((x) => x.score >= 70).slice(0, 2).map((x) => x.item);
}

// ============================================================================
// Public Export for Multi-Provider Aggregator
// ============================================================================
async function getStreamsForTitle(
  { type = 'movie', title, altTitles = [], year = null, imdbId = null, season = null, episode = null },
  trace = null
) {
  const base = await getDomain();
  if (trace) trace.domain = base;

  const matches = await findMatchingPosts({ type, title, altTitles, year, imdbId, season }, base, trace);
  if (!matches.length) return [];

  for (const matched of matches) {
    const html = await fetchText(matched.url, `${base}/`, 11000);
    if (!html) continue;

    const detail = parseDetail(html, matched.url);
    if (!detail) continue;

    let entries = detail.packEntries;
    if (type === 'series' && episode !== null) {
      const epMatched = detail.entries.filter((e) => e.episode === Number(episode));
      if (!epMatched.length) continue;
      entries = epMatched;
    }
    if (!entries.length) continue;

    const seenUrls = new Set();
    const streams = [];

    await runPool(entries, 6, async (entry) => {
      const resolvedList = await resolveEntry(entry, base);
      for (const r of resolvedList) {
        if (!r.url || seenUrls.has(r.url)) continue;
        seenUrls.add(r.url);

        const qInt = qualityOf(r.url) || entry.qualityInt || 1080;
        const qLabel = qInt > 0 ? `${qInt}p` : entry.quality || 'HD';
        const reqHeaders = { ...(r.headers || {}) };
        if (r.isM3u8 && !reqHeaders['User-Agent']) reqHeaders['User-Agent'] = UA;

        const streamObj = {
          name: `HDHub4u\n${qLabel}`,
          title: `${r.name} ${qLabel}${r.isM3u8 ? ' [HLS]' : ''}\n${detail.title}`,
          url: r.url,
          _quality: qInt,
        };

        if (Object.keys(reqHeaders).length > 0) {
          streamObj.behaviorHints = {
            notWebReady: Boolean(r.isM3u8),
            proxyHeaders: { request: reqHeaders },
          };
        }
        streams.push(streamObj);
      }
    });

    if (streams.length > 0) {
      if (trace) trace.matched = matched.rawTitle;
      streams.sort((a, b) => (b._quality || 0) - (a._quality || 0));
      return streams.map(({ _quality, ...rest }) => rest);
    }
  }

  return [];
}

module.exports = {
  name: 'HDHub4u',
  getStreamsForTitle,
};
