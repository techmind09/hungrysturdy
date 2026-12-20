const cheerio = require('cheerio');
const { titleMatches } = require('../../matching');
const BASE = 'https://watchdrama.app';
const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36';
async function page(url) {
  try {
    const r = await fetch(url, { headers: { 'User-Agent': UA, Referer: BASE + '/' }, signal: AbortSignal.timeout(15000) });
    return r.ok ? await r.text() : '';
  } catch { return ''; }
}
function jsonString(raw) {
  try { return JSON.parse('"' + raw + '"'); } catch { return ''; }
}
function episodeStream(html, episode) {
  const normalized = html.replace(/\\"/g, '"');
  const start = normalized.indexOf('"episodes":[');
  if (start < 0) return null;
  const matches = [...normalized.slice(start).matchAll(/"number"\s*:\s*(\d+)\s*,\s*"episodeId"\s*:\s*"[^"]*"\s*,\s*"title"\s*:\s*"(?:\\.|[^"\\])*"\s*,\s*"thumbnailUrl"\s*:\s*"(?:\\.|[^"\\])*"\s*,\s*"streamUrl"\s*:\s*"((?:\\.|[^"\\])*)"/g)];
  if (!matches.length) return null;
  const offset = Number(matches[0][1]) === 0 ? 0 : 1;
  const match = matches.find(m => Number(m[1]) + (1 - offset) === Number(episode));
  const url = match && jsonString(match[2]);
  return url && /^https?:\/\//i.test(url) ? url : null;
}
async function getStreamsForTitle({ type, title, altTitles = [], year, season = 1, episode = 1 }) {
  if (type !== 'series' || Number(season) !== 1 || !title) return [];
  const html = await page(BASE + '/search?q=' + encodeURIComponent(title));
  const $ = cheerio.load(html), targets = [title, ...altTitles];
  const links = new Set();
  const directTitle = $('h1').first().text().trim();
  if (directTitle && titleMatches(directTitle, targets, year)) {
    const stream = episodeStream(html, episode);
    if (stream) return [{ name: 'WatchDrama', title: 'WatchDrama · Episode ' + episode,
      url: stream, headers: { Referer: BASE + '/', 'User-Agent': UA } }];
  }
  $('a[href^="/watch/"]').each((_, el) => {
    const a = $(el), raw = a.find('.card-title').text() || a.find('img[alt]').attr('alt') || a.attr('aria-label') || '';
    const clean = raw.replace(/\s*\((?:Dubbed|Subbed)\)\s*$/i, '').trim();
    if (titleMatches(clean, targets, year)) links.add(new URL(a.attr('href'), BASE).href);
  });
  const results = await Promise.all([...links].slice(0, 5).map(async url => {
    const stream = episodeStream(await page(url), episode);
    return stream ? { name: 'WatchDrama', title: 'WatchDrama · Episode ' + episode,
      url: stream, headers: { Referer: url, 'User-Agent': UA } } : null;
  }));
  return results.filter(Boolean);
}
module.exports = { getStreamsForTitle, episodeStream };
