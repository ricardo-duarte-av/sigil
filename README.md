# Sigil

A Material 3 Expressive [Nostr](https://nostr.com) client for Android.

Every account gets a *sigil*: a shape and colour derived from its public key, which morphs into
a circle when you open the profile.

- **Design & roadmap:** [docs/DESIGN.md](docs/DESIGN.md)
- **Downloads:** [Releases](../../releases). Every push to `main` publishes a pre-release APK, and
  `vX.Y.Z` tags publish full releases.

## Screenshots

| Home | Thread | Notifications | Profile |
| :---: | :---: | :---: | :---: |
| <img src="screenshots/light/02-home.png" width="160"> | <img src="screenshots/light/03-thread.png" width="160"> | <img src="screenshots/light/05-notifications.png" width="160"> | <img src="screenshots/light/06-profile.png" width="160"> |
| <img src="screenshots/dark/02-home.png" width="160"> | <img src="screenshots/dark/03-thread.png" width="160"> | <img src="screenshots/dark/05-notifications.png" width="160"> | <img src="screenshots/dark/06-profile.png" width="160"> |

The [Screenshots workflow](.github/workflows/screenshots.yml) regenerates them on an Android 17
emulator, browsing read-only as the `SCREENSHOT_NPUB` repository variable, and commits them to
`screenshots/`: `gh workflow run screenshots.yml --ref main`.

## Build

Requires JDK 21 and the Android SDK with `platforms;android-37.2`.

```sh
./gradlew :app:assembleDebug           # debug APK
./gradlew testDebugUnitTest            # unit + Robolectric tests
./gradlew recordRoborazziDebug         # re-record screenshot goldens
scripts/check.sh --fix                 # ktlint + detekt without Gradle, before pushing
```

## Releasing

1. Bump `sigil.versionName` and `sigil.versionCode` in `gradle.properties` and commit to `main`.
2. Tag the commit with `vX.Y.Z`, matching the version name, and push the tag. CI checks that the
   two match and publishes the GitHub Release.

Signing secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
Without them, the release APK is built unsigned.

## Stack

Kotlin, Jetpack Compose with the latest Material3 alphas, Navigation 3, Hilt and
[Quartz](https://github.com/vitorpamplona/amethyst/tree/main/quartz) for the Nostr protocol.
