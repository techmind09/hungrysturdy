const cheerio = require('cheerio');
const { titleMatches } = require('../../matching');
const { episodeLinks, get } = require('./desi-wp');
const { resolveMirror } = require('../../mirrors');
const { mapLimit } = require('../../concurrency');
const BASE = 'https://katdrama.org';
async function getStreamsForTitle({ type, title, altTitles = [], year, season = 1, episode = 1 }) {
  if (type !== 'series' || !title) return [];
  const search = await get(BASE + '/?s=' + encodeURIComponent(title));
  if (!search) return [];
  const $ = cheerio.load(search.text), pages = new Set();
  $('article.latest-card, article.post, article').each((_, el) => {
    const a = $(el).find('h3.latest-title a, h2 a, h3 a').first();
    if (!a.attr('href')) return;
    const clean = a.text().replace(/\[[^\]]*\]/g, '').replace(/\s*[-–]\s*All Episodes.*$/i, '')
      .replace(/\s+Hindi Dubbed.*$/i, '').replace(/\s*\(Season\s*\d+\).*$/i, '').trim();
    if (titleMatches(clean, [title, ...altTitles], year)) pages.add(new URL(a.attr('href'), search.url).href);
  });
  const results = await mapLimit([...pages].slice(0, 3), 3, async url => {
    const detail = await get(url);
    if (!detail) return [];
    const d = cheerio.load(detail.text), archives = new Set();
    d('a[href*="/archives/"]').each((_, el) => {
      const a = d(el);
      if (/single episode|episode links|watch/i.test(a.text()) && !/zip|batch/i.test(a.text()))
        archives.add(new URL(a.attr('href'), detail.url).href);
    });
    const groups = await mapLimit([...archives].slice(0, 4), 4, async archive => {
      const page = await get(archive, { headers: { Referer: detail.url } });
      if (!page) return [];
      const links = episodeLinks(page.text, season, episode).filter(x => /hubcloud|gdflix|gofile|pixeldrain|vikingfile|buzzheavier|send\.now|\.(?:mp4|m3u8|mkv)(?:[?#]|$)/i.test(x.href));
      return (await mapLimit(links, 4, x => resolveMirror(new URL(x.href, page.url).href, page.url, 'KatDrama'))).flat();
    });
    return groups.flat();
  });
  return results.flat();
}
module.exports = { getStreamsForTitle };
