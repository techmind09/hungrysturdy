const cheerio = require('cheerio');

const MAIN_URL = 'https://kmmovies.casa';
const UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';

const ASSET_EXT = /\.(webp|jpg|jpeg|png|gif|svg|ico|css|js|woff2?)(\?|$)/i;
const DIRECT_PATH_EXT = /\.(mkv|mp4|m3u8|webm)$/i;
const MEDIA_URL_RE = /https?:\/\/[^\s"'<>\\?]+\.(?:mkv|mp4|m3u8|webm)(?:\?[^\s"'<>\\]*)?/gi;
const JW_FILE_RE = /["']?(?:file|src)["']?\s*[:=]\s*["'](https?:\/\/[^"'\s<>\\]+)["']/gi;
const SENDNOW_DIRECT_RE =
  /https?:\/\/[^\s"'<>\\?]*send\.now[^\s"'<>\\?]*\.(?:mkv|mp4|webm)(?:\?[^\s"'<>\\]*)?|https?:\/\/[a-z0-9-]+\.send\.now\/[^\s"'<>\\]+/gi;

async function fetchWithTimeout(url, options = {}, timeoutMs = 11000) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, { ...options, signal: controller.signal });
  } finally {
    clearTimeout(timer);
  }
}

function headers(referer = MAIN_URL, extra = {}) {
  const h = { 'User-Agent': UA, ...extra };
  if (referer) h.Referer = referer;
  return h;
}

function fixRelative(baseUrl, path) {
  try {
    return new URL(path, baseUrl).toString();
  } catch {
    return path;
  }
}

function collectCookies(res, jar) {
  let list = [];
  if (typeof res.headers.getSetCookie === 'function') {
    list = res.headers.getSetCookie();
  } else {
    const raw = res.headers.get('set-cookie');
    if (raw) list = raw.split(/,(?=\s*[^;,\s]+=)/);
  }
  for (const c of list) {
    const pair = c.split(';')[0].trim();
    const eq = pair.indexOf('=');
    if (eq > 0) jar.set(pair.slice(0, eq), pair);
  }
}

function cookieHeader(jar) {
  return [...jar.values()].join('; ');
}

function isBlockedUrl(url) {
  const low = String(url || '').toLowerCase();
  return (
    low.includes('kmphotos.') ||
    low.includes('transfer.it') ||
    low.includes('download99.php') ||
    ASSET_EXT.test(low)
  );
}

function isDirectMedia(url) {
  if (!url || isBlockedUrl(url)) return false;
  const path = url.split('?')[0].split('#')[0];
  if (/\.php$|\.html$/i.test(path)) return false;
  return DIRECT_PATH_EXT.test(path);
}

function isStreamContentType(ct) {
  const low = String(ct || '').toLowerCase();
  return (
    low.startsWith('video/') ||
    low.includes('octet-stream') ||
    low.includes('mpegurl') ||
    low.includes('matroska')
  );
}

function parseQuality(text) {
  const s = String(text || '');
  if (/2160p|4k/i.test(s)) return 2160;
  if (/1080p/i.test(s)) return 1080;
  if (/720p/i.test(s)) return 720;
  if (/480p/i.test(s)) return 480;
  return 0;
}

