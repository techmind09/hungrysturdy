const cheerio = require('cheerio');
const { titleMatches } = require('../../matching');
const { resolveMirror, mediaUrl } = require('../../mirrors');
const { mapLimit } = require('../../concurrency');
const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36';
const known = /hubcloud|gdflix|gofile|pixeldrain|vikingfile|buzzheavier|send\.now|speedostream|vidsrc|\.(?:mp4|m3u8|mpd|mkv)(?:[?#]|$)/i;
let domains = {}, expires = 0, pending;
async function get(url, options = {}) {
  try {
    const r = await fetch(url, { ...options, headers: { 'User-Agent': UA, ...(options.headers || {}) }, signal: AbortSignal.timeout(12000) });
    return r.ok ? { text: await r.text(), url: r.url } : null;
  } catch { return null; }
}
async function baseFor(key, fallback) {
  if (Date.now() > expires) {
    if (!pending) pending = get('https://raw.githubusercontent.com/Faisal0786/test/main/urls.json').then(r => {
      try { if (r) domains = JSON.parse(r.text); } catch {}
      expires = Date.now() + 300000;
    }).finally(() => { pending = null; });
    await pending;
  }
  try {
    const u = new URL(domains[key] || fallback);
    return u.protocol === 'https:' ? u.origin : fallback;
  } catch { return fallback; }
}
function cleanTitle(s) {
  return String(s || '').replace(/&amp;/g, '&').replace(/^Download\s+/i, '').trim();
}
function episodeLinks(html, season, episode) {
  const $ = cheerio.load(html), links = [];
  let currentSeason = 1, currentEpisode = null;
  $('h1,h2,h3,h4,h5,h6,a[href],button[data-url]').each((_, el) => {
    const node = $(el), text = node.text().trim();
    if (!['a','button'].includes(el.tagName)) {
      const sm = /\bseason\s*(\d+)\b/i.exec(text);
      if (sm) { currentSeason = Number(sm[1]); currentEpisode = null; }
      const em = /^(?:ep(?:isode)?|e)\s*[-.: ]*0*(\d+)\b/i.exec(text);
      if (em) currentEpisode = Number(em[1]);
      return;
    }
    const href = node.attr('href') || node.attr('data-url');
    const em = /\b(?:episode|ep)\s*[-.: ]*0*(\d+)\b/i.exec(text);
    if (href && currentSeason === Number(season || 1) && (em ? Number(em[1]) : currentEpisode) === Number(episode || 1))
      links.push({ href, label: text });
  });
  return links;
}
function makeProvider({ key, base, mode, name }) {
  async function getStreamsForTitle({ type, title, altTitles = [], year, imdbId, season = 1, episode = 1 }) {
    if (!title) return [];
    const origin = await baseFor(key, base);
    const search = mode === 'hunt'
      ? origin + '/search.html?q=' + encodeURIComponent(title)
      : origin + '/?s=' + encodeURIComponent(title);
    const searchUrl = mode === 'drive' ? origin + '/search.php?q=' + encodeURIComponent(title) + '&page=1' : search;
    const response = await get(searchUrl);
    if (!response) return [];
    let candidates = [];
    if (mode === 'drive') {
      try {
        candidates = (JSON.parse(response.text).hits || []).map(h => h.document).filter(Boolean)
          .filter(d => !imdbId || !d.imdb_id || d.imdb_id === imdbId)
          .map(d => ({ title: d.post_title, url: new URL(d.permalink, origin).href, category: (d.category || []).join(' ') }));
      } catch {}
    } else {
      const $ = cheerio.load(response.text);
      const cards = mode === 'cine' ? 'div.result-item article, article.item' : 'article.post, article';
      $(cards).each((_, el) => {
        const a = $(el).find('.entry-title a, h3.title a, .data h3 a, .details .title a, h3 a, h2 a').first();
        if (a.attr('href')) candidates.push({ title: a.text().trim(), url: new URL(a.attr('href'), response.url).href, category: $(el).text().slice(0, 180) });
      });
    }
    const targets = [title, ...altTitles];
    candidates = candidates.filter(c => {
      const series = /web.series|tv.series|\bseason\s*\d|\bs\d{1,2}\b/i.test(c.title + ' ' + c.category + ' ' + c.url);
      return series === (type === 'series') && titleMatches(cleanTitle(c.title), targets, year);
    });
    const results = await mapLimit(candidates.slice(0, 3), 3, async c => {
      let detail = await get(c.url);
      if (!detail) return [];
      let html = detail.text, pageUrl = detail.url;
      if (type === 'series') {
        const ep = episodeLinks(html, season, episode).filter(x => /episode|\bep\d/i.test(x.label));
        const epPage = ep.find(x => { try { return new URL(x.href, pageUrl).hostname === new URL(pageUrl).hostname; } catch { return false; } });
        if (epPage) {
          detail = await get(new URL(epPage.href, pageUrl).href, { headers: { Referer: pageUrl } });
          if (!detail) return [];
          html = detail.text; pageUrl = detail.url;
        } else {
          const $ = cheerio.load(html);
          html = cheerio.load('<div>' + ep.map(x => '<a href="' + x.href.replace(/"/g, '&quot;') + '">Episode</a>').join('') + '</div>')('div').html() || '';
        }
      }
      const $ = cheerio.load(html), urls = new Set();
      const add = raw => { try { const u = new URL(raw, pageUrl); if (/^https?:$/.test(u.protocol) && known.test(u.href)) urls.add(u.href); } catch {} };
      $('.download-links-div a[href], .watch-btns-div a[href], .entry-content a[href], .single-service-content a[href], iframe[src], video source[src]').each((_, el) => add($(el).attr('href') || $(el).attr('src')));
      if (mode === 'cine' && type === 'movie') {
        const options = $('li.dooplay_player_option').toArray().filter(el => $(el).attr('data-nume') !== 'trailer');
        await mapLimit(options, 4, async el => {
          const n = $(el), body = new URLSearchParams({ action: 'doo_player_ajax', post: n.attr('data-post') || '', nume: n.attr('data-nume') || '', type: n.attr('data-type') || '' });
          const r = await get(origin + '/wp-admin/admin-ajax.php', { method: 'POST', headers: { Referer: pageUrl, 'Content-Type': 'application/x-www-form-urlencoded' }, body });
          if (!r) return;
          let embed = r.text;
          try { const j = JSON.parse(embed); embed = j.embed_url || j.embed || j.url || embed; } catch {}
          const e = cheerio.load(embed); e('iframe[src],a[href]').each((_, item) => add(e(item).attr('src') || e(item).attr('href')));
          if (typeof embed === 'string' && embed.startsWith('http')) add(embed);
        });
      }
      const groups = await mapLimit([...urls], 5, u => resolveMirror(u, pageUrl, name));
      return groups.flat().map(s => ({ ...s, name, title: String(s.title || name).replace(/KMMovies\s*•\s*/g, '') }));
    });
    return results.flat();
  }
  return { name, getStreamsForTitle };
}
module.exports = { makeProvider, episodeLinks, get };
