// Compare complete titles after removing release annotations.
const { stripReleaseJunk } = require('./upstream/providers/matcher');

function normalizeTitle(value) {
  return String(value || '').normalize('NFKC').toLocaleLowerCase('en')
    .replace(/&amp;/g, '&').replace(/&/g, ' and ')
    .replace(/[’'`]/g, '').replace(/[^\p{L}\p{N}]+/gu, ' ')
    .replace(/\s+/g, ' ').trim();
}

function titleMatches(candidate, targets, year) {
  const raw = String(candidate || '');
  const titles = (Array.isArray(targets) ? targets : [targets]).filter(Boolean);
  const junk = /\b(trailer|recap|reaction|soundtrack|jukebox|teaser|remix)\b/i;
  if (junk.test(raw) && !titles.some(t => junk.test(t))) return false;
  const annotation = raw.match(/[([]\s*((?:19|20)\d{2})\s*[)\]]/);
  if (year && annotation && String(year).slice(0, 4) !== annotation[1]) return false;
  const cleaned = stripReleaseJunk(raw)
    .replace(/\s*\[(?:19|20)\d{2}\].*$/, '')
    .replace(/\s*\((?:19|20)\d{2}\).*$/, '').trim();
  const actual = normalizeTitle(cleaned);
  return Boolean(actual && titles.some(t => normalizeTitle(t) === actual));
}

function strictScore(candidate, targets, options = {}) {
  const { targetYear, targetType = 'movie', candIsSeries = null, targetImdb, candImdb, targetSeason } = options;
  if (targetImdb && candImdb && String(targetImdb).toLowerCase() !== String(candImdb).toLowerCase()) return 0;
  if (candIsSeries !== null && (targetType === 'series') !== candIsSeries) return 0;
  const season = String(candidate || '').match(/\b(?:season\s*0*(\d+)|s0*(\d+))\b/i);
  if (targetType === 'series' && targetSeason && season && Number(season[1] || season[2]) !== Number(targetSeason)) return 0;
  if (!titleMatches(candidate, targets, targetYear)) return 0;
  return targetImdb && candImdb ? 200 : 130;
}

module.exports = { normalizeTitle, titleMatches, strictScore };
