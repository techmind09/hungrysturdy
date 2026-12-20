const { dispatchHost } = require('./upstream/providers/kmmovies');
const { resolveHubCloud } = require('./upstream/providers/matcher');
const cheerio = require('cheerio');

function mediaUrl(url) {
  return /\.(?:m3u8|mpd|mp4|mkv|webm)(?:[?#]|$)/i.test(url) ||
    /^https:\/\/video-downloads\.googleusercontent\.com\//i.test(url);
}

async function resolveMirror(url, referer, label = '', quality = 0) {
  let parsed;
  try { parsed = new URL(url); } catch { return []; }
  if (!['https:', 'http:'].includes(parsed.protocol)) return [];
  const out = [], seen = new Set();
  if (mediaUrl(url)) {
    return [{ name: label || parsed.hostname, title: label || parsed.hostname, url,
      headers: referer ? { Referer: referer } : {} }];
  }
  try {
    if (/hubcloud|gamerxyt/i.test(parsed.hostname)) {
      const streams = await resolveHubCloud(url, referer);
      for (const s of streams || []) if (s.url && !seen.has(s.url)) {
        seen.add(s.url);
        out.push({ name: s.name, title: s.name || label, url: s.url,
          headers: { ...(s.headers || {}), ...(referer ? { Referer: referer } : {}) } });
      }
    } else if (/gdflix/i.test(parsed.hostname)) {
      const response = await fetch(url, { headers: { Referer: referer || parsed.origin + '/' }, signal: AbortSignal.timeout(10000) });
      if (!response.ok) return [];
      const $ = cheerio.load(await response.text());
      const targets = new Set();
      const origin = new URL(response.url || url).origin;
      $('div.text-center a[href], div.card-body a[href]').each((_, el) => {
        const a = $(el), text = a.text().trim(), href = new URL(a.attr('href'), response.url || url).href;
        if (/cloud download|10gbps|instant|pixel/i.test(text)) {
          if (mediaUrl(href) || /cloudflarestorage|\.r2\.dev/i.test(href))
            out.push({ name: 'GDFlix', title: 'GDFlix · ' + text, url: href, headers: { Referer: url } });
          else if (/download/i.test(text) && /\/file\/[A-Za-z0-9]+/.test(href)) {
            const id = new URL(href).pathname.split('/').filter(Boolean).pop();
            out.push({ name: 'GDFlix', title: 'GDFlix · ' + text, url: origin + '/api/file/' + id + '?download', headers: { Referer: url } });
          } else targets.add(href);
        }
      });
      $('a[href]').each((_, el) => {
        try {
          const href = new URL($(el).attr('href'), response.url || url);
          if (mediaUrl(href.href) || /(?:^|\.)(?:gofile\.io|vikingfile\.com|buzzheavier\.com|pixeldrain\.(?:dev|com)|send\.now)$/.test(href.hostname)) targets.add(href.href);
        } catch {}
      });
      for (const target of targets) out.push(...await resolveMirror(target, url, 'GDFlix · ' + label, quality));
    } else if (/speedostream|vidsrc/i.test(parsed.hostname)) {
      const response = await fetch(url, { headers: { Referer: referer || parsed.origin + '/' }, signal: AbortSignal.timeout(10000) });
      if (!response.ok) return [];
      let html = await response.text(), player = response.url || url;
      if (/vidsrc/i.test(parsed.hostname)) {
        const src = cheerio.load(html)('iframe[src]').first().attr('src');
        if (src) {
          player = new URL(src, player).href;
          const nested = await fetch(player, { headers: { Referer: url }, signal: AbortSignal.timeout(10000) });
          if (!nested.ok) return [];
          html = await nested.text();
        }
      }
      const matches = html.match(/https?:[^"'\s<>\\]+\.m3u8(?:\?[^"'\s<>\\]*)?/gi) || [];
      for (const link of new Set(matches)) out.push({ name: parsed.hostname, title: label || parsed.hostname, url: link, headers: { Referer: player } });
    } else {
      await dispatchHost(url, referer, quality, label ? ' · ' + label : '', out, seen);
    }
  } catch { /* a failed mirror must not hide other mirrors */ }
  return out;
}
module.exports = { mediaUrl, resolveMirror };
