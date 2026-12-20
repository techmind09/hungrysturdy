const cheerio = require('cheerio');

const WEB_UA =
  'Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/154.0.0.0 Mobile Safari/537.36';

const STOP_WORDS = new Set([
  'the', 'a', 'an', 'of', 'in', 'on', 'at', 'to', 'for', 'and', 'or', 'is', 'are', 'with', 'by',
]);

const JUNK_VIDEO_RE =
  /\b(8d\s*audio|ambient\s*music|sleep\s*music|melancholic|melody|soundtrack|ost|bgm|lofi|lo-fi|slowed|reverb|remix|ringtone|theme\s*song|piano\s*cover|guitar\s*cover|full\s*album|jukebox|lyrical|video\s*song|official\s*trailer|teaser\s*trailer|ending\s*explained|movie\s*recap|recap|reaction|whatsapp\s*status|fan\s*edit|mashup)\b/i;

function normalizeTitle(str) {
  return String(str || '')
    .normalize('NFKD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/&amp;|&/g, ' and ')
    .replace(/['’`]/g, '')
    .replace(/\bpart\s*[-:]?\s*two\b/g, ' 2 ')
    .replace(/\bpart\s*[-:]?\s*three\b/g, ' 3 ')
    .replace(/\bpart\s*[-:]?\s*four\b/g, ' 4 ')
    .replace(/\bpart\s*[-:]?\s*([2-9])\b/g, ' $1 ')
    .replace(/\bchapter\s*[-:]?\s*([2-9])\b/g, ' $1 ')
    .replace(/\bvol(?:ume)?\.?\s*([2-9])\b/g, ' $1 ')
    .replace(/\bii\b/g, '2')
    .replace(/\biii\b/g, '3')
    .replace(/\biv\b/g, '4')
    .replace(/\bv\b/g, '5')
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function cleanSearchQuery(title) {
  return String(title || '')
    .normalize('NFKD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/\((?:19|20)\d{2}\)/g, ' ')
    .replace(/\[[^\]]*\]/g, ' ')
    .replace(/[:–—|]/g, ' ')
    .replace(/['’`]/g, '')
    .replace(/\s+/g, ' ')
    .trim();
}

function buildSearchQueries(title, altTitles = []) {
  const out = [];
  const add = (q) => {
    const c = cleanSearchQuery(q);
    if (c.length >= 2 && !out.includes(c)) out.push(c);
  };
  add(title);
  const raw = String(title || '');
  if (raw.includes(':')) {
    const before = raw.split(':')[0].trim();
    const after = raw.split(':').slice(1).join(' ').trim();
    if (before.length >= 4 && before.split(/\s+/).length >= 2) add(before);
    if (after.length >= 5) add(after);
  }
  const noThe = cleanSearchQuery(raw).replace(/^the\s+/i, '').trim();
  if (noThe.length >= 3) add(noThe);
  for (const alt of altTitles || []) {
    if (alt && /[a-z0-9]/i.test(alt)) add(alt);
  }
  return out.slice(0, 3);
}

function stripReleaseJunk(raw) {
  let s = String(raw || '')
    .replace(/&#8211;/g, '-')
    .replace(/&#8217;/g, "'")
    .replace(/&#038;|&amp;/g, '&')
    .replace(/^\s*(?:download|watch)\s+/i, '')
    .replace(/^\s*\[[^\]]{1,35}\]\s*/g, '')
    .trim();
  s = s.replace(/\s*\((?:19|20)\d{2}\).*$/i, '');
  s = s.replace(
    /\s+(?:2160p|1440p|1080[pi]|720[pi]|480[pi]|360p|4k|uhd|web-?dl|web-?rip|blu-?ray|hdrip|hdtv|hdts|hdcam|hd ?tc|predvd|camrip|dvdrip|remux|hindi|dual[\s-]?audio|multi[\s-]?audio|english|tamil|telugu|malayalam|kannada|punjabi|bengali|marathi|gujarati|uncut|full\s+movie|watch\s+online|season\s*\d+|s\d{1,2}\b|complete|all\s+episodes|esub|x26[45]|hevc|hq\s+dubbed|dubbed)\b.*$/i,
    ''
  );
  s = s.replace(/\s*[|\[].*$/, '');
  return s.replace(/\s+/g, ' ').trim();
}

function extractSequelNum(normStr) {
  const m = /\b([2-9])\b/.exec(normStr);
  return m ? m[1] : null;
}

function extractYearNum(raw) {
  const m = /\b(19\d{2}|20\d{2})\b/.exec(String(raw || ''));
  return m ? parseInt(m[1], 10) : null;
}

function scoreTitleMatch(candidate, targets, options = {}) {
  return require('../../matching').strictScore(candidate, targets, options);
}

const MAIN_URL = 'https://sflix.film';
const PLAYER_URL = 'https://mzfi.me';
const AONE_BASE = 'https://h5-api.aoneroom.com';
const WEB_DOMAINS = [
  'https://sflix.film',
  'https://h5-api.aoneroom.com',
  'https://movie-box.co',
];
const USER_COOKIES =
  'sflix_i18n_lang=en; _ga=GA1.1.622965780.1794742147; ' +
  'sflix_token=%22eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJ1aWQiOjE5NjY4NTU1NTcyNzgwNjIyNzYsImF0cCI6MywiZXh0IjoiMTc5NDc0MjE0NyIsImV4cCI6MTgwMjUxODE0NywiaWF0IjoxNzk0NzQxODQ3fQ.8aOIckQOSKyISQdl85SAJvuMlhXfWodHmcPOIvlg0pM%22; ' +
  'vrk4n8fqhwc3jzy7pbsmgt6dx5lha2u9=01a1b98c-7aec-7761-b581-b09b7730a724_2; ' +
  'dom3ic8zudi28v8lr6fgphwffqoz0j6c=01a1b98c-7aec-7761-b581-b09b7730a724';

let cachedToken = { value: '', at: 0 };

async function fetchWithTimeout(url, options = {}, timeoutMs = 8500) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, { ...options, signal: controller.signal });
  } finally {
    clearTimeout(timer);
  }
}

async function getAoneroomToken() {
  if (cachedToken.value && Date.now() - cachedToken.at < 25 * 60 * 1000) {
    return cachedToken.value;
  }
  try {
    const res = await fetchWithTimeout(
      `${AONE_BASE}/wefeed-h5api-bff/app/get-latest-app-pkgs?app_name=moviebox`,
      { headers: { 'User-Agent': WEB_UA } },
      5500
    );
    const xUser = res.headers.get('x-user');
    if (xUser) {
      const tok = JSON.parse(xUser).token;
      if (tok) {
        cachedToken = { value: tok, at: Date.now() };
        return tok;
      }
    }
  } catch {
    // ignore
  }
  return '';
}

async function searchAoneroom(keyword, wantType, token) {
  if (!token) return [];
  try {
    const res = await fetchWithTimeout(
      `${AONE_BASE}/wefeed-h5api-bff/subject/search`,
      {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Accept: 'application/json',
          Authorization: `Bearer ${token}`,
          'User-Agent': WEB_UA,
          Referer: `${PLAYER_URL}/`,
          'X-Client-Info': '{"timezone":"Asia/Kolkata"}',
          'x-vip-restrict': '0',
          'x-no-high-risk-restrict': '0',
        },
        body: JSON.stringify({ keyword, page: 1, perPage: 20, subjectType: wantType }),
      },
      7500
    );
    if (!res.ok) return [];
    const root = await res.json();
    const data = (root && root.data && (root.data.data || root.data)) || {};
    const items = Array.isArray(data.items) ? data.items : [];
    return items
      .filter((it) => {
        if (!it) return false;
        const st = Number(it.subjectType || 0);
        if (st && st !== wantType) return false;
        const dur = Number(it.duration || 0);
        if (wantType === 1 && dur > 0 && dur < 1800) return false;
        return true;
      })
      .map((it) => ({
        title: String(it.title || it.name || '').trim(),
        detailPath: String(it.detailPath || '').trim(),
        subjectId: String(it.subjectId || it.id || '').trim(),
        subjectType: Number(it.subjectType || wantType),
        year: String(it.releaseDate || '').slice(0, 4),
        lanName: String(it.lanName || '').trim(),
        hasImdb: Boolean(it.imdbRatingValue && Number(it.imdbRatingValue) > 0),
      }))
      .filter((x) => x.title && x.subjectId);
  } catch {
    return [];
  }
}

async function searchSflixHtml(keyword, wantType) {
  try {
    const res = await fetchWithTimeout(
      `${MAIN_URL}/search-result?keyword=${encodeURIComponent(keyword)}`,
      {
        headers: {
          Referer: `${MAIN_URL}/`,
          'User-Agent': WEB_UA,
          Cookie: USER_COOKIES,
        },
      },
      7500
    );
    if (!res.ok) return [];
    const html = await res.text();
    const $ = cheerio.load(html);
    const out = [];
    const nuxtRaw = $('script#__NUXT_DATA__').first().html();
    if (nuxtRaw) {
      try {
        const arr = JSON.parse(nuxtRaw);
        if (Array.isArray(arr)) {
          for (const obj of arr) {
            if (!obj || typeof obj !== 'object' || Array.isArray(obj)) continue;
            if (typeof obj.title !== 'number' || typeof obj.detailPath !== 'number') continue;
            const title = String(arr[obj.title] || '').trim();
            const detailPath = String(arr[obj.detailPath] || '').trim();
            const subjectId =
              typeof obj.subjectId === 'number' ? String(arr[obj.subjectId] || '') : '';
            const subjectType =
              typeof obj.subjectType === 'number' ? Number(arr[obj.subjectType]) : 0;
            const duration = typeof obj.duration === 'number' ? Number(arr[obj.duration]) : 0;
            if (subjectType && subjectType !== wantType) continue;
            if (wantType === 1 && duration > 0 && duration < 1800) continue;
            const year =
              typeof obj.releaseDate === 'number'
                ? String(arr[obj.releaseDate] || '').slice(0, 4)
                : '';
            const lanName =
              typeof obj.lanName === 'number' ? String(arr[obj.lanName] || '') : '';
            const imdbVal =
              typeof obj.imdbRatingValue === 'number' ? Number(arr[obj.imdbRatingValue]) : 0;
            if (title && detailPath && !title.includes('{movietitle}')) {
              out.push({
                title,
                detailPath,
                subjectId,
                subjectType: subjectType || wantType,
                year,
                lanName,
                hasImdb: imdbVal > 0,
              });
            }
          }
        }
      } catch {
        // ignore
      }
    }
    return out;
  } catch {
    return [];
  }
}

async function fetchDetailDubs(subject) {
  const list = [];
  if (subject.subjectId) {
    list.push({
      title: subject.title,
      lanName: subject.lanName || 'Original',
      subjectId: subject.subjectId,
      detailPath: subject.detailPath,
    });
  }
  try {
    const res = await fetchWithTimeout(
      `${MAIN_URL}/detail/${subject.detailPath}?id=${subject.subjectId}`,
      { headers: { Referer: `${MAIN_URL}/`, 'User-Agent': WEB_UA, Cookie: USER_COOKIES } },
      6500
    );
    if (!res.ok) return list;
    const $ = cheerio.load(await res.text());
    const nuxtRaw = $('script#__NUXT_DATA__').first().html();
    if (!nuxtRaw) return list;
    const arr = JSON.parse(nuxtRaw);
    const rootObj = Array.isArray(arr)
      ? arr.find((o) => o && typeof o === 'object' && !Array.isArray(o) && 'subject' in o && 'resource' in o)
      : null;
    const subjectObj = rootObj && typeof rootObj.subject === 'number' ? arr[rootObj.subject] : null;
    const dubsArr = subjectObj && typeof subjectObj.dubs === 'number' ? arr[subjectObj.dubs] : null;
    if (Array.isArray(dubsArr)) {
      for (const idx of dubsArr) {
        const dObj = typeof idx === 'number' ? arr[idx] : null;
        if (!dObj || typeof dObj !== 'object') continue;
        const dId = typeof dObj.subjectId === 'number' ? String(arr[dObj.subjectId] || '') : '';
        if (!dId) continue;
        const dName = (typeof dObj.lanName === 'number' && String(arr[dObj.lanName] || '')) || 'Dub';
        const dPath =
          (typeof dObj.detailPath === 'number' && String(arr[dObj.detailPath] || '')) ||
          subject.detailPath;
        const existing = list.find((x) => x.subjectId === dId);
        if (existing) existing.lanName = dName;
        else list.push({ title: subject.title, lanName: dName, subjectId: dId, detailPath: dPath });
      }
    }
  } catch {
    // keep original
  }
  return list;
}

async function getStreamsForTitle(
  { type = 'movie', title, altTitles = [], year = null, season = null, episode = null },
  trace = null
) {
  const allTargets = [title, ...(altTitles || [])].filter(Boolean);
  if (!allTargets.length) return [];

  const wantType = type === 'series' ? 2 : 1;
  const queries = buildSearchQueries(title, altTitles);
  const primaryQuery = queries[0] || title;
  if (trace) trace.queries = queries;

  const token = await getAoneroomToken();
  const jobs = [
    searchAoneroom(primaryQuery, wantType, token),
    searchAoneroom(`${primaryQuery} Hindi`, wantType, token),
    searchSflixHtml(primaryQuery, wantType),
  ];
  if (queries[1]) jobs.push(searchAoneroom(queries[1], wantType, token));

  const results = await Promise.all(jobs);
  const dedupMap = new Map();
  for (const list of results) {
    for (const item of list) {
      const k = item.subjectId || item.detailPath;
      if (k && !dedupMap.has(k)) dedupMap.set(k, item);
    }
  }

  const subjects = [...dedupMap.values()];
  if (trace) trace.searchHits = subjects.length;
  if (!subjects.length) return [];

  const scored = subjects
    .map((s) => {
      const rawForScore = s.year ? `${s.title} (${s.year})` : s.title;
      const sc = scoreTitleMatch(rawForScore, allTargets, {
        targetYear: year,
        targetType: type,
        candIsSeries: s.subjectType === 2,
      });
      if (sc <= 0) return { s, score: 0 };
      const imdbBonus = s.hasImdb ? 10 : 0;
      const dubBonus = /hindi|dub|dual/i.test(`${s.title} ${s.lanName}`) ? 10 : 0;
      return { s, score: sc + imdbBonus + dubBonus };
    })
    .filter((x) => x.score >= 80)
    .sort((a, b) => b.score - a.score);

  if (trace) {
    trace.topCandidates = scored.slice(0, 3).map((x) => `${x.s.title} (${x.s.year}) [${x.score}]`);
  }
  if (!scored.length) return [];

  const topTargets = new Map();
  const dubs = await fetchDetailDubs(scored[0].s);
  for (const d of dubs) topTargets.set(d.subjectId, d);
  for (const extra of scored.slice(1)) {
    if (!topTargets.has(extra.s.subjectId)) topTargets.set(extra.s.subjectId, extra.s);
  }

  const isSeries = type === 'series';
  const se = isSeries ? Math.max(1, Number(season || 1)) : 0;
  const ep = isSeries ? Math.max(1, Number(episode || 1)) : 0;

  const seenUrls = new Set();
  const streams = [];

  await Promise.all(
    [...topTargets.values()].map(async (subj) => {
      const sid = subj.subjectId;
      if (!sid) return;
      const detailPath =
        subj.detailPath ||
        primaryQuery
          .toLowerCase()
          .replace(/[^a-z0-9]+/g, '-')
          .replace(/^-|-$/g, '');

      const langTag =
        subj.lanName ||
        (/hindi/i.test(subj.title) ? 'Hindi' : /tamil/i.test(subj.title) ? 'Tamil' : 'Original');

      const baseQuery =
        `subjectId=${encodeURIComponent(sid)}&se=${se}&ep=${ep}` +
        `&detailPath=${encodeURIComponent(detailPath)}` +
        `&streamSignType=1&supportCodecs%5Bhevc%5D=1&supportCodecs%5Bh264%5D=1`;

      const detailType = isSeries ? '/tv/detail' : '/movie/detail';
      const reqHeaders = {
        'User-Agent': WEB_UA,
        Referer: `${PLAYER_URL}/spa/videoPlayPage/movies/${detailPath}?id=${sid}&type=${detailType}&lang=en`,
        Origin: PLAYER_URL,
        Accept: 'application/json',
        Cookie: USER_COOKIES,
        'x-client-info': '{"timezone":"Asia/Calcutta"}',
        'x-request-lang': 'en',
        'x-vip-restrict': '0',
        'x-no-high-risk-restrict': '0',
      };

      const collect = (arr, kind) => {
        if (!Array.isArray(arr)) return false;
        let hit = false;
        for (const item of arr) {
          if (!item || item.vipLocked) continue;
          const streamUrl = typeof item.url === 'string' ? item.url.trim() : '';
          if (!streamUrl.startsWith('http') || seenUrls.has(streamUrl)) continue;
          seenUrls.add(streamUrl);
          hit = true;

          const signCookie = typeof item.signCookie === 'string' ? item.signCookie.trim() : '';
          const signHeaderKey =
            typeof item.signHeaderKey === 'string' && item.signHeaderKey.trim()
              ? item.signHeaderKey.trim()
              : 'X-MB-Token';
          const resStr = String(item.resolutions || '');
          const maxRes =
            resStr
              .split(',')
              .map((n) => parseInt(n.trim(), 10))
              .filter((n) => Number.isFinite(n) && n > 0)
              .sort((a, b) => b - a)[0] ||
            Number(item.resolution) ||
            720;

          const playHeaders = {
            Origin: PLAYER_URL,
            Referer: `${PLAYER_URL}/`,
            'User-Agent': WEB_UA,
            Accept: '*/*',
          };
          if (signCookie) {
            playHeaders[signHeaderKey] = signCookie;
            playHeaders.Cookie = signCookie;
          }

          const isAdaptive =
            kind === 'DASH' ||
            kind === 'HLS' ||
            streamUrl.includes('.mpd') ||
            streamUrl.includes('.m3u8');

          streams.push({
            name: `Sflix\n${maxRes}p`,
            title: `Sflix • ${langTag} [${kind} ${maxRes}p]\n${subj.title}`,
            url: streamUrl,
            behaviorHints: {
              notWebReady: isAdaptive,
              proxyHeaders: { request: playHeaders },
            },
          });
        }
        return hit;
      };

      for (const domain of WEB_DOMAINS) {
        try {
          const r = await fetchWithTimeout(
            `${domain}/wefeed-h5api-bff/subject/play?${baseQuery}`,
            { headers: reqHeaders },
            7000
          );
          if (r.ok) {
            const j = await r.json();
            const d = j && j.data && (j.data.data || j.data);
            if (d) {
              const a = collect(d.hls, 'HLS');
              const b = collect(d.dash, 'DASH');
              const c = collect(d.streams, 'MP4');
              if (a || b || c) return;
            }
          }
          const dl = await fetchWithTimeout(
            `${domain}/wefeed-h5api-bff/subject/download?${baseQuery}`,
            { headers: reqHeaders },
            7000
          );
          if (dl.ok) {
            const j2 = await dl.json();
            const d2 = j2 && j2.data && (j2.data.data || j2.data);
            if (d2 && collect(d2.downloads, 'DL')) return;
          }
        } catch {
          // next domain
        }
      }
    })
  );

  if (trace && streams.length) trace.matched = scored[0].s.title;
  return streams;
}

module.exports = {
  name: 'Sflix',
  getStreamsForTitle,
};
