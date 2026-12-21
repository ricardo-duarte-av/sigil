# Sigil

A Material 3 Expressive [Nostr](https://nostr.com) client for Android.

Every account gets a *sigil*: a shape and colour derived from its public key, which morphs into
a circle when you open the profile.

- **Design & roadmap:** [docs/DESIGN.md](docs/DESIGN.md)
- **Downloads:** [Releases](../../releases). Every push to `main` publishes a pre-release APK, and
  `vX.Y.Z` tags publish full releases.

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
