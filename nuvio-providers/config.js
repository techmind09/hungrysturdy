const providers = [
  ['vegamovies', 'VegaMovies', ['mp4', 'm3u8', 'mkv']],
  ['rogmovies', 'RogMovies', ['mp4', 'm3u8', 'mkv']],
  ['hdhub4u', 'HDHub4u', ['mp4', 'm3u8', 'mkv']],
  ['play4u', 'Play4u', ['m3u8', 'mp4']],
  ['sflix', 'Sflix', ['mp4', 'm3u8', 'mpd']],
  ['kmmovies', 'KMMovies', ['mp4', 'm3u8', 'mkv']],
  ['india4movies', 'India4Movies', ['mp4', 'm3u8', 'mkv']],
  ['prmovies', 'Prmovies', ['mp4', 'm3u8', 'mkv']],
  ['watchdrama', 'WatchDrama', ['mp4', 'm3u8'], ['tv']],
  ['katdrama', 'KatDrama', ['mp4', 'm3u8', 'mkv'], ['tv']],
  ['desimoviesdrive', 'MoviesDrive', ['mp4', 'm3u8', 'mkv']],
  ['desimovies4u', 'Movies4u', ['mp4', 'm3u8', 'mkv']],
  ['desimovieshunt', 'MoviesHunt', ['mp4', 'm3u8', 'mkv']],
  ['desicinedoze', 'Cinedoze', ['mp4', 'm3u8', 'mkv']]
];
const eclipsia = require('./vendor/eclipsia/registry.json');
for (const item of eclipsia) providers.push([item.id, item.name, ['mp4', 'm3u8', 'mkv']]);
const wordpress = require('./wordpress').sites;
for (const [id, [name]] of Object.entries(wordpress)) providers.push([id, name, ['mp4', 'm3u8', 'mkv']]);
providers.push(['multimovies', 'MultiMovies', ['mp4', 'm3u8', 'mkv']], ['themoviesflix', 'TheMoviesFlix', ['mp4', 'm3u8', 'mkv']]);
module.exports = { providers };
