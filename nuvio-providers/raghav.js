const cheerio = require('cheerio');
const { titleMatches } = require('./matching');
const { resolveMirror, mediaUrl } = require('./mirrors');
const { mapLimit, firstSuccessful } = require('./concurrency');
const { createProvider: eclipsia } = require('./eclipsia');

async function get(url, referer) {
  try {
    const r = await fetch(url, { headers: { 'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36', ...(referer ? { Referer: referer } : {}) }, signal: AbortSignal.timeout(12000) });
    return r.ok ? { text: await r.text(), url: r.url } : null;
  } catch { return null; }
}
function multiHits(json, base, type) {
  const hits = [];
  for (const key of ['results', 'movies', 'tv_shows']) for (const item of json[key] || []) {
    if (item.type && item.type !== (type === 'series' ? 'tv' : 'movie')) continue;
    try {
      const url = new URL(item.url, base);
      if (!item.url || url.origin !== new URL(base).origin) continue;
      const title = item.title || item.name;
      if (title) hits.push({ url: url.href, title: item.year ? title + ' (' + item.year + ')' : title });
    } catch {}
  }
  return hits;
}
function matches(hit, ctx) {
  return titleMatches(hit.title, [ctx.title, ...(ctx.altTitles || [])], ctx.year);
}
function multiProvider() {
  return { async getStreamsForTitle(ctx) {
    if (!ctx.title || (ctx.type === 'series' && (!ctx.season || !ctx.episode))) return [];
    for (const base of ['https://m1.multimovies.courses', 'https://multimovies.wtf', 'https://m1.multimovies.bar']) {
      const result = await get(base + '/api/search?q=' + encodeURIComponent(ctx.title) + '&limit=20', base + '/');
      if (!result) continue;
      let hits;
      try { hits = multiHits(JSON.parse(result.text), base, ctx.type).filter(h => matches(h, ctx)); } catch { continue; }
      for (const hit of hits.slice(0, 2)) {
        const page = await get(hit.url, base);
        if (!page) continue;
        const $ = cheerio.load(page.text), urls = new Set();
        $('iframe[src],iframe[data-src],[data-url],a[href]').each((_, el) => {
          const raw = $(el).attr('data-url') || $(el).attr('data-src') || $(el).attr('src') || $(el).attr('href');
          if (!raw) return;
          try {
            const u = new URL(raw, page.url);
            if (/vidbolt\.xyz|vidrift\.net|vidout\.pages\.dev|theneozen|iqsmartgames|modiplay/i.test(u.hostname) || mediaUrl(u.href)) urls.add(u.href);
          } catch {}
        });
        const groups = await mapLimit([...urls].slice(0, 8), 3, async url => {
          const u = new URL(url);
          if (/^(?:www\.)?vidbolt\.xyz$/i.test(u.hostname)) {
            const ids = /^\/embed\/(movie|tv)\/(\d+)(?:\/(\d+)\/(\d+))?/.exec(u.pathname);
            if (!ids || !ctx.tmdbId || ids[2] !== String(ctx.tmdbId) ||
                (ctx.type === 'series' ? ids[1] !== 'tv' || +ids[3] !== +ctx.season || +ids[4] !== +ctx.episode : ids[1] !== 'movie')) return [];
            return eclipsia('esvyl').getStreamsForTitle(ctx);
          }
          if (mediaUrl(url)) return resolveMirror(url, page.url, 'MultiMovies');
          return [];
        });
        const streams = groups.flat().map(s => ({ ...s, name: 'MultiMovies' }));
        if (streams.length) return streams;
      }
    }
    return [];
  } };
}
function driveLinks(html, episode) {
  const $ = cheerio.load(html);
  let root = $('article, .entry-content').first();
  for (const script of $('script').toArray()) {
    const blob = /const\s+encoded\s*=\s*"([A-Za-z0-9+/=]+)"/.exec($(script).html() || '')?.[1];
    if (blob) {
      const decoded = Buffer.from(blob, 'base64').toString('utf8');
      if (decoded.includes('<')) { const doc = cheerio.load(decoded); root = doc.root(); break; }
    }
  }
  if (!root.length) return [];
  if (!episode) return root.find('a[href]').toArray().map(el => $(el).attr('href')).filter(Boolean);
  const links = [];
  root.find('h4').each((_, el) => {
    const n = /\bepisodes?\s*:?\s*0*(\d+)\b/i.exec($(el).text());
    if (!n || +n[1] !== +episode) return;
    let next = $(el).next();
    for (let i = 0; i < 3 && next.length; i++, next = next.next()) {
      const found = next.find('a[href]').toArray().map(a => $(a).attr('href')).filter(Boolean);
      if (found.length) { links.push(...found); break; }
    }
  });
  return links;
}
async function fastLink(url, referer) {
  const r = await get(url, referer);
  if (!r) return [];
  const reurl = /var\s+reurl\s*=\s*"([^"]+)"/.exec(r.text)?.[1];
  if (!reurl) return [];
  let carrier = reurl;
  try {
    const encoded = new URL(reurl, url).searchParams.get('r');
    if (encoded) carrier = Buffer.from(encoded, 'base64url').toString('utf8');
  } catch {}
  const link = /link=(https?:\/\/[^&"'\s]+)/.exec(carrier)?.[1];
  if (!link) return [];
  try { return [{ name: 'TheMoviesFlix', title: 'G-Direct', url: decodeURIComponent(link), headers: { Referer: new URL(url).origin + '/' } }]; } catch { return []; }
}
function tmfProvider() {
  return { async getStreamsForTitle(ctx) {
    if (!ctx.title || (ctx.type === 'series' && (!ctx.season || !ctx.episode))) return [];
    return (await firstSuccessful(['https://one.1moviesflix.lol', 'https://themoviesflixhq.com', 'https://moviesflixhq.com'], 3, async base => {
      const search = await get(base + '/?s=' + encodeURIComponent(ctx.title));
      if (!search) return null;
      const $ = cheerio.load(search.text), hits = [];
      $('article.latestpost a#featured-thumbnail').each((_, el) => {
        const a = $(el);
        try {
          const url = new URL(a.attr('href'), search.url);
          if (url.origin === new URL(search.url).origin) hits.push({ url: url.href, title: a.attr('title') || a.find('img').attr('alt') });
        } catch {}
      });
      for (const hit of hits.filter(h => matches(h, ctx)).slice(0, 2)) {
        const page = await get(hit.url, base);
        if (!page) continue;
        const doc = cheerio.load(page.text), groups = [];
        doc('.mfx-download-group').each((_, el) => {
          const group = doc(el), label = group.find('h3').first().text();
          if (/\b(zip|rar|7z|batch)\b/i.test(label)) return;
          const season = /\b(?:season\s*|s)(\d+)\b/i.exec(label);
          if (ctx.type === 'series' && +(season?.[1] || 1) !== +ctx.season) return;
          group.find('a[href]').each((_, a) => {
            const text = doc(a).text();
            if (/\b(zip|rar|7z|batch)\b/i.test(text)) return;
            try { groups.push(new URL(doc(a).attr('href'), page.url).href); } catch {}
          });
        });
        const streams = await mapLimit(groups.slice(0, 6), 3, async link => {
          const drive = await get(link, base);
          if (!drive) return [];
          const urls = driveLinks(drive.text, ctx.type === 'series' ? ctx.episode : null);
          const resolved = await mapLimit(urls.slice(0, 12), 4, async raw => {
            try {
              const url = new URL(raw, drive.url).href;
              if (/fastdl\.|hubcdn\./i.test(url)) return fastLink(url, drive.url);
              return resolveMirror(url, drive.url, 'TheMoviesFlix');
            } catch { return []; }
          });
          return resolved.flat();
        });
        if (streams.flat().length) return streams.flat();
      }
      return null;
    })) || [];
  } };
}
module.exports = { multiProvider, tmfProvider, multiHits, driveLinks };
