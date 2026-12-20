const cheerio = require('cheerio');
const { titleMatches } = require('./matching');
const { resolveMirror, mediaUrl } = require('./mirrors');
const { episodeLinks } = require('./upstream/providers/desi-wp');
const { mapLimit } = require('./concurrency');

const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36';
const sites = {
  bollyflix: ['BollyFlix', 'https://new1.bollyflix.tours'],
  moviesmod: ['Moviesmod', 'https://moviesmod.free'],
  topmovies: ['TopMovies', 'https://moviesleech.club']
};
let domains, domainUntil = 0, pending;
async function get(url, referer, timeout = 12000) {
  try {
    const r = await fetch(url, { headers: { 'User-Agent': UA, ...(referer ? { Referer: referer } : {}) }, signal: AbortSignal.timeout(timeout) });
    return r.ok ? { text: await r.text(), url: r.url } : null;
  } catch { return null; }
}
async function originFor(key) {
  if (!domains || Date.now() > domainUntil) {
    if (!pending) pending = get('https://raw.githubusercontent.com/SaurabhKaperwan/Utils/refs/heads/main/urls.json', null, 2500)
      .then(r => {
        let updated = false;
        try { if (r) { domains = JSON.parse(r.text); updated = true; } } catch {}
        domainUntil = Date.now() + (updated ? 300000 : 15000);
      })
      .finally(() => { pending = null; });
    await pending;
  }
  try {
    const url = new URL(domains?.[key] || sites[key][1]);
    return url.protocol === 'https:' && !url.username && !url.password ? url.origin : sites[key][1];
  } catch { return sites[key][1]; }
}
function searchCards(html, base) {
  const $ = cheerio.load(html), cards = [];
  $('div.post-cards > article').each((_, el) => {
    const a = $(el).find('a[title][href]').first();
    try {
      const url = new URL(a.attr('href'), base);
      if (url.origin !== new URL(base).origin) return;
      cards.push({ title: a.attr('title').replace(/^Download\s+/i, ''), url: url.href });
    } catch {}
  });
  return cards;
}
function decodeTarget(raw) {
  try {
    const u = new URL(raw);
    const encoded = u.searchParams.get('url');
    if (encoded) {
      const decoded = Buffer.from(encoded, 'base64').toString('utf8');
      if (/^https?:\/\//i.test(decoded)) return decoded;
    }
  } catch {}
  return raw;
}
function createProvider(key) {
  if (!sites[key]) throw Error('Unknown site');
  const [name] = sites[key];
  return { async getStreamsForTitle({ type, title, altTitles = [], year, season, episode }) {
    if (!title || (type === 'series' && (!season || !episode))) return [];
    const origin = await originFor(key);
    const search = await get(origin + '/search/' + encodeURIComponent(title) + '/page/1/');
    if (!search) return [];
    const matches = searchCards(search.text, origin).filter(c => titleMatches(c.title, [title, ...altTitles], year))
      .filter(c => type === 'series' ? /series|season|\bs\d+\b/i.test(c.title + ' ' + c.url) : !/web.series|tv.series|season.\d/i.test(c.title + ' ' + c.url));
    const results = await mapLimit(matches.slice(0, 2), 2, async c => {
      const detail = await get(c.url);
      if (!detail) return [];
      let pages = [detail];
      if (type === 'series') {
        const links = episodeLinks(detail.text, season, episode);
        pages = [];
        for (const link of links.slice(0, 3)) {
          try {
            const u = new URL(link.href, detail.url);
            if (u.origin === origin) {
              const page = await get(u.href, detail.url);
              if (page) pages.push(page);
            }
          } catch {}
        }
      }
      const groups = await mapLimit(pages, 3, async page => {
        const $ = cheerio.load(page.text), targets = new Set();
        const links = $('a.dl, a.maxbutton-download-links, a.maxbutton-1, a.maxbutton-5, a.maxbutton-episode-links, iframe[src], video source[src]');
        links.each((_, el) => {
          try { targets.add(decodeTarget(new URL($(el).attr('href') || $(el).attr('src'), page.url).href)); } catch {}
        });
        const streams = await mapLimit([...targets].slice(0, 12), 4, async target => {
          let url = target;
          if (key === 'bollyflix' && !/fastdlserver/i.test(url)) {
            const id = new URL(url).searchParams.get('id');
            if (id && /^[a-z0-9_-]+$/i.test(id)) {
              const response = await get('https://web.sidexfee.com/?id=' + encodeURIComponent(id), page.url);
              const encoded = response?.text.match(/"link":"([^"]+)"/)?.[1];
              if (encoded) url = Buffer.from(encoded.replace(/\\\//g, '/'), 'base64').toString('utf8');
            }
          } else if (key !== 'bollyflix' && new URL(url).origin === origin && !mediaUrl(url)) {
            const intermediate = await get(url, page.url);
            if (intermediate) {
              const doc = cheerio.load(intermediate.text);
              const next = doc('a.maxbutton-1, a.maxbutton-5').first().attr('href');
              if (next) url = new URL(next, intermediate.url).href;
            }
          }
          return resolveMirror(url, page.url, name);
        });
        return streams.flat();
      });
      return groups.flat();
    });
    return results.flat();
  } };
}
module.exports = { createProvider, sites, searchCards, decodeTarget };
