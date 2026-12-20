const cheerio = require('cheerio');
const { getSearchVariants, scoreCandidate } = require('./matcher');
const { resolveMirror, mediaUrl } = require('../../mirrors');
const { firstSuccessful } = require('../../concurrency');

const FIREBASE_URL = 'https://cloudstreampluginhelper-default-rtdb.firebaseio.com/.json';
const MIRROR_DOMAINS = [
  'https://prmovies.style',
  'https://prmovies.com.cv',
  'https://prmovies.press',
  'https://prmovies.mba',
  'https://prmovies.com.cv',
  'https://prmovies.kids',
  'https://prmovies.coupons',
  'https://prmovies.com',
];

const UA =
  'Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.6367.82 Mobile Safari/537.36';

let activeDomain = 'https://prmovies.com.cv';
let fbCheckedAt = 0;

async function fetchWithTimeout(url, options = {}, timeoutMs = 8000) {
  return fetch(url, { ...options, signal: AbortSignal.timeout(timeoutMs) });
}

async function refreshFirebaseMirror() {
  if (Date.now() - fbCheckedAt < 5 * 60 * 1000) return;
  fbCheckedAt = Date.now();
  try {
    const res = await fetchWithTimeout(FIREBASE_URL, {}, 4000);
    if (!res.ok) return;
    const data = await res.json();
    const raw = data && (data.prmovies || data.prmovies_url);
    if (typeof raw === 'string' && raw.startsWith('http')) {
      activeDomain = raw.trim().replace(/^['"]|['"]$/g, '').replace(/\/+$/, '');
    }
  } catch {
    // keep default
  }
}

function browserHeaders(referer = null) {
  const h = {
    'User-Agent': UA,
    Accept: 'text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8',
    'Accept-Language': 'en-US,en;q=0.9',
    Cookie: 'domain-alert=1',
  };
  if (referer) h.Referer = referer;
  return h;
}

function isCfOrInvalid(status, body, requirePrmoviesHtml = false) {
  if (status === 403 || status === 503) return true;
  const low = String(body || '').toLowerCase();
  if (
    low.includes('just a moment') ||
    (low.includes('cdn-cgi/challenge-platform') &&
      (low.includes('cf-chl-') || low.includes('verify you are human'))) ||
    low.includes('attention required')
  ) {
    return true;
  }
  if (requirePrmoviesHtml && !low.includes('ml-item') && !low.includes('movies-list')) {
    return true;
  }
  return false;
}

async function fetchSingle(url, referer = null, requirePrmoviesHtml = false, trace = null, timeoutMs = 7000) {
  try {
    const res = await fetchWithTimeout(url, { headers: browserHeaders(referer), redirect: 'follow' }, timeoutMs);
    const text = await res.text();
    if (trace) trace.lastAttempt = `${new URL(url).host}:${res.status}`;
    if (res.ok && !isCfOrInvalid(res.status, text, requirePrmoviesHtml)) return text;
  } catch (e) {
    if (trace) trace.lastAttempt = `${url.slice(0, 35)}:${e.name}`;
  }
  return null;
}

async function getPageWithMirrors(pathOrUrl, referer = null, requirePrmoviesHtml = false, trace = null) {
  await refreshFirebaseMirror();
  const matched = MIRROR_DOMAINS.find((d) => pathOrUrl.toLowerCase().startsWith(d.toLowerCase()));
  if (!matched && pathOrUrl.startsWith('http')) {
    return fetchSingle(pathOrUrl, referer, requirePrmoviesHtml, trace);
  }

  const suffix = matched ? pathOrUrl.slice(matched.length) : pathOrUrl;
  const candidates = [...new Set([activeDomain, ...MIRROR_DOMAINS])];

  const result = await firstSuccessful(candidates, 3, async domain => {
    const html = await fetchSingle(`${domain}${suffix}`, referer, requirePrmoviesHtml, trace, 4500);
    return html ? { domain, html } : null;
  });
  if (!result) return null;
  activeDomain = result.domain;
  if (trace) trace.workingDomain = result.domain;
  return result.html;
}

function fixUrl(href, base = activeDomain) {
  if (!href) return '';
  if (href.startsWith('http')) return href;
  if (href.startsWith('//')) return `https:${href}`;
  try {
    return new URL(href, base).toString();
  } catch {
    return href;
  }
}

async function resolveSpeedostream(embedUrl, label, out, seen) {
  const clean = fixUrl(embedUrl);
  if (!clean.startsWith('http')) return false;
  let host = 'speedostream1.com';
  try {
    host = new URL(clean).host || host;
  } catch {
    // keep default
  }
  const referer = `https://${host}/`;
  const text = await fetchSingle(clean, referer);
  if (!text || /embeds disabled/i.test(text)) return false;

  const m3u8 =
    (/file\s*:\s*["']([^"']+\.m3u8[^"']*)["']/.exec(text) || [])[1] ||
    (/sources\s*:\s*\[\s*\{?\s*file\s*:\s*["']([^"']+)["']/.exec(text) || [])[1];
  if (!m3u8 || !m3u8.startsWith('http') || seen.has(m3u8)) return false;
  seen.add(m3u8);

  out.push({
    name: 'Prmovies\nHD',
    title: `${label.slice(0, 40) || 'Prmovies'} [HLS]`,
    url: m3u8,
    behaviorHints: { notWebReady: true, proxyHeaders: { request: { 'User-Agent': UA, Referer: referer } } },
  });
  return true;
}

async function resolveVidsrc(embedUrl, referer, out, seen) {
  const clean = fixUrl(embedUrl);
  if (!clean.startsWith('http')) return false;
  const html1 = await fetchSingle(clean, referer);
  if (!html1) return false;

  const $1 = cheerio.load(html1);
  const playerUrl = fixUrl(($1('iframe[src]').first().attr('src') || '').trim(), clean);
  if (!playerUrl.startsWith('http')) return false;

  const html2 = await fetchSingle(playerUrl, clean);
  if (!html2) return false;

  const m3u8 =
    (/file\s*:\s*["']([^"']+\.m3u8[^"']*)["']/.exec(html2) || [])[1] ||
    (/https:[^"' ]+\.m3u8[^"' ]*/.exec(html2) || [])[0];
  if (!m3u8 || !m3u8.startsWith('http') || seen.has(m3u8)) return false;
  seen.add(m3u8);

  out.push({
    name: 'Prmovies\nHD',
    title: 'Prmovies • VidSrc [HLS]',
    url: m3u8,
    behaviorHints: { notWebReady: true, proxyHeaders: { request: { 'User-Agent': UA, Referer: playerUrl } } },
  });
  return true;
}

async function resolveExternalMirror(url, label, out, seen, depth = 0) {
  if (depth > 2) return;
  const clean = fixUrl(url);
  if (!clean.startsWith('http')) return;
  if (depth === 0 && !mediaUrl(clean)) {
    const streams = await resolveMirror(clean, activeDomain, label);
    for (const s of streams) {
      if (!s.url || seen.has(s.url)) continue;
      seen.add(s.url);
      out.push({ ...s, name: 'Prmovies', title: String(s.title || label).replace(/KMMovies\s*•\s*/g, '') });
    }
    if (streams.length) return;
  }
  if (/\.(?:m3u8|mp4|mkv|webm)(?:$|\?)/i.test(clean)) {
    if (!seen.has(clean)) {
      seen.add(clean);
      out.push({
        name: 'Prmovies\nHD',
        title: `${label || 'Prmovies'} [Direct]`,
        url: clean,
        behaviorHints: { notWebReady: /\.m3u8/i.test(clean), proxyHeaders: { request: { 'User-Agent': UA, Referer: clean } } },
      });
    }
    return;
  }
  const html = await fetchSingle(clean, activeDomain);
  if (!html) return;
  const direct = html.match(/https?:[^"'\s<>\\]+\.(?:m3u8|mp4|mkv|webm)(?:\?[^"'\s<>\\]*)?/i);
  if (direct) return resolveExternalMirror(direct[0], label, out, seen, depth + 1);
  const $ = cheerio.load(html);
  const next = [];
  $('a[href], iframe[src]').each((_, el) => {
    const href = ($(el).attr('href') || $(el).attr('src') || '').trim();
    if (/vega-city\.vip|zcloud\.lat|filebee\.xyz|gdflix|filepress|vikingfile|dlinstant|reqinstant/i.test(href)) next.push(fixUrl(href, clean));
  });
  for (const href of [...new Set(next)].slice(0, 6)) await resolveExternalMirror(href, label, out, seen, depth + 1);
}

async function getStreamsForTitle({ type, title, year, season = null, episode = null }, trace = null) {
  if (!title) return [];
  const variants = getSearchVariants(title);
  const candidates = [];
  const seenUrls = new Set();

  for (const q of variants) {
    const searchPaths = [
      `https://prmovies.com.cv/search/${encodeURIComponent(q).replace(/%20/g, '-')}/`,
      `/?s=${encodeURIComponent(q).replace(/%20/g, '+')}`,
      `/search/${encodeURIComponent(q).replace(/%20/g, '-')}/`,
    ];
    for (const searchPath of searchPaths) {
      const searchHtml = searchPath.startsWith('http')
        ? await fetchSingle(searchPath, null, false, trace)
        : await getPageWithMirrors(searchPath, null, false, trace);
      if (!searchHtml) continue;
      const $s = cheerio.load(searchHtml);
      $s('.ml-item, article.post, article.latestpost, article.movie-card, .post').each((_, el) => {
        const card = $s(el);
        const a = card.find('a.ml-mask, a#featured-thumbnail, h2.entry-title a, h2 a, h3 a').first();
        const href = fixUrl(a.attr('href'));
        const cardTitle = (
          a.attr('oldtitle') || a.attr('title') || card.find('.mli-info h2, h2.entry-title, h2, h3').text() ||
          card.find('img.mli-thumb, img').attr('alt') || ''
        ).trim();
        if (!href || !cardTitle || seenUrls.has(href)) return;
        seenUrls.add(href);
        const isSeries =
          /\/series\//i.test(href) || /\bseason\s*\d|\bepisode\s*\d|\bs\d{1,2}\b/i.test(cardTitle);
        candidates.push({ title: cardTitle, url: href, isSeries });
      });
      $s('a#featured-thumbnail').each((_, el) => {
        const a = $s(el);
        const href = fixUrl(a.attr('href'));
        const cardTitle = (a.attr('title') || a.find('img').attr('alt') || '').trim();
        if (!href || !cardTitle || seenUrls.has(href)) return;
        seenUrls.add(href);
        candidates.push({ title: cardTitle, url: href, isSeries: /\/series\//i.test(href) });
      });
      if (candidates.length) break;
    }
    if (candidates.length) break;
  }

  if (trace) trace.searchHits = candidates.length;
  if (!candidates.length) return [];

  const scored = candidates
    .map((c) => ({
      c,
      score: scoreCandidate(c.title, title, {
        targetYear: year,
        targetType: type,
        candIsSeries: c.isSeries,
        targetSeason: season,
      }),
    }))
    .filter((x) => x.score >= 60)
    .sort((a, b) => b.score - a.score);

  const match = scored[0] ? scored[0].c : null;
  if (trace) trace.matched = match ? match.title : null;
  if (!match) return [];

  let pageUrl = match.url;
  let html = await getPageWithMirrors(pageUrl, null, false, trace);
  if (!html) return [];

  if (type === 'series' && /\/series\//i.test(pageUrl)) {
    const $ser = cheerio.load(html);
    const targetS = Number(season || 1);
    const targetE = Number(episode || 1);
    let epUrl = null;

    $ser('#seasons .tvseason').each((_, sEl) => {
      if (epUrl) return;
      const sm = /\bseason\s*(\d+)/i.exec($ser(sEl).find('.les-title strong').text() || 'Season 1');
      if ((sm ? parseInt(sm[1], 10) : 1) !== targetS) return;
      $ser(sEl)
        .find('.les-content a[href]')
        .each((__, aEl) => {
          if (epUrl) return;
          const em = /\bepisode\s*[-:]?\s*(\d+)/i.exec($ser(aEl).text().trim());
          if (em && parseInt(em[1], 10) === targetE) epUrl = fixUrl($ser(aEl).attr('href'));
        });
    });

    if (!epUrl) return [];
    if (epUrl) {
      pageUrl = epUrl;
      html = await getPageWithMirrors(pageUrl, match.url, false, trace);
      if (!html) return [];
    }
  }

  const $ = cheerio.load(html);
  const out = [];
  const seen = new Set();

  const tabLabels = new Map();
  $('.player_nav .idTabs li').each((_, li) => {
    const tabId = ($(li).find('a[href^="#"]').first().attr('href') || '').replace(/^#/, '');
    const lbl = $(li).find('.les-content').text().trim();
    if (tabId && lbl) tabLabels.set(tabId, lbl);
  });

  const tasks = [];
  $('#player2 iframe[src], #content-embed iframe[src], div.movieplay iframe[src]').each((_, el) => {
    const src = ($(el).attr('src') || '').trim();
    if (!src) return;
    if (/vidsrc/i.test(src)) tasks.push(resolveVidsrc(src, pageUrl, out, seen));
    else if (/speedostream/i.test(src) && src.includes('embed-')) {
      const parentTab = $(el)
        .parents()
        .toArray()
        .find((p) => (p.attribs && p.attribs.id || '').startsWith('tab'));
      const lbl = (parentTab && tabLabels.get(parentTab.attribs.id)) || 'Prmovies';
      tasks.push(resolveSpeedostream(src, lbl, out, seen));
    }
  });
  // Current PRMovies pages publish G-Direct/Zee-Cloud/FileBee anchors instead
  // of the old speedostream iframe tabs.
  $('a[href]').each((_, el) => {
    const href = ($(el).attr('href') || '').trim();
    if (/vega-city\.vip|zcloud\.lat|filebee\.xyz|gdflix|filepress|vikingfile|buzzheavier|gofile|pixeldrain|hubcloud|send\.now/i.test(href)) {
      tasks.push(resolveExternalMirror(href, $(el).text().trim() || 'Prmovies', out, seen));
    }
  });
  await Promise.all(tasks);

  if (!out.length) {
    const dlTasks = [];
    $('#list-downloads a[href*="speedostream"]').each((_, el) => {
      const href = ($(el).attr('href') || '').trim();
      if (!href || href.includes('embed-')) return;
      const lbl = $(el).find('.serv_tit').text().trim() || 'Prmovies';
      dlTasks.push(resolveSpeedostream(href, `${lbl} • Download`, out, seen));
    });
    await Promise.all(dlTasks);
  }

  return out;
}

module.exports = {
  name: 'Prmovies',
  getStreamsForTitle,
};
