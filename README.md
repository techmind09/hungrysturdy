<div align="center">

<img src="./246481509.png" alt="Hungry Sturdy logo" width="136" />

# Hungry Sturdy

### A home for Hindi, regional and multilingual stories

**CloudStream extensions · Nuvio MovieFox scraper · Kotlin source**

[![Build](https://github.com/techmind09/hungrysturdy/actions/workflows/build.yml/badge.svg)](https://github.com/techmind09/hungrysturdy/actions/workflows/build.yml)
[![CloudStream](https://img.shields.io/badge/CloudStream-Extensions-6366f1?style=flat-square)](https://github.com/recloudstream/cloudstream)
[![Language](https://img.shields.io/badge/Language-Kotlin-7f52ff?style=flat-square)](./build.gradle.kts)
[![Community](https://img.shields.io/badge/Telegram-Community-229ED9?style=flat-square&logo=telegram&logoColor=white)](https://t.me/moviefoxchat)

[Install](#install-in-cloudstream) · [Explore plugins](#plugin-library) · [Nuvio](#nuvio) · [Developers](#for-developers) · [Support](#support)

</div>

---

## Plugin library

Five CloudStream extensions share one repository. Choose the catalog that matches your viewing preferences.

| Extension | Collection | Version |
| :--- | :--- | :---: |
| [**Anime Atlas**](./Anime) | Anime movies, series and cartoons in Hindi, English and other available languages | 12 |
| [**Big Boss Hub**](./Big%20Boss) | Indian reality shows and Hindi web series | 8 |
| [**KDrama Select**](./KDrama) | Hindi and Asian drama episodes and series | 12 |
| [**MovieFox Studio**](./MovieFox) | Movies and series with server controls, playback preferences and diagnostics | 34 |
| [**Multi2 Cinema**](./Multi2) | Hindi and English movies, web series and mixed catalogs | 7 |

Versions shown reflect the current source configuration. Check the [published plugin index](https://github.com/techmind09/hungrysturdy/blob/builds/plugins.json) for the latest available builds.

## Install in CloudStream

1. Open **CloudStream → Settings → Extensions**.
2. Select **Add repository** and paste the URL below.
3. Open **Hungry Birds Extensions** and install the plugins you want.

```text
https://raw.githubusercontent.com/techmind09/hungrysturdy/main/repo.json
```

[View repository manifest](./repo.json) · [Browse published builds](https://github.com/techmind09/hungrysturdy/tree/builds)

Already installed? Open Extensions and use **Update all** to check for newer versions.

## Inside MovieFox Studio

MovieFox brings discovery and source preferences into one settings panel.

- **Languages** — Filter available results by language.
- **Servers** — Manage enabled providers, order and supported domain overrides.
- **Playback** — Adjust quality preferences and result labels.
- **Appearance** — Personalize themes, posters and home sections.
- **Diagnostics** — Inspect provider health and logs when a source fails.

Availability varies by title, region and source. A successful build confirms compilation, and playback still depends on the host and provider.

## Nuvio

The repository also includes a separate MovieFox scraper for Nuvio.

1. Open **Nuvio → Settings → Media → Plugins**.
2. Enable plugin providers and add the repository URL.
3. Install the repository and enable MovieFox.

```text
https://raw.githubusercontent.com/techmind09/hungrysturdy/refs/heads/main/
```

[Manifest](./manifest.json) · [MovieFox scraper](./providers/moviefox.js)

## For developers

### Project layout

```text
Anime/       Anime extension
Big Boss/    Reality and series extension
KDrama/      Drama extension
MovieFox/    Movie and series extension
Multi2/      Mixed catalog extension
shared/      Shared Kotlin support components
providers/   Nuvio scraper
```

The [Gradle settings](./settings.gradle.kts) define the modules included in the build. GitHub Actions compiles the extensions and publishes artifacts to the `builds` branch.

### Build locally

Use JDK 17 and an Android SDK with compile SDK 36. Set `JAVA_HOME` and `ANDROID_HOME`, or configure `sdk.dir` in your local `local.properties`.

**Windows**

```powershell
.\gradlew.bat make
```

**Linux / macOS**

```bash
chmod +x gradlew
./gradlew make
```

[Build configuration](./build.gradle.kts) · [Workflow runs](https://github.com/techmind09/hungrysturdy/actions)

<details>
<summary><strong>Troubleshooting</strong></summary>

| Issue | First check |
| :--- | :--- |
| Repository missing | Use the raw `repo.json` URL above. |
| Plugin update missing | Check the latest workflow and published plugin index. |
| Settings do not open | Check the plugin and CloudStream versions. Android dialogs require an active Android activity, which desktop clients may not provide. |
| No playback links | Review language and quality filters, then try another available source. |
| Local build fails | Check the JDK, Android SDK and the first error in the Gradle output. |

</details>

## Support

Join the [Hungry Sturdy community on Telegram](https://t.me/moviefoxchat) for discussion and plugin help. For reproducible bugs, [open a GitHub issue](https://github.com/techmind09/hungrysturdy/issues/new) with the plugin version, app version, device and error message. Remove cookies, tokens and private data from logs.

Contributions are welcome. Describe the change and the checks you performed in your pull request.

---

<div align="center">

**Hungry Sturdy** · Built by the community

[Source](https://github.com/techmind09/hungrysturdy) · [Builds](https://github.com/techmind09/hungrysturdy/tree/builds) · [CloudStream](https://github.com/recloudstream/cloudstream)

Independent project. Use sources only for content you are authorized to access.

</div>


## HungrySturdy Nuvio provider pack

The [local provider pack](./nuvio-providers/README.md) contains 71 selectable Nuvio entries and a Stremio stream addon. It includes Eclipsia adapters and experimental ports from the linked CloudStream sources. See [source coverage](./nuvio-providers/source-coverage.md) for unported entries and limitations. A listed source may return no streams.

**PC manifest** [https://raw.githubusercontent.com/techmind09/hungrysturdy/main/nuvio-providers/clients/pc/manifest.json](https://raw.githubusercontent.com/techmind09/hungrysturdy/main/nuvio-providers/clients/pc/manifest.json)

**Mobile manifest** [https://raw.githubusercontent.com/techmind09/hungrysturdy/main/nuvio-providers/clients/mobile/manifest.json](https://raw.githubusercontent.com/techmind09/hungrysturdy/main/nuvio-providers/clients/mobile/manifest.json)

Run `nuvio-providers/start.cmd` for PC or `nuvio-providers/start-mobile.cmd` for mobile with Node.js 22 or newer. Keep the resolver running. The mobile manifest uses the current PC Wi-Fi address and requires the same reachable network. See the [setup guide](./nuvio-providers/README.md) if the address changes.
