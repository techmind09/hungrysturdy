const { parseIdentity } = require('./identity');
let tmdbContextResolver;
let imdbContextResolver;
function setContextResolvers(tmdb, imdb) {
  tmdbContextResolver = tmdb;
  imdbContextResolver = imdb;
}

async function getJson(url, timeout = 12000) {
  const response = await fetch(url, { signal: AbortSignal.timeout(timeout), headers: { Accept: 'application/json' } });
  if (!response.ok) throw Error(`Metadata HTTP ${response.status}`);
  return response.json();
}

async function resolveMetadata(identity) {
  const { type, id, season, episode } = identity;
  let meta;
  const tmdb = /^tmdb:(movie|series):(\d+)$/.exec(id);
  if (tmdb && tmdbContextResolver) {
    let ctx;
    try { ctx = await tmdbContextResolver(type, id); } catch {}
    if (!ctx?.title) {
      try { ctx = await tmdbContextResolver(type, id); } catch {}
    }
    if (ctx?.title) return { type, title: ctx.title, altTitles: ctx.originalTitle ? [ctx.originalTitle] : [], year: ctx.year || null,
      imdbId: ctx.imdbId || null, tmdbId: tmdb[2], season, episode };
    // The mounted resolver already owns this metadata endpoint. Avoid calling
    // the same service over HTTP while its upstream lookup is unavailable.
    return null;
  }
  if (id.startsWith('vega:')) {
    let source;
    try { source = new URL(Buffer.from(id.slice(5), 'base64url').toString('utf8')); }
    catch { return null; }
    if (!['http:', 'https:'].includes(source.protocol)) return null;
    const slug = decodeURIComponent(source.pathname.split('/').filter(Boolean).pop() || '');
    const dated = /^(.+?)[-_]((?:19|20)\d{2})(?:[-_]|$)/.exec(slug);
    if (dated) {
      meta = { id, name: dated[1].replace(/[-_]+/g, ' '), releaseInfo: dated[2] };
    } else {
      const base = process.env.METADATA_BASE_URL || 'https://nuvio-hungrysturdy.onrender.com';
      const data = await getJson(`${base.replace(/\/$/, '')}/meta/${type}/${encodeURIComponent(id)}.json`, 45000);
      meta = data.meta;
    }
  } else if (tmdb && process.env.TMDB_API_KEY) {
    const category = type === 'series' ? 'tv' : 'movie';
    const data = await getJson(`https://api.themoviedb.org/3/${category}/${tmdb[2]}?api_key=${encodeURIComponent(process.env.TMDB_API_KEY)}&append_to_response=external_ids,alternative_titles`);
    const alternatives = data.alternative_titles?.titles || data.alternative_titles?.results || [];
    meta = { id, name: data.title || data.name, originalTitle: data.original_title || data.original_name,
      releaseInfo: data.release_date || data.first_air_date, imdb_id: data.external_ids?.imdb_id || data.imdb_id,
      aliases: alternatives.map(a => a.title).filter(Boolean) };
  } else if (tmdb) {
    const base = process.env.METADATA_BASE_URL || 'https://nuvio-hungrysturdy.onrender.com';
    const data = await getJson(`${base.replace(/\/$/, '')}/meta/${type}/${encodeURIComponent(id)}.json`, 45000);
    meta = data.meta;
  } else {
    const lookup = getJson(`https://v3-cinemeta.strem.io/meta/${type}/${encodeURIComponent(id)}.json`)
      .then(data => { if (!data.meta?.name) throw Error('Missing metadata'); return data.meta; });
    const alternatives = [lookup];
    if (imdbContextResolver) alternatives.push(Promise.resolve().then(() => imdbContextResolver(type, id)).then(ctx => {
      if (!ctx?.title) throw Error('Missing metadata');
      return { id, name: ctx.title, releaseInfo: ctx.year, imdb_id: id, moviedb_id: ctx.tmdbId };
    }));
    try { meta = await Promise.any(alternatives); } catch { return null; }
  }
  if (!meta || !meta.name || (meta.id && meta.id !== id)) return null;
  const year = String(meta.releaseInfo || meta.year || '').match(/\b(?:19|20)\d{2}\b/)?.[0] || null;
  const aliases = [...new Set([meta.originalTitle, ...(meta.aliases || [])].filter(Boolean))];
  return { type, title: meta.name, altTitles: aliases, year, imdbId: id.startsWith('tt') ? id : meta.imdb_id || null,
    tmdbId: tmdb ? tmdb[2] : meta.moviedb_id || null, season, episode };
}

module.exports = { resolveMetadata, setContextResolvers };
