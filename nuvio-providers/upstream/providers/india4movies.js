const cheerio = require('cheerio');
const { getSearchVariants, scoreCandidate, resolveHubCloud } = require('./matcher');
const { resolveMirror } = require('../../mirrors');

const MAIN_URL = 'https://go4.india4movies.click';
const UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';

async function fetchWithTimeout(url, options = {}, timeoutMs = 10000) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, { ...options, signal: controller.signal });
  } finally {
    clearTimeout(timer);
  }
}

function headers(referer = `${MAIN_URL}/`) {
  return { 'User-Agent': UA, Referer: referer };
}

function fixUrl(href, base = MAIN_URL) {
  try {
    return new URL(href, base).toString();
  } catch {
    return href;
  }
}

function extractQuality(text) {
  const s = String(text || '');
  if (/2160|4k/i.test(s)) return 2160;
  if (/1080/i.test(s)) return 1080;
  if (/720/i.test(s)) return 720;
  if (/480/i.test(s)) return 480;
  if (/360/i.test(s)) return 360;
  return 0;
}

function pushStream(out, seen, serverName, url, referer, quality, extraLabel = '', extraHeaders = {}) {
  if (!url || !url.startsWith('http') || seen.has(url)) return;
  seen.add(url);
  const q = quality || extractQuality(url) || 1080;
  const qLabel = q > 0 ? `${q}p` : 'HD';
  out.push({
    name: `India4Movies\n${qLabel}`,
    title: `${serverName} (${qLabel})${extraLabel ? `\n${extraLabel}` : ''}`,
    url,
    behaviorHints: referer
      ? { notWebReady: false, proxyHeaders: { request: { Referer: referer, 'User-Agent': UA, ...extraHeaders } } }
      : undefined,
  });
}

async function extractDlInstant(url, referer, out, seen, label = '') {
  try {
    const res = await fetchWithTimeout(url, { headers: headers(referer), redirect: 'follow' }, 9000);
    if (!res.ok) return;
    const html = await res.text();
    const finalUrl = res.url || url;
    const baseHost = new URL(finalUrl).origin;

    const tMatch = /"t"\s*:\s*"([^"]+)"/.exec(html);
    if (!tMatch) return;
    const apiPath = (/"api"\s*:\s*"([^"]+)"/.exec(html) || [])[1] || '/api.php';
    const apiUrl = `${baseHost}${apiPath}?a=prepare&t=${tMatch[1]}`;

    const apiRes = await fetchWithTimeout(apiUrl, { headers: headers(finalUrl) }, 9000);
    if (!apiRes.ok) return;
    const apiText = await apiRes.text();

    const urlMatch = /"url"\s*:\s*"([^"]+)"/.exec(apiText);
    if (!urlMatch) return;
    const directUrl = urlMatch[1].replace(/\\\//g, '/');
    const fileName =
      (/"name"\s*:\s*"([^"]+)"/.exec(apiText) || [])[1] ||
      (/<title>(.*?)<\/title>/i.exec(html) || [])[1] ||
      label;

    pushStream(
      out,
      seen,
      'Instant 10Gbps',
      directUrl,
      finalUrl,
      extractQuality(fileName) || extractQuality(label),
      label
    );
  } catch {
    // ignore
  }
}

async function extractWatch(watchUrl, fallbackQuality, out, seen, label = '') {
  try {
    const res = await fetchWithTimeout(watchUrl, { headers: headers(watchUrl) }, 9000);
    if (!res.ok) return;
    const html = await res.text();
    const title = (/<title>(.*?)<\/title>/i.exec(html) || [])[1] || '';
    const q = fallbackQuality || extractQuality(title) || extractQuality(label);

    const s1 = (/const\s+streamSrc1\s*=\s*"([^"]+)"/.exec(html) || [])[1];
    const s2 = (/const\s+streamSrc2\s*=\s*"([^"]+)"/.exec(html) || [])[1];
    if (s1) pushStream(out, seen, 'MultiCloud Stream 1', s1, watchUrl, q, label);
    if (s2 && s2 !== s1) pushStream(out, seen, 'MultiCloud Stream 2', s2, watchUrl, q, label);
  } catch {
    // ignore
  }
}

