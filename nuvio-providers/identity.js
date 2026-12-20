function parseIdentity(type, input, season, episode) {
  const kind = type === 'tv' || type === 'series' ? 'series' : type === 'movie' ? 'movie' : null;
  if (!kind) return null;
  const raw = String(input || '').trim();
  let match, id, s, e;
  if ((match = /^tmdb:(movie|series|tv):(\d+)(?::(\d+):(\d+))?$/.exec(raw))) {
    if ((match[1] === 'movie' ? 'movie' : 'series') !== kind) return null;
    id = `tmdb:${kind}:${match[2]}`; s = match[3]; e = match[4];
  } else if ((match = /^(vega:[A-Za-z0-9_-]{8,2048})(?::(\d+):(\d+))?$/.exec(raw))) {
    id = match[1]; s = match[2]; e = match[3];
  } else if ((match = /^(tt\d+)(?::(\d+):(\d+))?$/.exec(raw))) {
    id = match[1]; s = match[2]; e = match[3];
  } else if (/^\d+$/.test(raw)) {
    id = `tmdb:${kind}:${raw}`;
  } else return null;
  if (kind === 'movie' && (s || e)) return null;
  if (kind === 'series') {
    s = Number(s || season || 1); e = Number(e || episode || 1);
    if (!Number.isSafeInteger(s) || !Number.isSafeInteger(e) || s < 1 || e < 1) return null;
  } else { s = null; e = null; }
  return { type: kind, id, season: s, episode: e };
}
module.exports = { parseIdentity };
