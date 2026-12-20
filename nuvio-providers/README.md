# HungrySturdy Nuvio Providers

A local resolver and individual Nuvio plugins for VegaMovies, RogMovies, HDHub4u, Play4u, Sflix, KMMovies, India4Movies, Prmovies, WatchDrama, KatDrama, MoviesDrive, Movies4u, MoviesHunt and Cinedoze.

## Windows setup

1. Install Node.js 22 or newer.
2. Download this folder and open `start.cmd`. Keep the window open.
3. In Nuvio open Settings → Media → Content & Discovery → Plugins and add `http://127.0.0.1:7001/manifest.json`.
4. Enable HungrySturdy Providers, open a title and select its stream list.

The first start installs dependencies. The server runs on this computer. For another device, configure a reachable HTTPS origin or a trusted LAN deployment and use that origin in the manifest URL.

## Stremio catalogs

For catalogs from a compatible Stremio addon, install the catalog addon separately. Add `http://127.0.0.1:7001/stremio/manifest.json` as a Stremio addon in your compatible player. The stream addon accepts IMDb and TMDB movie and series IDs. Catalogs using other IDs require an explicit metadata adapter. Keep any private configuration URL or token out of public repositories.

## Providers and availability

The first eight providers use the sibling JavaScript implementations. WatchDrama and KatDrama support series. The four Desi adapters are experimental and depend on live site layouts. On the latest test, MoviesDrive, Movies4u, MoviesHunt and Cinedoze returned no links for Inception. Search results alone do not establish that a playable source exists. WatchDrama currently supports season 1 only.

Title, year, IMDb identity and episode information are checked where available. A provider appears in the stream picker only when it returns a matching resolved URL. Mirror hosts can change or expire. Headers are retained for compatible players. A resolved URL does not confirm actual playback.

## Development

```sh
npm ci --ignore-scripts
npm run build
npm test
npm start
```

Use `npm run smoke` against the running server for live resolver checks. Set `TEST_TYPE=series`, `TEST_ID=1396`, `TEST_SEASON=1` and `TEST_EPISODE=1` for a series. Set `CHECK_PLAYBACK=1` for an HTTP probe. This does not verify video decoding in Nuvio.

Set `TMDB_API_KEY` to use your own TMDB metadata credentials. Otherwise TMDB metadata uses the public HungrySturdy addon and IMDb metadata uses Cinemeta. `PORT` changes the port. For hosting, set `PUBLIC_BASE_URL` to the HTTPS origin and `HOST` to the bind address. Public hosting needs appropriate rate limits and access controls.

## Sources

Adapted from [HungrySturdy Nuvio](https://github.com/techmind09/nuvio-hungrysturdy), [HungrySturdy CloudStream](https://github.com/techmind09/hungrysturdy) and [Desi](https://github.com/Faisal0786/Desi/). Provider availability depends on upstream sites. Review upstream licenses and use content you are authorized to access.