async function extractFull4Drive(fileUrl, label, out, seen) {
  try {
    const res = await fetchWithTimeout(fileUrl, { headers: headers(MAIN_URL), redirect: 'follow' }, 9000);
    if (!res.ok) return;
    const html = await res.text();
    const fileId = /downloadFile2\(['"]([^'"]+)['"]\)/i.exec(html);
    if (!fileId) return;
    const origin = new URL(res.url || fileUrl).origin;
    const api = await fetchWithTimeout(`${origin}/get_link.php`, {
      method: 'POST',
      headers: { ...headers(res.url || fileUrl), 'Content-Type': 'application/json', Accept: 'application/json' },
      body: JSON.stringify({ file_id: fileId[1] }),
    }, 9000);
    if (!api.ok) return;
    const data = await api.json().catch(() => null);
    const direct = data && typeof (data.download_url || data.url || data.link) === 'string'
      ? String(data.download_url || data.url || data.link).trim()
      : '';
    if (data && (data.success === true || data.status === 'success') && direct.startsWith('http')) {
      pushStream(out, seen, 'Full4Drive', direct, res.url || fileUrl, extractQuality(label), label);
    }
  } catch {
    // mirror unavailable; keep other India4Movies links
  }
}

async function extractMultiCloud(viewUrl, label, out, seen, depth = 0, trace = null) {
  if (depth > 2) return;
  const low = viewUrl.toLowerCase();
  if (low.includes('/watch/')) return extractWatch(viewUrl, extractQuality(label), out, seen, label);
  if (low.includes('reqinstant.') || low.includes('dlinstant.')) {
    return extractDlInstant(viewUrl, MAIN_URL, out, seen, label);
  }

  try {
    const res = await fetchWithTimeout(viewUrl, { headers: headers(`${MAIN_URL}/`) }, 9000);
    if (trace) trace.viewStatus = res.status;
    if (!res.ok) return;
    const html = await res.text();
    const $ = cheerio.load(html);
    const fileName = $('div.file-icon-name').first().text().trim();
    const quality = extractQuality(fileName) || extractQuality(label);

    const btns = [];
    $('a.premium-btn, a[href]').each((_, el) => {
      const href = ($(el).attr('href') || '').trim();
      if (!href || href === '#') return;
      const abs = fixUrl(href, viewUrl);
      if (
        $(el).hasClass('premium-btn') ||
        /\/watch\/|multidownload\.|reqinstant\.|dlinstant\.|hubcloud|pixeldrain/i.test(abs)
      ) {
        btns.push(abs);
      }
    });
    const uniqueBtns = [...new Set(btns)];
    if (trace) trace.viewBtns = uniqueBtns.length;

    await Promise.all(
      uniqueBtns.map(async (href) => {
        const hLow = href.toLowerCase();
        if (hLow.includes('/watch/')) return extractWatch(href, quality, out, seen, label);
        if (hLow.includes('multidownload.')) {
          pushStream(out, seen, 'Turbo R2', href, viewUrl, quality, label);
          return;
        }
        if (hLow.includes('reqinstant.') || hLow.includes('dlinstant.')) {
          return extractDlInstant(href, viewUrl, out, seen, label);
        }
        if (hLow.includes('hubcloud')) {
          const hc = await resolveHubCloud(href, viewUrl);
          for (const s of hc) pushStream(out, seen, `HubCloud ${s.name}`, s.url, viewUrl, quality, label);
          return;
        }
        if (hLow.includes('pixeldrain')) {
          const id = href.split('?')[0].replace(/\/+$/, '').split('/').pop();
          if (id) {
            pushStream(out, seen, 'PixelDrain', `${new URL(href).origin}/api/file/${id}`, viewUrl, quality, label);
          }
          return;
        }
        if (hLow.includes('multicloudlinks.com/view/') && href !== viewUrl) {
          return extractMultiCloud(href, label, out, seen, depth + 1, trace);
        }
        const mirrors = await resolveMirror(href, viewUrl, label, quality);
        for (const s of mirrors) {
          const q = extractQuality(s.title) || quality;
          pushStream(out, seen, String(s.title || s.name).replace(/KMMovies\s*•\s*/g, ''), s.url, s.headers?.Referer || s.behaviorHints?.proxyHeaders?.request?.Referer || viewUrl, q, label, s.headers || s.behaviorHints?.proxyHeaders?.request);
        }
      })
    );
  } catch (e) {
    if (trace) trace.viewError = e.message;
  }
}

