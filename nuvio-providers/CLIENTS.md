# Nuvio installation links

**Streams** combines available results in one Nuvio entry. **Providers** lists individually selectable entries. Both use the same HTTPS resolver. Enabling both can duplicate results.

For mobile speed, enable HungrySturdy Streams and disable HungrySturdy Providers. The first request collects results for up to 18 seconds. Other searches continue on the hosted server, and refreshing a title can reveal additional results. Individual providers remain available when you need to select one explicitly. Availability depends on the title and upstream services.

Eclipsia sources have a separate worker queue. A source selected individually receives priority over queued background searches. A source may still return no streams when its upstream site is unavailable or has no matching title.

### PC · HungrySturdy Streams

```text
https://raw.githubusercontent.com/techmind09/nuvio-hungrysturdy/main/nuvio-providers/clients/pc/streams/manifest.json
```

### PC · HungrySturdy Providers

```text
https://raw.githubusercontent.com/techmind09/nuvio-hungrysturdy/main/nuvio-providers/clients/pc/manifest.json
```

### Mobile · HungrySturdy Streams

```text
https://raw.githubusercontent.com/techmind09/nuvio-hungrysturdy/main/nuvio-providers/clients/mobile/streams/manifest.json
```

### Mobile · HungrySturdy Providers

```text
https://raw.githubusercontent.com/techmind09/nuvio-hungrysturdy/main/nuvio-providers/clients/mobile/manifest.json
```

Paste URLs under Nuvio Settings → Media → Plugins. These hosted manifests work on PC and mobile without a local resolver once the HTTPS service is deployed. The first request may take time while the service wakes.

Streams combines available results. Providers exposes the 71 sources individually.
Availability depends on the title and the upstream site. For a live diagnostic,
run `npm run smoke:all` in this folder after installing dependencies. Set
`TEST_ID` to a movie TMDB or IMDb ID to test another title. An empty result
can mean the source has no matching title.

## Streaming Catalogs Plus

Install your configured Streaming Catalogs Plus URL separately under Nuvio Addons. It supplies catalogs and IMDb/TMDB identifiers. HungrySturdy Plugins look up available sources for those titles. Keep the configured URL private. Future releases and titles without matching sources can return no streams.

## Local fallback

Run `start.cmd` for PC or `start-mobile.cmd` for mobile. The mobile launcher prints a LAN manifest URL. Phone and PC must share a reachable network. The separate Stremio-compatible addon is at `http://127.0.0.1:7001/stremio/manifest.json` on PC or `http://<PC-LAN-IP>:7002/stremio/manifest.json` on mobile.