function findMediaUrlsInHtml(html, baseUrl) {
  const unescaped = String(html || '').replace(/\\\//g, '/');
  const results = new Set();

  for (const m of unescaped.matchAll(MEDIA_URL_RE)) {
    const u = fixRelative(baseUrl, m[0].trim());
    if (isDirectMedia(u)) results.add(u);
  }
  for (const m of unescaped.matchAll(JW_FILE_RE)) {
    const u = fixRelative(baseUrl, m[1].trim());
    if (isDirectMedia(u) || (!isBlockedUrl(u) && u.toLowerCase().includes('r2.dev'))) {
      results.add(u);
    }
  }
  for (const m of unescaped.matchAll(SENDNOW_DIRECT_RE)) {
    const u = fixRelative(baseUrl, m[0].trim());
    if (!isBlockedUrl(u) && !u.endsWith('/')) results.add(u);
  }
  return [...results];
}

function isKnownHost(url) {
  const low = String(url || '').toLowerCase();
  return (
    low.includes('send.now') ||
    low.includes('vikingfile.com') ||
    low.includes('gofile.io') ||
    low.includes('buzzheavier.com') ||
    low.includes('bzzhr.co') ||
    low.includes('pixeldrain.')
  );
}

function pushStream(out, seen, label, finalUrl, referer, quality, reqHeaders = {}) {
  if (!finalUrl || !finalUrl.startsWith('http') || isBlockedUrl(finalUrl) || seen.has(finalUrl)) {
    return;
  }
  seen.add(finalUrl);
  const q = parseQuality(finalUrl) || quality || 1080;
  const qLabel = q > 0 ? `${q}p` : 'HD';
  const isM3u8 = finalUrl.split('?')[0].toLowerCase().endsWith('.m3u8');
  const finalHeaders = { ...reqHeaders };
  if (referer && !finalHeaders.Referer) finalHeaders.Referer = referer;

  const streamObj = {
    name: `KMMovies\n${qLabel}`,
    title: `${label} (${qLabel})`,
    url: finalUrl,
  };
  if (Object.keys(finalHeaders).length > 0) {
    streamObj.behaviorHints = {
      notWebReady: isM3u8,
      proxyHeaders: { request: finalHeaders },
    };
  }
  out.push(streamObj);
}

async function extractSendNow(url, referer, quality, out, seen) {
  try {
    const res = await fetchWithTimeout(url, { headers: headers(referer) }, 10000);
    if (!res.ok) return;
    const html = await res.text();
    const $ = cheerio.load(html);
    const q = parseQuality(`${$('title').text()} ${html}`) || quality;
    const mediaUrls = new Set(findMediaUrlsInHtml(html, url));
    const slug = url.split('/').pop();

    $('video source[src], video[src], a[href]').each((_, el) => {
      const attr = el.tagName === 'a' ? 'href' : 'src';
      const cand = ($(el).attr(attr) || '').trim();
      if (!cand) return;
      const fixed = fixRelative(url, cand);
      if (isDirectMedia(fixed) || fixed.toLowerCase().includes('send.now/')) {
        if (!fixed.endsWith(`/${slug}`)) mediaUrls.add(fixed);
      }
    });
    $('input[name][value]').each((_, el) => {
      const v = ($(el).attr('value') || '').trim();
      if (v.startsWith('http') && isDirectMedia(v)) mediaUrls.add(v);
    });

    for (const link of mediaUrls) {
      pushStream(out, seen, 'KMMovies • SendNow', link, url, q);
    }
  } catch {
    // ignore
  }
}

async function extractGofile(url, quality, suffix, out, seen) {
  const m = /gofile\.io\/d\/([A-Za-z0-9]+)/i.exec(url);
  if (!m) return;
  try {
    const accRes = await fetchWithTimeout('https://api.gofile.io/accounts', { method: 'POST' }, 8000);
    const accJson = await accRes.json();
    const token = accJson && accJson.data && accJson.data.token;
    if (!token) return;

    const cRes = await fetchWithTimeout(
      `https://api.gofile.io/contents/${m[1]}?wt=4fd6sg89d7s6`,
      {
        headers: {
          Authorization: `Bearer ${token}`,
          Origin: 'https://gofile.io',
          Referer: 'https://gofile.io/',
        },
      },
      10000
    );
    const cJson = await cRes.json();
    const children = cJson && cJson.data && cJson.data.children;
    if (!children) return;

    for (const item of Object.values(children)) {
      if (!item || typeof item.link !== 'string' || !item.link.startsWith('http')) continue;
      if (/\.(zip|rar|7z)$/i.test(item.name || '')) continue;
      const q = parseQuality(item.name) || quality;
      pushStream(out, seen, `KMMovies • GoFile${suffix}`, item.link, 'https://gofile.io/', q, {
        Cookie: `accountToken=${token}`,
      });
    }
  } catch {
    // ignore
  }
}

async function extractVikingFile(url, referer, quality, out, seen) {
  try {
    const res = await fetchWithTimeout(url, { headers: headers(referer) }, 9000);
    if (!res.ok) return;
    const $ = cheerio.load(await res.text());
    const q = parseQuality($('h2#filename').text()) || quality;
    const direct = $('a#download-link[href]').attr('href') || $('video[src]').attr('src');
    if (direct) {
      pushStream(out, seen, 'KMMovies • VikingFile', fixRelative(url, direct), url, q);
    }
  } catch {
    // ignore
  }
}

async function extractBuzzheavier(url, referer, quality, out, seen) {
  try {
    const res = await fetchWithTimeout(url, { headers: headers(referer) }, 9000);
    if (!res.ok) return;
    const $ = cheerio.load(await res.text());
    const hxPath = $('a.download-btn[hx-get]').attr('hx-get');
    if (!hxPath) return;
    const hxUrl = fixRelative(url, hxPath);

    const hxRes = await fetchWithTimeout(
      hxUrl,
      {
        headers: {
          'User-Agent': UA,
          'HX-Request': 'true',
          'HX-Current-URL': url,
          Referer: url,
        },
        redirect: 'manual',
      },
      9000
    );
    const finalUrl = hxRes.headers.get('hx-redirect') || hxRes.headers.get('location');
    if (finalUrl) {
      pushStream(
        out,
        seen,
        'KMMovies • Buzzheavier',
        fixRelative(url, finalUrl),
        url,
        parseQuality($('title').text()) || quality
      );
    }
  } catch {
    // ignore
  }
}

async function dispatchHost(targetUrl, referer, quality, suffix, out, seen) {
  if (!targetUrl || isBlockedUrl(targetUrl)) return;
  const low = targetUrl.toLowerCase();
  if (low.includes('send.now')) return extractSendNow(targetUrl, referer, quality, out, seen);
  if (low.includes('gofile.io')) return extractGofile(targetUrl, quality, suffix, out, seen);
  if (low.includes('vikingfile.com')) return extractVikingFile(targetUrl, referer, quality, out, seen);
  if (low.includes('buzzheavier.com') || low.includes('bzzhr.co')) {
    return extractBuzzheavier(targetUrl, referer, quality, out, seen);
  }
  if (low.includes('pixeldrain.')) {
    const id = targetUrl.split('?')[0].split('#')[0].split('/').pop();
    if (id) {
      const origin = new URL(targetUrl).origin;
      pushStream(out, seen, `KMMovies • PixelDrain${suffix}`, `${origin}/api/file/${id}`, referer, quality);
    }
    return;
  }
  if (isDirectMedia(targetUrl) || low.includes('r2.dev')) {
    pushStream(out, seen, `KMMovies • Direct${suffix}`, targetUrl, referer, quality);
  }
}

function extractMediaFromPage($, html, pageUrl, fallbackQuality, label, out, seen) {
  const found = new Set(findMediaUrlsInHtml(html, pageUrl));
  $('video source[src], video[src]').each((_, el) => {
    const src = ($(el).attr('src') || '').trim();
    if (src) {
      const fixed = fixRelative(pageUrl, src);
      if (!isBlockedUrl(fixed)) found.add(fixed);
    }
  });
  if (!found.size) return false;
  for (const mediaUrl of found) {
    const tag = mediaUrl.toLowerCase().includes('r2.dev')
      ? `KMMovies • R2 ${label.replace(/^WatchOnline/, '').trim()}`.trim()
      : `KMMovies • ${label}`;
    pushStream(out, seen, tag, mediaUrl, pageUrl, parseQuality(mediaUrl) || fallbackQuality);
  }
  return true;
}

async function resolveSkydrop(startUrl, referer, quality, label, jar, out, seen) {
  let currentUrl = startUrl;
  let currentReferer = referer;
  const cookies = new Map(jar);
  let lastCt = '';
  let lastHtml = null;

  for (let hop = 0; hop < 5; hop++) {
    if (isBlockedUrl(currentUrl)) return;
    if (isKnownHost(currentUrl)) {
      await dispatchHost(currentUrl, currentReferer, quality, '', out, seen);
      return;
    }
    try {
      const extra = { Range: 'bytes=0-0' };
      const ck = cookieHeader(cookies);
      if (ck) extra.Cookie = ck;
      const res = await fetchWithTimeout(
        currentUrl,
        { headers: headers(currentReferer, extra), redirect: 'manual' },
        9000
      );
      collectCookies(res, cookies);
      lastCt = res.headers.get('content-type') || '';
      const loc = res.headers.get('location');
      if (res.status >= 300 && res.status < 400 && loc) {
        currentReferer = currentUrl;
        currentUrl = fixRelative(currentUrl, loc);
      } else {
        if (lastCt.toLowerCase().includes('text/html')) {
          lastHtml = await res.text();
        }
        break;
      }
    } catch {
      return;
    }
  }

  if (isBlockedUrl(currentUrl)) return;
  if (lastHtml) {
    extractMediaFromPage(cheerio.load(lastHtml), lastHtml, currentUrl, quality, label, out, seen);
    return;
  }
  if (
    isStreamContentType(lastCt) ||
    isDirectMedia(currentUrl) ||
    currentUrl.toLowerCase().includes('r2.dev')
  ) {
    const ck = cookieHeader(cookies);
    pushStream(
      out,
      seen,
      `KMMovies • ${label}`,
      currentUrl,
      currentReferer,
      quality,
      ck ? { Cookie: ck } : {}
    );
  }
}

async function handleKMCloudHop(hopUrl, referer, fallbackQuality, suffix, jar, out, seen, depth = 0) {
  if (depth > 4) return;
  try {
    const extra = { Range: 'bytes=0-0' };
    const ck = cookieHeader(jar);
    if (ck) extra.Cookie = ck;
    const res = await fetchWithTimeout(
      hopUrl,
      { headers: headers(referer, extra), redirect: 'manual' },
      9000
    );
    const merged = new Map(jar);
    collectCookies(res, merged);

    const loc = res.headers.get('location');
    if (res.status >= 300 && res.status < 400 && loc) {
      const next = fixRelative(hopUrl, loc);
      if (isBlockedUrl(next)) return;
      if (isKnownHost(next)) return dispatchHost(next, hopUrl, fallbackQuality, suffix, out, seen);
      if (/kmcloud|skydrop/i.test(next)) {
        return handleKMCloudHop(next, hopUrl, fallbackQuality, suffix, merged, out, seen, depth + 1);
      }
      if (isDirectMedia(next) || next.toLowerCase().includes('r2.dev')) {
        const label = hopUrl.toLowerCase().includes('watch_online')
          ? `KMMovies • WatchOnline${suffix}`
          : `KMMovies • SkyDrop${suffix}`;
        pushStream(out, seen, label, next, hopUrl, fallbackQuality);
        return;
      }
      return resolveSkydrop(next, hopUrl, fallbackQuality, `SkyDrop${suffix}`, merged, out, seen);
    }

    const ct = res.headers.get('content-type') || '';
    if (isStreamContentType(ct) && !isBlockedUrl(hopUrl)) {
      const mck = cookieHeader(merged);
      pushStream(
        out,
        seen,
        `KMMovies • SkyDrop${suffix}`,
        hopUrl,
        referer,
        fallbackQuality,
        mck ? { Cookie: mck } : {}
      );
      return;
    }

    const html = await res.text();
    const $ = cheerio.load(html);
    const q = parseQuality($('h1.download-title').text()) || fallbackQuality;
    if (extractMediaFromPage($, html, hopUrl, q, `WatchOnline${suffix}`, out, seen)) return;

    const startBtn = $('a#start-download[href]').attr('href');
    if (startBtn) {
      return resolveSkydrop(fixRelative(hopUrl, startBtn), hopUrl, q, `SkyDrop${suffix}`, merged, out, seen);
    }

    const iframeSrc = ($('iframe[src]').attr('src') || '').trim();
    if (iframeSrc) {
      const fixedIframe = fixRelative(hopUrl, iframeSrc);
      if (isKnownHost(fixedIframe)) {
        return dispatchHost(fixedIframe, hopUrl, q, suffix, out, seen);
      }
    }

    const embedded = /https?:\/\/(?:www\.)?(?:send\.now\/[A-Za-z0-9]+|gofile\.io\/d\/[A-Za-z0-9]+|vikingfile\.com\/f\/[A-Za-z0-9]+|buzzheavier\.com\/[A-Za-z0-9]+|bzzhr\.co\/[A-Za-z0-9]+)/.exec(
      html
    );
    if (embedded) {
      await dispatchHost(embedded[0], hopUrl, q, suffix, out, seen);
    }
  } catch {
    // ignore
  }
}

async function extractKMCloud(url, referer, tagLabel, out, seen) {
  try {
    const res = await fetchWithTimeout(url, { headers: headers(referer) }, 10000);
    if (!res.ok) return;
    const finalPageUrl = res.url || url;
    const html = await res.text();
    const $ = cheerio.load(html);
    const jar = new Map();
    collectCookies(res, jar);

    const baseHost = new URL(finalPageUrl).origin;
    const quality = parseQuality(`${$('h1.download-title').text()} ${tagLabel}`);
    const suffix = tagLabel ? ` [${tagLabel}]` : '';

    const startHref = $('a#start-download[href]').attr('href');
    if (startHref) {
      await resolveSkydrop(
        fixRelative(finalPageUrl, startHref),
        finalPageUrl,
        quality,
        `SkyDrop${suffix}`,
        jar,
        out,
        seen
      );
    }

    extractMediaFromPage($, html, finalPageUrl, quality, `WatchOnline${suffix}`, out, seen);

    const candidates = new Set();
    $('a[href]').each((_, el) => {
      const h = ($(el).attr('href') || '').trim();
      if (h && !h.startsWith('#')) candidates.add(fixRelative(finalPageUrl, h));
    });
    $('iframe[src]').each((_, el) => {
      const s = ($(el).attr('src') || '').trim();
      if (s) candidates.add(fixRelative(finalPageUrl, s));
    });

    const filtered = [...candidates].filter(
      (h) =>
        h !== finalPageUrl &&
        !h.includes('t.me') &&
        !isBlockedUrl(h) &&
        /\/go\/|\/d\/|skydrop|kmcloud|send\.now|vikingfile\.com|gofile\.io|buzzheavier\.com|bzzhr\.co|pixeldrain\./i.test(
          h
        )
    );

    const idMatch = /\/s\/([A-Za-z0-9_-]+)/.exec(finalPageUrl);
    if (idMatch) {
      const watchUrl = `${baseHost}/d/${idMatch[1]}/watch_online`;
      const directGo = `${baseHost}/go/${idMatch[1]}/mydirect`;
      if (!filtered.includes(watchUrl)) filtered.unshift(watchUrl);
      if (!filtered.includes(directGo)) filtered.push(directGo);
    }

    await Promise.all(
      filtered.slice(0, 6).map((link) => {
        if (/kmcloud|skydrop/i.test(link) && /\/go\/|\/d\/|download\.php/i.test(link)) {
          return handleKMCloudHop(link, finalPageUrl, quality, suffix, jar, out, seen);
        }
        return dispatchHost(link, finalPageUrl, quality, suffix, out, seen);
      })
    );
  } catch {
    // ignore
  }
}

async function extractMagicLinks(url, referer, tagLabel, out, seen) {
  try {
    const res = await fetchWithTimeout(url, { headers: headers(referer) }, 10000);
    if (!res.ok) return;
    const html = await res.text();
    const $ = cheerio.load(html);
    const quality = parseQuality(`${tagLabel} ${$('title').text()}`);
    const suffix = tagLabel ? ` [${tagLabel}]` : '';

    const targets = new Set();
    $('a[href]').each((_, el) => {
      const raw = ($(el).attr('href') || '').trim();
      if (!raw || raw.startsWith('#')) return;
      const href = fixRelative(url, raw);
      if (
        href !== url &&
        !href.includes('t.me') &&
        !isBlockedUrl(href) &&
        (/kmcloud|skydrop|send\.now|vikingfile\.com|gofile\.io|buzzheavier\.com|bzzhr\.co|pixeldrain\./i.test(
          href
        ) ||
          isDirectMedia(href))
      ) {
        targets.add(href);
      }
    });

    await Promise.all(
      [...targets].slice(0, 5).map((t) =>
        /kmcloud|skydrop/i.test(t)
          ? extractKMCloud(t, url, tagLabel, out, seen)
          : dispatchHost(t, url, quality, suffix, out, seen)
      )
    );
  } catch {
    // ignore
  }
}

function normalize(str) {
  return String(str || '')
    .toLowerCase()
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

async function getStreamsForTitle({ type, title, year, season = null, episode = null }) {
  if (!title) return [];

  let searchHtml = '';
  try {
    const res = await fetchWithTimeout(
      `${MAIN_URL}/?s=${encodeURIComponent(title)}`,
      { headers: headers(MAIN_URL) },
      10000
    );
    if (!res.ok) return [];
    searchHtml = await res.text();
  } catch {
    return [];
  }

  const $s = cheerio.load(searchHtml);
  const candidates = [];
  $s('article.movie-card').each((_, el) => {
    const card = $s(el);
    const href = card.find('a[href]').first().attr('href');
    const cardTitle =
      card.find('h3.movie-title').first().text().trim() || (card.attr('aria-label') || '').trim();
    if (!href || !cardTitle) return;
    const typeText = card.find('div.meta-row span').first().text().trim();
    const isSeries =
      /^series$/i.test(typeText) ||
      card.find('div.badge-episodes').length > 0 ||
      /\bS\d{1,2}\b/i.test(cardTitle);
    candidates.push({ title: cardTitle, url: fixRelative(MAIN_URL, href), isSeries });
  });

  if (!candidates.length) return [];

  const { titleMatches } = require("../../matching");
  const eligible = candidates.filter(c => c.isSeries === (type === "series") && titleMatches(c.title, title, year));
  if (!eligible.length) return [];
  const normTarget = normalize(title);
  const scored = eligible
    .map((c) => {
      let score = 0;
      const cleanCand = normalize(c.title.replace(/\(\d{4}\).*$/, ''));
      if (cleanCand === normTarget) score += 100;
      else if (cleanCand.includes(normTarget) || normTarget.includes(cleanCand)) score += 60;
      if (year && c.title.includes(String(year))) score += 30;
      if ((type === 'series') === c.isSeries) score += 20;
      return { c, score };
    })
    .sort((a, b) => b.score - a.score);

  const matched = scored[0] && scored[0].score >= 55 ? scored[0].c : null;
  if (!matched) return [];

  let detailHtml = '';
  try {
    const res = await fetchWithTimeout(matched.url, { headers: headers(MAIN_URL) }, 10000);
    if (!res.ok) return [];
    detailHtml = await res.text();
  } catch {
    return [];
  }

  const $ = cheerio.load(detailHtml);
  const linkEntries = [];

  if (type === 'series') {
    const targetSeason = Number(season || 1);
    const targetEpisode = Number(episode || 1);
    const blocks = $('div.downloads-section div.season-block').toArray();

    let chosenBlock = null;
    for (let i = 0; i < blocks.length; i++) {
      const titleText = $(blocks[i]).find('span.season-block-title').first().text();
      const sm = /Season\s*(\d+)/i.exec(titleText);
      const sNum = sm ? parseInt(sm[1], 10) : blocks.length - i;
      if (sNum === targetSeason) {
        chosenBlock = $(blocks[i]);
        break;
      }
    }
    if (!chosenBlock) return [];

    if (chosenBlock) {
      const epTabLinks = [];
      chosenBlock.find('div.type-content[data-type^="episodes-"] a.dl-btn[href]').each((_, el) => {
        const btn = $(el);
        const href = (btn.attr('href') || '').trim();
        if (!href || href.startsWith('#')) return;
        const resTxt = btn.find('span.dl-res').text().trim();
        const sizeTxt = btn.find('span.dl-size').text().trim();
        epTabLinks.push({
          url: fixRelative(matched.url, href),
          label: [resTxt, sizeTxt].filter(Boolean).join(' • '),
        });
      });

      await require('../../concurrency').mapLimit(
        epTabLinks, 6, async ({ url: epPageUrl, label }) => {
          try {
            const r = await fetchWithTimeout(epPageUrl, { headers: headers(matched.url) }, 9000);
            if (!r.ok) return;
            const $ep = cheerio.load(await r.text());
            const rows = $ep('div.ep-row');
            if (rows.length) {
              rows.each((idx, rowEl) => {
                const row = $ep(rowEl);
                const epName = row.find('span.ep-name').text().trim();
                const em = /(\d+)/.exec(epName);
                const epNum = em ? parseInt(em[1], 10) : idx + 1;
                if (epNum !== targetEpisode) return;
                row.find('a.dl-btn[href], a[href]').each((__, aEl) => {
                  const h = ($ep(aEl).attr('href') || '').trim();
                  if (h.startsWith('http') && !h.includes('t.me')) {
                    linkEntries.push({ url: h, label });
                  }
                });
              });
            }
          } catch {
            // ignore
          }
        }
      );
    }
  } else {
    $('div.downloads-section div.download-category').each((_, catEl) => {
      const cat = $(catEl);
      const catTitle = cat.find('span.category-title').first().text().trim();
      cat.find('div.download-buttons a.dl-btn[href]').each((__, btnEl) => {
        const btn = $(btnEl);
        const href = (btn.attr('href') || '').trim();
        if (!href || href.startsWith('#')) return;
        const resTxt = btn.find('span.dl-res').text().trim();
        const qTxt = btn.find('span.dl-quality').text().trim();
        const sizeTxt = btn.find('span.dl-size').text().trim();
        const label = [catTitle, qTxt || resTxt, sizeTxt].filter(Boolean).join(' • ');
        linkEntries.push({ url: fixRelative(matched.url, href), label });
      });
    });

    if (!linkEntries.length) {
      $('div.downloads-section a[href], a.dl-btn[href]').each((_, aEl) => {
        const a = $(aEl);
        const href = (a.attr('href') || '').trim();
        if (href && !href.startsWith('#') && !href.includes('t.me')) {
          linkEntries.push({ url: fixRelative(matched.url, href), label: a.text().trim() || 'HD' });
        }
      });
    }
  }

  const dedupEntries = [...new Map(linkEntries.map((e) => [e.url, e])).values()];
  if (!dedupEntries.length) return [];

  const out = [];
  const seen = new Set();

  await require('../../concurrency').mapLimit(
    dedupEntries, 6, ({ url, label }) => {
      const low = url.toLowerCase();
      if (low.includes('kmcloud') || low.includes('skydrop')) {
        return extractKMCloud(url, matched.url, label, out, seen);
      }
      if (low.includes('magiclinks')) {
        return extractMagicLinks(url, matched.url, label, out, seen);
      }
      return dispatchHost(url, matched.url, parseQuality(label), label ? ` [${label}]` : '', out, seen);
    }
  );

  return out;
}

module.exports = {
  name: 'KMMovies',
  getStreamsForTitle,
  dispatchHost,
};
