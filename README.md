# Hungry Sturdy CloudStream Repository

Hungry Sturdy is a community CloudStream repository for Hindi, English, and regional entertainment. It brings the project’s provider modules into one place so a CloudStream user can add the repository once and keep its extensions together.

## Add the repository

In CloudStream, open **Settings → Extensions → Add repository** and paste this shortcut:

```text
https://raw.githubusercontent.com/techmind09/hungrysturdy/main/repo.json
```

The repository manifest is available at [repo.json](repo.json), and the generated plugin list is published from the [builds](https://github.com/techmind09/hungrysturdy/tree/builds) branch.

## What is included

- **MovieFox** for a broad movie and series catalogue with multilingual discovery.
- **Sflix** tools for film and series browsing.
- **GokuHD** and anime-focused providers.
- **K-Drama and regional drama** providers.
- Shared extractors and multi-source helpers used by the bundled extensions.

Provider availability depends on the upstream site and can change over time. Use the extensions only for content you are allowed to access, and report broken links through the repository issue tracker.

## Build locally

This is a Gradle-based CloudStream project. From the repository root, run:

```bash
./gradlew make
```

On Windows, use `gradlew.bat make`. The generated plugin artifacts and `plugins.json` are published by the repository build workflow.

## Project links

- [Source code](https://github.com/techmind09/hungrysturdy)
- [Issue tracker](https://github.com/techmind09/hungrysturdy/issues)
- [Repository manifest](https://raw.githubusercontent.com/techmind09/hungrysturdy/main/repo.json)

Hungry Sturdy is an independent community project and is not affiliated with CloudStream.
