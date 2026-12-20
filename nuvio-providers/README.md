# HungrySturdy Nuvio Providers

A local resolver with 71 individually selectable Nuvio provider entries and a Stremio-compatible stream addon. Provider availability varies by title, upstream site, region and network.

See [PC and mobile installation links](./CLIENTS.md) for separate hosted HungrySturdy Streams and HungrySturdy Providers manifests. The hosted resolver is served by the nuvio-hungrysturdy web service at `/hungrysturdy`.

## Windows setup

1. Install Node.js 22 or newer.
2. Open `start.cmd` and keep its window running.
3. In Nuvio open **Settings → Media → Content & Discovery → Plugins**.
4. Add `http://127.0.0.1:7001/manifest.json` and enable **HungrySturdy Providers**. Refresh or reinstall the manifest after updating the folder.
5. Open a title and choose a source. A listed provider can return no streams for a particular title.

The first start installs dependencies. For other devices, host the resolver at a reachable HTTPS origin and set `PUBLIC_BASE_URL` and `HOST` accordingly.

## Stremio

Install `http://127.0.0.1:7001/stremio/manifest.json` in the player. This stream addon works alongside compatible IMDb/TMDB catalogs. Catalogs using other identifiers require a metadata adapter. Keep private addon configuration URLs and tokens out of public repositories.

## Providers and matching

The pack includes the original HungrySturdy and Desi adapters, 52 Eclipsia JavaScript adapters, and experimental BollyFlix, Moviesmod, TopMovies, MultiMovies and TheMoviesFlix adapters. Eclipsia adaptations retain their source license and notices under `vendor/eclipsia`.

CloudStream's Kotlin/CS3 packages cannot be loaded directly by Nuvio. The linked repositories cover more services than are ported here. See [source coverage](./source-coverage.md) for the Phisher and CNCVerse inventories. Some adapters depend on changing site layouts or third-party hosts. Live TV, radio and utility plugins are outside this movie/series resolver.

Matching checks title and available year/IMDb information, and selects the requested season and episode where supported. Headers are retained for compatible players. A returned URL is not proof of playback. On the December 20 Inception test, Sflix, HDHub4u and multiple Eclipsia adapters returned links, while many others returned none.

## Development

```sh
npm ci --ignore-scripts
npm run build
npm test
npm start
```

Use `npm run smoke` with the server running for live checks. Set `TEST_TYPE=series`, `TEST_ID=1396`, `TEST_SEASON=1` and `TEST_EPISODE=1` for series. Set `CHECK_PLAYBACK=1` for an HTTP media probe. The probe does not verify decoding in Nuvio.

Set `TMDB_API_KEY` to use your own TMDB credentials. Otherwise TMDB metadata uses the public HungrySturdy addon and IMDb metadata uses Cinemeta. `PORT` changes the port. Public hosting needs appropriate rate limits and access controls.

## Sources

- [HungrySturdy Nuvio](https://github.com/techmind09/nuvio-hungrysturdy) and [Desi](https://github.com/Faisal0786/Desi/)
- [Phisher CloudStream](https://github.com/phisher98/cloudstream-extensions-phisher), [Raghav](https://github.com/KSHITIJ8473/raghav), [CNCVerse](https://github.com/NivinCNC/CNCVerse-Cloud-Stream-Extension)
- [Indflix](https://github.com/dipender98/Indflix), [Eclipsia](https://codefloe.com/eclipsia/cloudstream), [CSX](https://github.com/SaurabhKaperwan/CSX/)

Use content you are authorized to access. Review upstream licenses before redistribution.

\n