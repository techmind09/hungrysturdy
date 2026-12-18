<div align="center">


<img src="./246481509.png" alt="Hungry Sturdy project logo" width="144" />

# Hungry Sturdy

### Different stories. Familiar languages. One repository.

A community collection of CloudStream extensions for Hindi, English and regional entertainment.

[![Build](https://github.com/techmind09/hungrysturdy/actions/workflows/build.yml/badge.svg)](https://github.com/techmind09/hungrysturdy/actions/workflows/build.yml)
[![CloudStream](https://img.shields.io/badge/Made_for-CloudStream-6366f1?style=flat-square)](https://github.com/recloudstream/cloudstream)
[![Kotlin](https://img.shields.io/badge/Written_in-Kotlin-a855f7?style=flat-square)](https://github.com/techmind09/hungrysturdy/search?l=kotlin)
[![Repository manifest](https://img.shields.io/badge/Repository-Add_to_CloudStream-f59e0b?style=flat-square)](https://raw.githubusercontent.com/techmind09/hungrysturdy/main/repo.json)

[Get started](#get-started) · [Meet the extensions](#meet-the-extensions) · [MovieFox spotlight](#moviefox-spotlight) · [Build locally](#build-locally) · [Report an issue](https://github.com/techmind09/hungrysturdy/issues)

</div>

---

## Your next watch starts here

A movie night, an anime catch-up, or one more drama episode—Hungry Sturdy brings the project's providers together in a single CloudStream repository. Add it once, then install the extensions that fit what you watch.

## Get started

1. Open **CloudStream → Settings → Extensions → Add repository**.
2. Paste the repository URL below and add it.
3. Open the added repository and install your preferred extensions.

```text
https://raw.githubusercontent.com/techmind09/hungrysturdy/main/repo.json
```

**Already installed?** Check for extension updates in CloudStream's Extensions screen.

The repository entry comes from [repo.json](./repo.json). Published extension metadata is available in [plugins.json on the builds branch](https://github.com/techmind09/hungrysturdy/blob/builds/plugins.json).

## Meet the extensions

| Module | What you will find |
| :--- | :--- |
| [MovieFox](./MovieFox) | Movie and series discovery with language filters, multiple provider backends and configurable playback-link preferences. |
| [Anime](./Anime) | The GokuHD provider and anime-focused sources for movies, series and cartoons. |
| [KDrama](./KDrama) | HindiDrama and WatchDrama providers for drama discovery. |
| [Big Boss](./Big%20Boss) | A series-focused extension with Hindi and other-language support. |

These four modules are enabled in the current [Gradle settings](./settings.gradle.kts). Additional provider source collections live in [Multi](./Multi) and [Multi2](./Multi2); they are not currently included in the main branch's build configuration.

## MovieFox spotlight

**Find a title. Tune your sources. Make the results yours.**

MovieFox combines movie and series discovery with a detailed settings panel:

- **Language choices:** Hindi, English, South Indian languages, Asian languages and more.
- **Source controls:** Enable providers, arrange their order and configure supported domain overrides.
- **Link preferences:** Choose quality ranges, hide CAM/TS results, and adjust language and technical labels.
- **Personal touches:** Poster styles, themes and home-section ordering.
- **Troubleshooting tools:** Provider health information, recent search statistics and diagnostic logs.

Available results depend on the source and the selected settings. A returned link or a successful build does not guarantee playback on every device.

## From source to extension

```text
Kotlin provider code
        ↓
Gradle build
        ↓
.cs3 extensions + plugin metadata
        ↓
builds branch → CloudStream
```

The [build workflow](./.github/workflows/build.yml) builds and publishes extension artifacts. Use [GitHub Actions](https://github.com/techmind09/hungrysturdy/actions) to check the latest run and the [builds branch](https://github.com/techmind09/hungrysturdy/tree/builds) to inspect published files.

## Build locally

You will need Git, a JDK compatible with the configured Gradle and Android plugins, and an Android SDK containing the project's compile SDK. The current configuration uses **JDK 17** in CI and **compile SDK 36**.

Clone the repository:

```bash
git clone https://github.com/techmind09/hungrysturdy.git
cd hungrysturdy
```

Set `JAVA_HOME` to your JDK and configure your Android SDK through `ANDROID_HOME` or `sdk.dir` in a local `local.properties` file.

**Linux / macOS**

```bash
chmod +x gradlew
./gradlew make
```

**Windows PowerShell**

```powershell
.\gradlew.bat make
```

Use the checked-in Gradle wrapper so the Gradle version matches the repository. Build requirements are defined in [build.gradle.kts](./build.gradle.kts) and [gradle-wrapper.properties](./gradle/wrapper/gradle-wrapper.properties).

## Something not working?

| Symptom | A useful first check |
| :--- | :--- |
| Repository does not appear | Confirm you pasted the raw `repo.json` URL above. |
| An extension is missing or outdated | Check the latest Actions run and published plugin list. |
| A title has no playback links | Check enabled providers and language/quality filters; try another source. |
| A link loads but playback fails | Note the device, player, selected source and exact error. |
| Local build cannot find Java or Android SDK | Check `JAVA_HOME`, `ANDROID_HOME` and `local.properties`. |

[Open an issue](https://github.com/techmind09/hungrysturdy/issues/new) with the extension name/version, CloudStream version, device/Android version, steps to reproduce and any relevant error. Remove cookies, tokens and other private information from logs before sharing.

## Contribute a better watch

Provider fixes, clearer diagnostics and documentation improvements are welcome. Keep changes focused, explain the behavior they change, and include what you tested when opening a pull request.

Hungry Sturdy is an independent community project and is not affiliated with CloudStream. Provider availability can change. Use extensions only for content you are allowed to access.

---

<div align="center">

**Hungry for stories. Sturdy by community.**

[Source](https://github.com/techmind09/hungrysturdy) · [Builds](https://github.com/techmind09/hungrysturdy/tree/builds) · [Issues](https://github.com/techmind09/hungrysturdy/issues) · [CloudStream](https://github.com/recloudstream/cloudstream)

</div>


## Nuvio plugin repository

Hungry Sturdy also publishes a Nuvio-compatible MovieFox scraper. Nuvio reads the repository manifest from the raw repository root.

### Install in Nuvio

1. Open **Nuvio → Settings → Media → Plugins**.
2. Enable **plugin providers globally**.
3. Add this repository URL:

   https://raw.githubusercontent.com/techmind09/hungrysturdy/refs/heads/main/

4. Install the repository and enable **MovieFox** under Providers.

### Available plugins

| Plugin | Platform | Description |
| :--- | :--- | :--- |
| **MovieFox** | Nuvio scraper | Movie and TV streams through the Hungry Sturdy MovieFox deployment. |
| **MovieFox** | CloudStream extension | Movie and series discovery with language filters, provider controls and playback preferences. |
| **Anime** | CloudStream extension | Anime and cartoon sources, including GokuHD. |
| **KDrama** | CloudStream extension | HindiDrama and WatchDrama sources for drama discovery. |
| **Big Boss** | CloudStream extension | Series-focused Hindi and regional sources. |
| **Multi / Multi2** | CloudStream source collections | Additional provider collections kept for development and reuse. |

Nuvio files: [manifest.json](./manifest.json) · [MovieFox provider](./providers/moviefox.js)

The Nuvio scraper uses a Promise-based getStreams function and returns normalized stream objects. Provider availability depends on the upstream source, title, region and source health.
