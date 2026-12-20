# Nuvio installation links

**Streams** combines available results in one Nuvio entry. **Providers** lists individually selectable entries. Both use the same HTTPS resolver. Enabling both can duplicate results.

### PC · HungrySturdy Streams

```text
https://raw.githubusercontent.com/techmind09/hungrysturdy/main/nuvio-providers/clients/pc/streams/manifest.json
```

### PC · HungrySturdy Providers

```text
https://raw.githubusercontent.com/techmind09/hungrysturdy/main/nuvio-providers/clients/pc/manifest.json
```

### Mobile · HungrySturdy Streams

```text
https://raw.githubusercontent.com/techmind09/hungrysturdy/main/nuvio-providers/clients/mobile/streams/manifest.json
```

### Mobile · HungrySturdy Providers

```text
https://raw.githubusercontent.com/techmind09/hungrysturdy/main/nuvio-providers/clients/mobile/manifest.json
```

Paste URLs under Nuvio Settings → Media → Plugins. These hosted manifests work on PC and mobile without a local resolver once the HTTPS service is deployed. The first request may take time while the service wakes.

## Streaming Catalogs Plus

Install your configured Streaming Catalogs Plus URL separately under Nuvio Addons. It supplies catalogs and IMDb/TMDB identifiers. HungrySturdy Plugins look up available sources for those titles. Keep the configured URL private. Future releases and titles without matching sources can return no streams.

## Local fallback

Run `start.cmd` for PC or `start-mobile.cmd` for mobile. The mobile launcher prints a LAN manifest URL. Phone and PC must share a reachable network. The separate Stremio-compatible addon is at `http://127.0.0.1:7001/stremio/manifest.json` on PC or `http://<PC-LAN-IP>:7002/stremio/manifest.json` on mobile.
