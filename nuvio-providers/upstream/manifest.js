const CATALOG_ROWS = [
  // 1. Top Highlights
  { id: 'hs_trending', source: 'tmdb', tmdbKey: 'trending_movies', name: 'Trending Now', type: 'movie' },
  { id: 'hs_popular', source: 'tmdb', tmdbKey: 'popular_movies', name: 'Popular Movies', type: 'movie' },
  { id: 'hs_top_rated', source: 'tmdb', tmdbKey: 'top_movies', name: 'Top Rated Movies', type: 'movie' },
  { id: 'hs_latest', source: 'vega', siteId: 'v', path: '', name: 'Latest Releases', type: 'movie', searchable: true },
  { id: 'hs_bollywood', source: 'tmdb', tmdbKey: 'bollywood_hits', name: 'Bollywood', type: 'movie' },
  { id: 'hs_south', source: 'tmdb', tmdbKey: 'south_cinema', name: 'South Indian', type: 'movie' },
  { id: 'hs_hollywood', source: 'tmdb', tmdbKey: 'hollywood_picks', name: 'Hollywood', type: 'movie' },
  { id: 'hs_hindi_dubbed', source: 'vega', siteId: 'r', path: 'hindi-dubbed-movies', name: 'Hindi Dubbed', type: 'movie' },
  { id: 'hs_dual_mv', source: 'vega', siteId: 'v', path: 'dual-audio-movies', name: 'Dual Audio', type: 'movie' },
  { id: 'hs_upcoming', source: 'tmdb', tmdbKey: 'upcoming_soon', name: 'Upcoming', type: 'movie' },

  // 2. Web Series & OTT (Pure Scripted Shows Only)
  { id: 'hs_trending_tv', source: 'tmdb', tmdbKey: 'trending_tv', name: 'Trending', type: 'series' },
  { id: 'hs_series_popular', source: 'tmdb', tmdbKey: 'popular_tv', name: 'Popular Series', type: 'series' },
  { id: 'hs_series_top_rated', source: 'tmdb', tmdbKey: 'top_tv', name: 'Top Rated Series', type: 'series' },
  { id: 'hs_series_new', source: 'tmdb', tmdbKey: 'new_tv', name: 'New Series', type: 'series' },
  { id: 'hs_dual_tv', source: 'vega', siteId: 'v', path: 'dual-audio-series', name: 'Dual Audio', type: 'series', searchable: true },
  { id: 'hs_indian_ott', source: 'tmdb', tmdbKey: 'indian_ott', name: 'Indian OTT', type: 'series' },
  { id: 'hs_netflix', source: 'tmdb', tmdbKey: 'ott_netflix', name: 'Netflix', type: 'series' },
  { id: 'hs_prime', source: 'tmdb', tmdbKey: 'ott_prime', name: 'Prime Video', type: 'series' },
  { id: 'hs_jiohotstar', source: 'tmdb', tmdbKey: 'ott_hotstar', name: 'JioHotstar', type: 'series' },
  { id: 'hs_appletv', source: 'tmdb', tmdbKey: 'ott_appletv', name: 'Apple TV+', type: 'series' },
  { id: 'hs_zee5_sony', source: 'tmdb', tmdbKey: 'ott_zee5_sony', name: 'ZEE5 & SonyLIV', type: 'series' },

  // 3. Modern Anime & Asian Dramas
  { id: 'hs_anime', source: 'tmdb', tmdbKey: 'anime', name: 'Anime', type: 'series' },
  { id: 'hs_anime_movies', source: 'tmdb', tmdbKey: 'anime_movies', name: 'Anime Movies', type: 'movie' },
  { id: 'hs_japanese', source: 'tmdb', tmdbKey: 'japanese_tv', name: 'Japanese Series', type: 'series' },
  { id: 'hs_kdrama', source: 'tmdb', tmdbKey: 'kdrama', name: 'K-Drama', type: 'series' },
  { id: 'hs_korean_airing', source: 'tmdb', tmdbKey: 'korean_airing', name: 'K-Drama On Air', type: 'series' },
  { id: 'hs_cdrama', source: 'tmdb', tmdbKey: 'cdrama', name: 'C-Drama', type: 'series' },

  // 4. Modern Curated Collections (2019+, Zero Repeats from Trending)
  { id: 'hs_action_scifi', source: 'tmdb', tmdbKey: 'action_scifi', name: 'Action & Sci-Fi', type: 'movie' },
  { id: 'hs_thriller', source: 'tmdb', tmdbKey: 'thriller_mystery', name: 'Thrillers & Mystery', type: 'movie' },
  { id: 'hs_horror', source: 'tmdb', tmdbKey: 'horror', name: 'Horror', type: 'movie' },
  { id: 'hs_romance', source: 'tmdb', tmdbKey: 'romance', name: 'Romance', type: 'movie' },

  // 5. Regional Languages
  { id: 'hs_tamil', source: 'vega', siteId: 'r', path: 'tamil', name: 'Tamil', type: 'movie' },
  { id: 'hs_telugu', source: 'vega', siteId: 'r', path: 'telugu', name: 'Telugu', type: 'movie' },
  { id: 'hs_malayalam', source: 'vega', siteId: 'r', path: 'malayalam', name: 'Malayalam', type: 'movie' },
  { id: 'hs_kannada', source: 'vega', siteId: 'r', path: 'kannada', name: 'Kannada', type: 'movie' },
  { id: 'hs_punjabi', source: 'vega', siteId: 'r', path: 'punjabi', name: 'Punjabi', type: 'movie' },
  { id: 'hs_marathi', source: 'vega', siteId: 'r', path: 'marathi', name: 'Marathi', type: 'movie' },
  { id: 'hs_bengali', source: 'vega', siteId: 'r', path: 'bengali', name: 'Bengali', type: 'movie' },
  { id: 'hs_gujarati', source: 'vega', siteId: 'r', path: 'gujarati', name: 'Gujarati', type: 'movie' },
];

const manifest = {
  id: 'com.hungrysturdy.hungrysturdy-vegamovies',
  version: '1.0.5',
  name: 'HungrySturdy',
  description: 'Trending, Bollywood, South, Hollywood, Pure OTT Originals, Modern Anime, K-Drama & Regional Languages for Nuvio/Stremio.',
  logo: 'https://raw.githubusercontent.com/techmind09/nuvio-hungrysturdy/main/WhatsApp%20Image%202026-12-15%20at%201.22.55%20PM.jpeg',
  types: ['movie', 'series'],
  resources: [
    'catalog',
    {
      name: 'meta',
      types: ['movie', 'series'],
      idPrefixes: ['vega:', 'tmdb:'],
    },
    {
      name: 'stream',
      types: ['movie', 'series'],
      idPrefixes: ['vega:', 'tmdb:', 'tt'],
    },
  ],
  catalogs: CATALOG_ROWS.map((row) => ({
    type: row.type,
    id: row.id,
    name: row.name,
    extra: row.searchable
      ? [
          { name: 'search', isRequired: false },
          { name: 'skip', isRequired: false },
        ]
      : [{ name: 'skip', isRequired: false }],
  })),
  idPrefixes: ['vega:', 'tmdb:', 'tt'],
};

module.exports = { manifest, CATALOG_ROWS };