async function searchOnce(query, trace = null) {
  // Primary: /search/<query>/ (India4MoviesProvider.kt ke mutabik)
  const urls = [
    `${MAIN_URL}/search/${encodeURIComponent(query)}/`,
    `${MAIN_URL}/?s=${encodeURIComponent(query)}`,
  ];

  for (const url of urls) {
    try {
      const res = await fetchWithTimeout(url, { headers: headers() }, 8500);
      if (trace) trace.searchStatus = res.status;
      if (!res.ok) continue;
      const $ = cheerio.load(await res.text());
      const items = [];
      $('div.posts-wrapper article, article.post, article').each((_, el) => {
        const art = $(el);
        const linkEl = art.find('h2.blog-entry-title a, h2 a, h3 a').first().length
          ? art.find('h2.blog-entry-title a, h2 a, h3 a').first()
          : art.find('div.nv-post-thumbnail-wrap a').first();
        const href = linkEl.attr('href');
        const fullTitle = linkEl.text().trim() || (linkEl.attr('aria-label') || '').trim();
        if (!href || !fullTitle) return;
        const classes = art.attr('class') || '';
        const isSeries =
          /category-web-series|category-tv-show|category-webtv|movie_type-tv-series/i.test(classes) ||
          /season|\[ep\s*\d+/i.test(fullTitle);
        items.push({ rawTitle: fullTitle, url: fixUrl(href), isSeries });
      });
      if (items.length) return items;
    } catch (e) {
      if (trace) trace.searchError = e.message;
    }
  }
  return [];
}

async function processPost(match, { type, episode }, out, seen, trace = null) {
  if (trace) trace.detailUrl = match.url;
  let html = '';
  try {
    const res = await fetchWithTimeout(match.url, { headers: headers() }, 9000);
    if (trace) trace.detailStatus = res.status;
    if (!res.ok) return;
    html = await res.text();
  } catch (e) {
    if (trace) trace.detailError = e.message;
    return;
  }

  const $ = cheerio.load(html);
  const buttons = [];
  $('div.mp-section a.mp-btn, a.mp-btn, a[href*="multicloudlinks.com"], a[href*="dlinstant.xyz"], a[href*="full4drive.online/file/"]').each((_, el) => {
    const a = $(el);
    const href = (a.attr('href') || '').trim();
    const label = a.text().trim();
    if (!href || href === '#' || /encoding process/i.test(label)) return;
    buttons.push({ url: fixUrl(href, match.url), label });
  });
  $('div.mp-section a[href]').each((_, el) => {
    const a = $(el), href = fixUrl(a.attr('href') || '', match.url);
    if (/hubcloud|pixeldrain|gofile|vikingfile|buzzheavier|send\.now/i.test(href)) {
      buttons.push({ url: href, label: a.text().trim() });
    }
  });
  const uniqueButtons = [...new Map(buttons.map((b) => [b.url, b])).values()];
  if (trace) trace.buttonsFound = uniqueButtons.length;
  if (trace) trace.full4driveFound = $('a[href*="full4drive.online/file/"]').length;
  if (!uniqueButtons.length) return;

  let targetLinks = uniqueButtons;

  if (type === 'series') {
    const targetEp = Number(episode || 1);
    const epTargets = [];
    const viewButtons = uniqueButtons.filter((b) => /multicloudlinks\.com\/view\//i.test(b.url));

    await require('../../concurrency').mapLimit(
      viewButtons, 6, async (btn) => {
        try {
          const r = await fetchWithTimeout(btn.url, { headers: headers(match.url) }, 8500);
          if (!r.ok) return;
          const $v = cheerio.load(await r.text());

          const dirItems = $v('div.directory-list a.dir-item');
          if (dirItems.length) {
            dirItems.each((idx, item) => {
              const epHref = ($v(item).attr('href') || '').trim();
              if (!epHref || epHref === '#') return;
              const epName =
                $v(item).find('span.dir-text, div.dir-name').text().trim() || `Episode ${idx + 1}`;
              const m = /(?:Episode|Ep|E)[\s._-]*(\d+)/i.exec(epName);
              const epNum = m ? parseInt(m[1], 10) : idx + 1;
              if (epNum === targetEp) {
                epTargets.push({ url: fixUrl(epHref, btn.url), label: `${btn.label} • ${epName}` });
              }
            });
            return;
          }

          $v('a.premium-btn').each((idx, aEl) => {
            const a = $v(aEl);
            const epHref = (a.attr('href') || '').trim();
            if (!epHref || epHref === '#') return;
            const epName = a.find('div.btn-text-wrapper').text().trim() || a.text().trim();
            if (!/\/view\//i.test(epHref) && !/(?:Episode|Ep)\s*\d+/i.test(epName)) return;
            const m = /(?:Episode|Ep|E)[\s._-]*(\d+)/i.exec(epName);
            const epNum = m ? parseInt(m[1], 10) : idx + 1;
            if (epNum === targetEp) {
              epTargets.push({ url: fixUrl(epHref, btn.url), label: `${btn.label} • ${epName}` });
            }
          });
        } catch {
          // ignore
        }
      }
    );

    if (!epTargets.length) {
      for (const btn of uniqueButtons) {
        const m = /(?:Episode|Ep)[\s._-]*(\d+)/i.exec(btn.label);
        if (m && parseInt(m[1], 10) === targetEp) epTargets.push(btn);
      }
    }
    targetLinks = epTargets;
  }

  await require('../../concurrency').mapLimit(
    targetLinks, 6, ({ url, label }) => {
      if (/multicloudlinks\.com/i.test(url)) return extractMultiCloud(url, label, out, seen, 0, trace);
      if (/dlinstant\.xyz|reqinstant\./i.test(url)) {
        return extractDlInstant(url, match.url, out, seen, label);
      }
      if (/full4drive\.online\/file\//i.test(url)) return extractFull4Drive(url, label, out, seen);
      return resolveMirror(url, match.url, label).then(streams => {
        for (const s of streams) pushStream(out, seen, String(s.title || s.name).replace(/KMMovies\s*•\s*/g, ''), s.url, s.headers?.Referer || s.behaviorHints?.proxyHeaders?.request?.Referer || match.url, extractQuality(s.title), label, s.headers || s.behaviorHints?.proxyHeaders?.request);
      });
    }
  );
}

async function getStreamsForTitle({ type, title, year, season = null, episode = null }, trace = null) {
  if (!title) return [];
  const variants = getSearchVariants(title);
  const allFound = new Map();

  for (const q of variants) {
    const items = await searchOnce(q, trace);
    for (const it of items) {
      if (!allFound.has(it.url)) allFound.set(it.url, it);
    }
    if (allFound.size > 0) break;
  }

  const candidates = [...allFound.values()];
  if (trace) trace.searchHits = candidates.length;
  if (!candidates.length) return [];

  const matched = candidates
    .map((c) => ({
      c,
      score: scoreCandidate(c.rawTitle, title, {
        targetYear: year,
        targetType: type,
        candIsSeries: c.isSeries,
        targetSeason: season,
      }),
    }))
    .filter((x) => x.score >= 60)
    .sort((a, b) => b.score - a.score)
    .slice(0, 5);

  if (trace) trace.matched = matched.map((x) => `${x.c.rawTitle.slice(0, 50)} [${x.score}] ${x.c.url}`);
  if (!matched.length) return [];

  const out = [];
  const seen = new Set();
  // Two top matches cover the duplicate post/link variants while keeping the
  // provider within Render's request budget.
  await Promise.all(matched.slice(0, 2).map(({ c }) => processPost(c, { type, episode }, out, seen, trace)));
  return out;
}

module.exports = {
  name: 'India4Movies',
  getStreamsForTitle,
};
