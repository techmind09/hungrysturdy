const cheerio = require('cheerio');

const UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';

const STOP_WORDS = new Set([
  'the', 'a', 'an', 'of', 'in', 'on', 'at', 'to', 'for', 'and', 'or', 'is', 'are', 'with', 'by', 'part',
]);

const JUNK_VIDEO_RE =
  /\b(8d\s*audio|ambient\s*music|sleep\s*music|melancholic|melody|soundtrack|ost|bgm|lofi|lo-fi|slowed|reverb|remix|ringtone|theme\s*song|piano\s*cover|guitar\s*cover|full\s*album|jukebox|lyrical|video\s*song|official\s*trailer|teaser\s*trailer|ending\s*explained|movie\s*recap|recap|reaction|whatsapp\s*status|fan\s*edit|mashup)\b/i;

function normalize(str) {
  return String(str || '')
    .toLowerCase()
    .replace(/&amp;/g, 'and')
    .replace(/['’`]/g, '')
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function cleanSearchQuery(title) {
  return String(title || '')
    .replace(/\((?:19|20)\d{2}\)/g, ' ')
    .replace(/\[[^\]]*\]/g, ' ')
    .replace(/[:–—|]/g, ' ')
    .replace(/['’`]/g, '')
    .replace(/\s+/g, ' ')
    .trim();
}

function getSearchVariants(title) {
  const out = [];
  const add = (q) => {
    const clean = cleanSearchQuery(q);
    if (clean.length >= 2 && !out.includes(clean)) out.push(clean);
  };

  add(title);

  const raw = String(title || '');
  if (raw.includes(':')) {
    const before = raw.split(':')[0].trim();
    const after = raw.split(':').slice(1).join(' ').trim();
    if (before.length >= 3) add(before);
    if (after.length >= 5) add(after);
  } else if (raw.includes(' - ')) {
    const before = raw.split(' - ')[0].trim();
    if (before.length >= 3) add(before);
  }

  const noThe = cleanSearchQuery(raw).replace(/^the\s+/i, '').trim();
  if (noThe.length >= 3 && !out.includes(noThe)) out.push(noThe);

  return out.slice(0, 3);
}

function stripReleaseJunk(raw) {
  let s = String(raw || '')
    .replace(/&#8211;/g, '-')
    .replace(/&#8217;/g, "'")
    .replace(/&#038;|&amp;/g, '&')
    .replace(/^\s*(?:download|watch)\s+/i, '')
    .replace(/^\s*\[[^\]]{1,30}\]\s*/g, '')
    .trim();

  s = s.replace(/\s*\((?:19|20)\d{2}\).*$/i, '');
  s = s.replace(
    /\s+(?:2160p|1440p|1080[pi]|720[pi]|480[pi]|360p|4k|uhd|web-?dl|web-?rip|blu-?ray|hdrip|hdtv|hdts|hdcam|dvdrip|hindi|dual[\s-]?audio|multi[\s-]?audio|english|tamil|telugu|malayalam|kannada|punjabi|bengali|marathi|full\s+movie|watch\s+online|season\s*\d+|s\d{1,2}\b|complete|all\s+episodes|esub|x26[45]|hevc|hq\s+dubbed|unofficial\s+dubbed)\b.*$/i,
    ''
  );
  s = s.replace(/\s*[|\[].*$/, '');
  return s.replace(/\s+/g, ' ').trim();
}

function extractSequelNumber(normStr) {
  const m = /\b([2-9]|ii|iii|iv|v)\b/.exec(normStr);
  if (!m) return null;
  const map = { ii: '2', iii: '3', iv: '4', v: '5' };
  return map[m[1]] || m[1];
}

function extractYear(raw) {
  const m = /\b(19\d{2}|20\d{2})\b/.exec(String(raw || ''));
  return m ? parseInt(m[1], 10) : null;
}

function scoreCandidate(candidate, targets, options = {}) {
  return require('../../matching').strictScore(candidate, targets, options);
}

async function resolveHubCloud(url, referer = '') {
  try {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 11000);
    const res = await fetch(url, {
      headers: { 'User-Agent': UA, ...(referer ? { Referer: referer } : {}) },
      redirect: 'follow',
      signal: controller.signal,
    });
    clearTimeout(timer);
    if (!res.ok) return [];
    const html = await res.text();
    const finalUrl = res.url || url;
    const origin = new URL(finalUrl).origin;
    const $ = cheerio.load(html);

    if (/\.(zip|rar|7z)\s*$/i.test($('div.card-header').first().text())) return [];

    let genHref = null;
    $('a.btn, a[download]').each((_, el) => {
      if (!genHref && /generate/i.test($(el).text())) genHref = ($(el).attr('href') || '').trim();
    });

    let targetHtml = html;
    if (genHref) {
      const genUrl = genHref.startsWith('http') ? genHref : `${origin}${genHref}`;
      const c2 = new AbortController();
      const t2 = setTimeout(() => c2.abort(), 11000);
      const gRes = await fetch(genUrl, {
        headers: { 'User-Agent': UA, Referer: finalUrl },
        redirect: 'follow',
        signal: c2.signal,
      }).catch(() => null);
      clearTimeout(t2);
      if (gRes && gRes.ok) targetHtml = await gRes.text();
    }

    const $g = cheerio.load(targetHtml);
    const out = [];
    const seen = new Set();

    const add = (name, link) => {
      if (!link || !link.startsWith('http') || seen.has(link)) return;
      seen.add(link);
      out.push({ name, url: link });
    };

    $g('a[href]').each((_, el) => {
      const a = $g(el);
      const href = (a.attr('href') || '').trim();
      if (!href.startsWith('http')) return;
      const low = a.text().toLowerCase();
      const h = href.toLowerCase();
      if (low.includes('fslv2') || h.includes('.r2.cloudflarestorage.com')) add('FSLv2', href);
      else if (low.includes('fsl') || h.includes('.r2.dev')) add('FSL', href);
      else if (low.includes('pixelserver') || h.includes('pixeldrain')) {
        const id = href.split('?')[0].replace(/\/+$/, '').split('/').pop();
        if (id && !h.includes('pixel.hubcloud')) {
          add('PixelDrain', `${new URL(href).origin}/api/file/${id}`);
        }
      }
    });

    const pxl = /var\s+pxl\s*=\s*["']([^"']+)["']/.exec(targetHtml);
    if (pxl && pxl[1].startsWith('http') && pxl[1].includes('pixeldrain')) {
      const id = pxl[1].split('?')[0].replace(/\/+$/, '').split('/').pop();
      if (id) add('PixelDrain', `${new URL(pxl[1]).origin}/api/file/${id}`);
    }

    return out;
  } catch {
    return [];
  }
}

module.exports = {
  normalize,
  cleanSearchQuery,
  getSearchVariants,
  stripReleaseJunk,
  scoreCandidate,
  resolveHubCloud,
};
