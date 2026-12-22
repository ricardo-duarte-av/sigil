# Sigil — design & implementation proposal

Status: **proposal — decisions recorded in §7** · 2026-12-21

Sigil is a Material 3 Expressive Nostr client for Android, written in Kotlin with Jetpack Compose.

---

## 1. Goals and non-goals

**Goals**
- A social client for reading, posting, replying, reacting and messaging, with full Material 3 Expressive design.
- Works well with a small, known relay set (the two self-hosted relays) and also with the public network through the outbox model.
- Never keep a plaintext private key. Prefer external signers, and offer a built-in key only as an opt-in for people who have none (§3.5).
- Every push builds and releases an APK. Version tags also go to Google Play.

**Non-goals for v1**
- Long-form editing (NIP-23), marketplaces, live streams, communities/groups (NIP-29/72).
- Lightning wallet. Zaps (NIP-57/NIP-47) come in v1.x.

---

## 2. Protocol scope (NIPs)

Sources: [nostr-protocol/nips](https://github.com/nostr-protocol/nips).

| Tier | NIP | Purpose in Sigil |
|---|---|---|
| **Core (MVP)** | 01 | Events, filters, `REQ`/`EVENT`/`EOSE`/`CLOSE`/`OK`/`NOTICE`/`CLOSED` |
| | 02 | Follow list (kind 3) |
| | 05 | `name@domain` verification badge |
| | 10 | Reply threading (`e` tags with `root`/`reply` markers) |
| | 11 | Relay info document: name, limits, supported NIPs, shown on the relay screen |
| | 18 | Reposts (kind 6/16) |
| | 19 / 21 | `npub`/`note`/`nevent`/`nprofile`/`naddr`, plus `nostr:` deep links |
| | 25 | Reactions (kind 7) |
| | 27 | Inline mentions rendering |
| | 42 | Relay AUTH, needed if the self-hosted relays are private/whitelisted |
| | 65 | Relay list (kind 10002), outbox/inbox routing |
| **Keys & signing** | 55 | Android signer apps (e.g. Amber) via Intents / ContentProvider — **default login** |
| | 46 | Remote signer / bunker (`bunker://`, `nostrconnect://`) |
| | 49 | Encrypted `ncryptsec` key import/export |
| **Messaging** | 44 | Versioned encryption (ChaCha20 + HMAC-SHA256) |
| | 59 | Gift wrap / seal |
| | 17 | Private DMs (kind 14 inside gift wraps, kind 10050 DM relay list). NIP-04 is read-only legacy |
| **Media** | 92 / 94 | `imeta` tags (dimensions, blurhash, alt text) |
| | Blossom (BUD-01/02) | Image/video upload to a Blossom server, optionally the user's own |
| **Moderation** | 09 | Delete requests |
| | 36 | Content warnings (blur + reveal) |
| | 51 | Mute list (10000), bookmarks (10003) |
| | 50 | Search, against relays that advertise it in NIP-11 |
| **Beyond the MVP** | 57 / 47 | Zaps through a Nostr Wallet Connect wallet |
| | 22 / 23 / 29 / 72 | Comments, long-form articles, relay-based groups, moderated communities |
| | 30 / 38 / 52 / 53 / 58 | Custom emoji, statuses, calendar events, live streams with chat, badges |
| | 56 / 68 / 71 / 84 / 88 / 94 | Reports, picture and video posts, highlights, polls, file metadata |
| | 89 / 90 | Custom feeds from content-discovery services |

### Relay strategy
Default relays do three different jobs, and each gets a different set:

| Role | Purpose | Relays |
|---|---|---|
| **Indexers** (discovery) | Find a user's kind 0/3/10002 on first login and resolve unknown pubkeys. Invisible to the user | `wss://purplepag.es`, `wss://relay.damus.io`, `wss://nos.lol`, `wss://relay.primal.net` |
| **Existing account** | Nothing. As soon as the user's NIP-65 list (kind 10002) is found, it drives all reads and writes | The user's own |
| **New account starter set** | Where a brand-new user's first posts go. Shown as a **relay picker** at signup, with 3–4 popular relays pre-checked | Popular public relays. The self-hosted strfry relays are listed as an option, unchecked |

- **The self-hosted relays are not the app's defaults.** They are the owner's *home relays*: they appear in the owner's own NIP-65 list, so the outbox model routes to them automatically, and they serve as backup/mirror for that account. Making a personal relay every user's default would cost reach (new users' posts would be invisible), create a single point of failure, bring spam, moderation and legal burden, and erode community trust.
- **Default lists are not hardcoded forever.** They ship as an in-app JSON default and can later be overridden by a small remote config (e.g. a file in this repo or a NIP-51 relay set). A dead relay is then swapped out without an app release.
- **Outbox model (NIP-65):** to read someone, fetch their kind-10002 list and query *their* write relays. Publish to the user's own write relays plus the read relays of anyone mentioned. A relay-selection step picks the smallest set of relays that covers the follow list, capped at N connections.
- **Relay health:** per-relay stats (connect success, latency, `OK` failure rate) are stored locally. Unhealthy relays are deprioritised in selection and flagged on the relay settings screen.
- **Relay software: strfry** on both servers. The two relays mirror each other through `strfry sync` / `strfry router`, using NIP-77 negentropy. The client only needs NIP-01. NIP-11 is used by the relay screen, and NIP-50 search is used only if a search plugin is added.

---

## 3. Architecture

### 3.1 Protocol library decision

| Option | Pros | Cons |
|---|---|---|
| **Quartz** (`com.vitorpamplona.quartz`, Maven Central, MIT) | Kotlin/KMP, with only a small native secp256k1. Battle-tested in Amethyst. Already has NIP-44/59/17/46/55/49 and secp256k1-kmp | Large API surface. Follows Amethyst's design choices |
| rust-nostr `nostr-sdk` (UniFFI bindings) | Complete, includes its own relay pool and DB | Native `.so` per ABI (~10+ MB). Foreign-language debugging. Less idiomatic coroutines |
| Write our own | Full control | Crypto (Schnorr, NIP-44) is easy to get wrong. Months of work |

**Decision:** use Quartz (`com.vitorpamplona.quartz`) for **event model, crypto and signing** only, and write **our own relay pool and event store**. The pool and store are where client behaviour and UX live, and owning them keeps the outbox model, backpressure and caching under our control. Quartz is wrapped behind a thin `:core:nostr` facade so it can be replaced.

### 3.2 Modules

```
:app                      – Application, DI graph, navigation host, theme entry
:core:designsystem        – SigilTheme (MaterialExpressiveTheme), shapes, motion, components
:core:nostr               – facade over Quartz: Event, Filter, Signer, Nip19, Nip44
:core:relay               – RelayPool, RelayConnection (OkHttp WS), SubscriptionManager, OutboxRouter
:core:data                – Room event store, repositories, sync, WorkManager jobs
:core:signer              – Nip55Signer (Amber), Nip46Signer (bunker), LocalSigner (Keystore)
:feature:onboarding       – login / create key / pick signer
:feature:feed             – home, global, lists
:feature:thread           – note detail + replies
:feature:profile          – profile, follows, edit
:feature:compose          – composer, media upload
:feature:messages         – NIP-17 inbox and conversation
:feature:notifications    – mentions, replies, reactions, reposts
:feature:settings         – relays (NIP-11 view), keys, appearance, mute
```

Build: Gradle version catalog, convention plugins in `build-logic/`, Kotlin 2.x with K2, AGP latest stable.

### 3.3 Stack
- **UI: bleeding edge, on purpose.** Track the **latest alpha** of `androidx.compose.material3` (**1.6.0-alpha** line at the time of writing; 1.5.0 is the stable baseline). Use the matching alpha of `compose-ui`/`foundation`/`animation`, plus the latest alpha of `material3-adaptive`, `material3-adaptive-navigation-suite` and Navigation 3.
  - Use the alpha **Compose BOM**, or pin versions explicitly in the catalog when the BOM lags. `@OptIn(ExperimentalMaterial3ExpressiveApi::class)` is allowed project-wide through compiler args (`-opt-in=...`).
  - **Renovate** (preferred over Dependabot) opens PRs for new `androidx.compose*` alphas automatically, and CI catches API breaks before merge.
  - Every new expressive component is wrapped in a `:core:designsystem` wrapper (`SigilButtonGroup`, `SigilToolbar`, …). Alpha API churn then lands in one module instead of every feature.
  - Risk accepted: alpha APIs rename and break between drops. That is cheap to absorb with the wrappers and CI on every push.
- **State:** MVI-style `ViewModel` exposing `StateFlow<UiState>`, with one-shot effects through `Channel`.
- **DI:** Hilt (or Koin if you prefer no annotation processing).
- **Networking:** OkHttp WebSockets, kotlinx.serialization.
- **Storage:** Room (events, tags index, profiles, relay stats), DataStore (prefs), Tink + Android Keystore for the optional local key.
- **Images:** Coil 3 (blurhash placeholders from `imeta`, animated GIF/WebP).
- **Background:** WorkManager for the outbox publish queue (retries while offline), plus a foreground-less periodic sync for notification polling. A UnifiedPush/NIP-XX push bridge can come later; v1 has no FCM dependency, so it stays degoogled-friendly.

### 3.4 Data flow

```
 UI (Compose) ──intent──▶ ViewModel ──▶ Repository ──▶ Room (single source of truth) ──Flow──▶ UI
                                            │
                                            └──▶ SubscriptionManager ──▶ RelayPool ──▶ relays
                                                       ▲                    │
                                     verify sig + dedupe (Dispatchers.Default) ◀── EVENT
```
- **Offline-first:** the UI only observes Room. Relay events are verified, deduped by id and handled for replaceable/parameterised-replaceable kinds, then upserted.
- **Subscription manager:** merges filters from all visible screens, closes subscriptions on `EOSE` + leave, uses `since` cursors per relay, and respects NIP-11 `max_subscriptions`/`max_filters`.
- **Feed pagination:** Paging 3 over Room, with a `RemoteMediator` that issues `until`-bounded `REQ`s.
- **Cache pruning:** an LRU by `created_at`. Own events, follows' profiles and DMs are never pruned.

### 3.5 Security
- **Default login via NIP-55 (Amber)** or a **NIP-46 bunker**, so the app never sees the nsec. Sigil spends its life parsing untrusted content (notes, images, links, DMs). Keeping the key in another app's sandbox means a bug in that code can't reach it.
- **Optional built-in key** (`Signer.Local`), for people without a signer app. It is never the default.
  - **Onboarding:** "Use a signer app" stays the first, recommended button. "Create a new account" and "Use an existing key (nsec / ncryptsec)" are secondary choices. Both explain that a signer app is safer and that the key can be moved there later.
  - **Storage:** the nsec is encrypted with AES-GCM under a non-exportable Android Keystore key (StrongBox when available). The ciphertext lives in a DataStore file excluded from cloud backup and device transfer (`dataExtractionRules`). It is never logged and never kept in memory longer than one signature needs. Signing uses Quartz's `NostrSignerInternal` behind the same `Signer` interface as the external signer.
  - **Optional unlock:** a setting makes the Keystore key user-auth-bound (biometric or device credential), so every signing session needs the user.
  - **Backup:** export only as `ncryptsec` (NIP-49, scrypt + XChaCha20-Poly1305) under a user password, with `FLAG_SECURE` on that screen. The raw nsec is shown only after the user confirms, also under `FLAG_SECURE`.
  - **Move to a signer app:** export the key to Amber (or paste the `ncryptsec` there), sign in with Amber, then delete the key from Sigil. This is the recommended path, and the app suggests it once the user has settled in.
  - **Sign out:** deletes the ciphertext and the Keystore key, after warning that the key is gone unless it was backed up.
- `android:allowBackup=false` for key material, `FLAG_SECURE` on key screens, and no logging of event content in release builds.
- Network security config: cleartext `ws://` is allowed only for user-added LAN relays, behind an explicit toggle.

---

## 4. Material 3 Expressive design

Sources: [m3.material.io](https://m3.material.io), [Compose Material 3 releases](https://developer.android.com/jetpack/androidx/releases/compose-material3).

> **Policy:** we ship the newest expressive APIs as soon as they show up in a Material3 alpha. When the spec has a component Compose hasn't shipped yet, we build it in `:core:designsystem` and swap in the official one when it lands.

### 4.1 Theme
- `MaterialExpressiveTheme(colorScheme, motionScheme = MotionScheme.expressive(), shapes, typography)`.
- **Color:** dynamic color (Android 12+), with a hand-tuned brand scheme as fallback: a deep violet/indigo "sigil" seed with a warm accent. Light, dark and **AMOLED-black** variants, plus a contrast-level setting (standard/medium/high).
- **Typography:** emphasized styles (`displayLargeEmphasized`, `titleMediumEmphasized`, …) for display names, headers and counts. Body text stays regular for readability.
- **Motion:** spring-based `MotionScheme.expressive()` everywhere. Spatial springs for layout, effects springs for colour/alpha. No fixed-duration tweens.

### 4.2 The "sigil" identity idea
Each pubkey gets a **deterministic avatar frame** chosen from `MaterialShapes` (Cookie9, Clover, Sunny, Pentagon, Gem…) by hashing the pubkey. Avatars are clipped to the shape, and the frame **morphs** (`Morph`) into a circle on press and when the profile opens through a shared-element transition. Users without a picture get the shape filled with a pubkey-derived tonal colour. This gives every account a recognisable glyph — its sigil — and showcases expressive shape morphing.

### 4.3 Screen layout & components

| Area | Expressive treatment |
|---|---|
| **App shell** | `NavigationSuiteScaffold`: short **flexible navigation bar** on phones, **expanded/collapsed navigation rail** on foldables and tablets. Destinations: Home · Explore · Messages · Notifications · Profile |
| **Home feed** | `LargeFlexibleTopAppBar` that collapses on scroll. A **`HorizontalFloatingToolbar`** with an embedded FAB ("Compose") that hides on scroll down and springs back up. Feed switching (Following / Global / Lists) uses a **connected `ButtonGroup`** with toggle buttons |
| **Note card** | Tonal container with grouped corner radii. The action row is a **`ButtonGroup`** (reply, repost, react, zap) where the pressed button widens and its neighbours compress. Counts animate with springs |
| **Loading** | **`LoadingIndicator`** (morphing shapes) for pull-to-refresh and the first load. **Wavy `LinearProgressIndicator`** for uploads and publish progress |
| **Compose** | Full-screen sheet. A **`SplitButton`**: primary "Post", secondary menu with "Post to specific relays…", "Add content warning", "Save draft" |
| **Thread** | Vertical connector lines. The focused note uses emphasized typography and a larger shape radius |
| **Profile** | Hero banner with parallax, the sigil-shaped avatar, NIP-05 badge, follow **toggle button** that morphs shape between states |
| **Messages** | Conversation bubbles with shape grouping (first/middle/last radii). Inbox uses `ListDetailPaneScaffold` (two panes on large screens) |
| **Settings → Relays** | Per relay: connection-state chip, latency, NIP-11 info, read/write `Switch`es with icons. A FAB menu (**`FloatingActionButtonMenu`**) to add a relay, import from NIP-65 or paste a URL |
| **Long-press menus** | Expressive vertical menus with grouped sections |

### 4.4 Platform polish
- Edge-to-edge, predictive back with custom spring animations, shared-element transitions (note → thread, avatar → profile).
- Adaptive: list-detail on ≥600dp, supporting pane for thread context on ≥840dp.
- Accessibility: 48dp targets, TalkBack labels on all action buttons, dynamic type tested at 200%, reduced-motion setting that swaps to `MotionScheme.standard()`.

---

## 5. CI/CD (GitHub Actions)

The workflow follows the pattern already proven in `xmuks` (and `jellymusic`): one `ci.yml`, with one machine and one compile for check → test → assemble.

### 5.1 Workflow: `.github/workflows/ci.yml`

| Trigger | Jobs |
|---|---|
| Push to any branch, or a PR | `build`: spotless/ktlint + detekt + lint + warning-free compile, unit + Roborazzi screenshot tests, assemble debug/release APK + AAB, upload artifacts |
| Push to **`main`** | + `prerelease`: GitHub **pre-release** `build-<run_number>` with the APKs attached. It is marked pre-release, so it never shadows a real version. Old `build-*` pre-releases are pruned so only the last 10 remain |
| Tag **`vX.Y.Z`** | + `verify-tag` (the tag must equal `sigil.versionName` in `gradle.properties`) → `release` (GitHub Release, APKs named `sigil-vX.Y.Z-{release,debug}.apk`, notes from `scripts/release-notes.sh`) |

Details carried over from xmuks:
- **Concurrency** is keyed by commit SHA, and only tag runs cancel (`cancel-in-progress: ${{ github.ref_type == 'tag' }}`). A release run is never killed by its branch twin.
- **Versioning** lives in `gradle.properties`: `sigil.versionName` and `sigil.versionCode`. A release is a commit that bumps both, followed by the `v*` tag. Pre-release builds from `main` use the same versionCode and add `-build.<run>` to the name. They are not uploaded to Play, so the code cannot collide.
- **Android SDK** comes from the composite action `.github/actions/android-sdk`: a recent cmdline-tools build that can see API 37.x, cached.
- **Google Play is deferred.** The AAB is still built and kept as a CI artifact, so adding the `play` job later is a copy of xmuks' job: `r0adkll/upload-google-play@v1`, internal track, `status: completed`. Gradle Play Publisher is not used because it is incompatible with AGP 9.
- **Signing:** the release is unsigned (with a warning) when the secrets are missing, so forks and PRs still build.
- The release jobs only run when `github.repository_owner == 'ricardo-duarte-av'`.

### 5.2 Required secrets
The names match the other apps, so the setup is the same:
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Later, for Play: `PLAY_SERVICE_ACCOUNT_JSON_BASE64`.

### 5.3 Later: Play Store one-time manual steps (cannot be automated)
1. Create `pt.aguiarvieira.sigil` in the Play Console and **upload the first AAB by hand** (from the CI artifact). The Play API refuses uploads for an app with no release.
2. Give the existing service account release rights on the new app.
3. Complete the store listing, data-safety form and content rating. Nostr is user-generated content, so Play policy requires report/mute. NIP-56 reports + the NIP-51 mute list cover it.

---

## 6. Roadmap

| Milestone | Scope |
|---|---|
| **M0 – Skeleton** | Gradle modules, theme, nav shell, CI pipeline green, empty signed APK released |
| **M1 – Read** | Relay pool, Room store, login with npub (read-only) / Amber / bunker, home feed, profiles, threads |
| **M2 – Write** | Compose, reply, react, repost, follow/unfollow, publish queue, NIP-65 outbox |
| **M2b – Keys & relays** | NIP-42 AUTH, NIP-65 relay list editor, optional built-in key (create / import / NIP-49 backup / move to signer, §3.5), NIP-46 bunker login |
| **M3 – Messages** ✅ | NIP-17 DMs (NIP-44/59) with kind-10050 inbox lists, notifications tab with unread badge, periodic background sync (WorkManager) with system notifications |
| **M4 – Media & polish** ✅ | Blossom upload, imeta/blurhash, content warnings, mute, search, sigil-shape morph transitions, tablet layouts; plus a profile editor |
| **M5 – Gaps** ✅ | NIP-05 verification, zaps (NIP-57 + NWC), deletion (NIP-09), bookmarks, followed hashtags, followers/following, quote cards, link previews, private mutes, alt text, settings, live notifications, pt-PT |
| **M6 – Breadth** ✅ | Lists, long-form read and write, polls, highlights, groups (NIP-29), communities (NIP-72), reports, shares and web links, drafts, translation, live streams with chat, picture and video posts, statuses, calendar events, badges, follow packs, private bookmarks, files and reactions in private messages, custom feeds (NIP-90) |
| **v1.0** | Tagged GitHub release. Play internal track once Play is enabled |
| **v1.x** | UnifiedPush |

---

## 7. Decisions (2026-12-21)
1. **Release number** = git tag `vX.Y.Z`. The tag must match `sigil.versionName`.
2. **Application ID** = `pt.aguiarvieira.sigil`, minSdk 28, target/compile SDK 37.
3. **GitHub pre-releases** come only from pushes to `main`. Other branches and PRs build and test without releasing.
4. **Distribution = GitHub Releases only for now.** Play comes later, on the internal track, published live (`status: completed`).
5. **Relays are public.** Onboarding needs no NIP-42 whitelist step. NIP-42 AUTH is still supported for any relay that asks for it.
6. **Relay software = strfry** on both servers, synced through negentropy (NIP-77).
7. **Protocol library = Quartz.** It is Kotlin, with only a small native secp256k1 library (no multi-MB UniFFI binary), proven in Amethyst, and already covers NIP-44/59/17/46/55/49. rust-nostr's main advantages, its built-in pool and DB, are the parts we write ourselves.
8. **Default relays** = well-known public indexers and starter relays, not the self-hosted ones. The self-hosted strfry relays are the owner's home relays, set through the owner's NIP-65 list (see §2, Relay strategy).
9. **Signing key** = a dedicated Sigil keystore (RSA 4096, alias `sigil`), kept outside git in `signing/` and backed up by the owner. CI gets it from secrets. When Play is enabled, upload **this** key to Play App Signing as the app signing key, rather than letting Play generate one. GitHub APKs and Play installs then share one signature and can update each other.
10. **Built-in key = optional, never the default.** External signers (NIP-55, later NIP-46) stay the recommended path. A built-in Keystore-encrypted key is offered so new users can start without installing a second app. It comes with NIP-49 backup and a "move to signer app" path (§3.5). This replaces the earlier rule that Sigil never stores a private key.
11. **Private messages = NIP-17 for sending.** Legacy NIP-04 DMs (kind 4) are read, so old conversations show up, but never sent: they leak who talks to whom. Opened messages are stored in the clear in the app's private database and deleted on sign-out. Gift wraps go to each recipient's kind-10050 inbox, falling back to their NIP-65 read relays when they have none.
12. **Background work = WorkManager, no push service.** A periodic sync (~15 min) fetches messages and notifications. A built-in key or a bunker decrypts in the background. A signer app opens messages in the background only when the user told it to remember Sigil's decrypt permission (it answers through its content provider, without UI). Anything else waits for Sigil to be on screen, because signer apps can only prompt from the foreground; until then those messages are announced without content. Real push (UnifiedPush) stays in v1.x.
13. **Media uploads = Blossom (BUD-01/02/03).** Uploads go to the servers in the account's kind-10063 list, then to public defaults (blossom.primal.net, blossom.band, nostr.download), each tried in turn with one signed kind-24242 authorization. Photos are decoded, scaled to at most 2048 px and re-encoded before they leave the phone, so no EXIF (location, camera) is published; GIFs and videos go unchanged. Notes carry NIP-92 `imeta` (dimensions, blurhash, hash, type) for every upload still in the text.
14. **Mute = the NIP-51 kind-10000 list, public part.** Muted people, hashtags, words and threads hide from the home and global feeds, threads (except the note opened) and notifications. Edits start from the newest list on the relays and keep the encrypted private part other clients wrote, unread for now.
15. **Search = NIP-50 on dedicated search relays** (search.nos.today, relay.ditto.pub, nostr.wine), `#hashtag` through `t` tags on the starter relays, and direct opens for npub/nprofile/note/nevent and NIP-05 addresses. Cached profiles match at once while the relays answer. It lives in the Explore tab.
16. **Followed hashtags = the NIP-51 kind-10015 interests list** (its `t` tags), so other clients see the same follows. Each followed hashtag is its own chip on Home, beside Following and Global, never mixed into Following: busy tags would drown out people. `#hashtags` in notes are tappable and open the tag's live feed (starter + search relays) with a Follow toggle; a `#tag` search opens the same feed. Edits keep the list's other entries (`a` references to interest sets, private content).
17. **NIP-05 is verified, not trusted.** The ✓ only shows when the domain's `nostr.json` names the profile's key for that name, fetched without following redirects; a different key shows the address struck through as unverified. Answers are cached for 6 h (5 min after a failure), in memory only.
18. **Zaps = NIP-57 through the recipient's lud16, paid by NWC when connected.** The zap request goes to the recipient's routed relays plus the starters; the invoice amount is checked against what was asked. With a Nostr Wallet Connect wallet (NIP-47) Sigil pays itself; without, the invoice opens in a lightning wallet app (or is copied). The NWC secret is sealed by the Android Keystore like the built-in key and is wiped on sign-out. Totals come from kind-9735 receipts, counted only once signed by the `nostrPubkey` the recipient's LNURL service publishes and only when their embedded zap request names that recipient and amount, so nobody can hand out fake zaps. Anonymous zaps are notified as "someone anonymous". Profiles with only a bech32 `lud06` work like `lud16`.
19. **Deletion (NIP-09) keeps tombstones.** Deleting an own note signs a kind 5 (`e` + `k`), removes it here, and remembers the id, so a relay that still serves it can't bring it back. Others' kind 5s only remove their own notes.
20. **Bookmarks = NIP-51 kind 10003** (`e` tags, public), from a note's ⋮ menu; the Bookmarks screen is on the own profile. Followers come from the indexers (kind 3 naming the key, paged back in time up to 10,000) and aren't stored: only who wrote them matters.
21. **Quotes and links embed.** `nostr:note…`/`nevent…` in a note become cards (fetched once a session from the author's relays when uncached, one level deep). The first link gets an OpenGraph preview card, but only while media loads by itself: fetching it tells the site who's reading.
22. **Private mutes are read and kept.** The mute list's encrypted content (NIP-44, or NIP-04 from older clients) is opened by the signer while Sigil is on screen (never from the background, so a signer app isn't launched unasked) and merged into the mutes; the opened copy is cached by the content it came from and wiped on sign-out. Unmuting removes an entry from both parts, re-encrypting with NIP-44; new mutes are private (NIP-44) unless Settings → Privacy says otherwise.
23. **Settings live on the device** (DataStore): theme mode, wallpaper colours, pure black, reduced motion, media loading (always / unmetered networks / on tap), animations, default zap, the NWC wallet, and notifications. *Live notifications* is an opt-in foreground service (`remoteMessaging`) that keeps the inbox relays open, since Nostr has no push servers; the 15-minute WorkManager check stays as the default and can be turned off. Per-type toggles (messages, replies, activity) filter what's announced.
24. **Languages: English and Portuguese (Portugal).** Every string has a pt-PT translation; Android 13+ offers the choice in Sigil's own language setting (`localeConfig`).
25. **Sigil doesn't depend on any one signer.** A signer app (NIP-55), a key Sigil keeps (Keystore), a remote signer (NIP-46) and read-only are equal ways in, and every feature works with each. Settings → *Change how you sign* moves the signed-in account between them in place (same key, nothing cleared); the new way must answer with the account's key, so the built-in copy is deleted only once another signer holds it, and a read-only account can add its key the same way. Signers are asked up front for everything Sigil does (`SignerPermissions`, one list next to the kind constants, shared by NIP-55 and NIP-46), and a signer-app account can ask again from Settings when new kinds arrive.
26. **Reactions take any emoji.** Tapping ♥ likes (`+`); a long press opens a picker of common emoji, the account's NIP-30 custom emoji (kind 10030 and the sets it names) and a typed one. Tallies show on the note opened.
27. **Long-form (NIP-23) is read and written.** Articles render as Markdown in their own screen, open from `naddr` links and from the *Reads* feed (followed authors' kind 30023). On Reads the compose button writes one (title, summary, cover, hashtags, Markdown with preview and image upload); Edit republishes under the same `d`, keeping `published_at`. The editor keeps a local draft.
28. **Feeds from people lists (NIP-51 kind 30000).** Each list is a chip on Home; lists are made and edited from profiles (add to list) and the own profile's *Lists*. Deleting one signs a kind 5 with its `a` address.
29. **Polls (NIP-88) and highlights (NIP-84)** show in notes; votes are kind 1018, one per person (newest counts). The composer can make single or multiple-choice polls.
30. **Groups = NIP-29, relay-based.** The account's groups are its kind-10009 list; each group's name and picture come from its relay (kind 39000), and its chat (kind 9, `h` tag) is fetched from and sent to that relay only. Joining (kind 9021) adds the group to the list; the relay decides who may post. Moderated communities are decision 36.
31. **Several accounts.** Only one is signed in at a time; the others are parked: their profile in DataStore, their built-in key or bunker key still Keystore-sealed but under a per-account alias. Switching clears opened messages (they're re-fetched and reopened for the new account); the NWC wallet stays device-wide.
32. **Wallet balance and history** come from the NWC wallet (`get_balance`, `list_transactions`) when it allows them.
33. **Home switches feeds with primary tabs** (Following / Reads / Global, pinned under the top bar, swipe between them); lists and hashtags stay chips above the feed, and while one is shown no tab is marked. Choices in Settings are single-choice segmented buttons.
34. **Reports = NIP-56 (kind 1984)**, from a note's menu or a profile: one reason, an optional comment, and mute too (on by default). The sheet says reports are public; Sigil doesn't act on others' reports.
35. **Sigil takes shares and Nostr web links.** Text, photos and videos shared from other apps open the composer (media upload at once, while the grant lasts). Links on njump.me, primal.net, snort.social and other Nostr sites open the npub/note/nevent/naddr they contain, but only once the user adds those domains under Android's *Open by default* (Settings → Links): Sigil can't verify domains it doesn't own. Links it can't read go on to the browser.
36. **Communities = NIP-72.** The account's are its kind-10004 list; Communities (Home toolbar) also lists recently active ones and opens any by `naddr`. Posts are NIP-22 kind 1111 rooted at the community (older kind-1 posts with an `a` tag are read too). Only moderator-approved posts (kind 4550) and the account's own show by default, the rest one tap away, since no relay enforces moderation.
37. **Drafts stay on the device.** New notes and replies (one per note replied to) and the article editor save as they're typed, per account, and are wiped on sign-out; posting clears them.
38. **Translation is on-device (ML Kit).** A note's menu translates it into the device's language; the text never leaves the phone, but each language model (~30 MB) downloads from Google the first time.
39. **Live streams (NIP-53) and files (NIP-94).** Streams live now that followed people host (or publish) show as a strip above Following and play (HLS) in their own screen, with their chat (kind 1311, `a` tag) under the player, sent to the stream's own relays and the starters. Zaps to a stream name it (`a`) and show in the chat only when signed by the host's lightning service. Kind-1063 file events appear in feeds as their description plus the file.
40. **Picture and video posts (NIP-68 kind 20, NIP-71 kinds 21 and 22)** show in feeds like notes: title, description, then each picture (a video's first variant only; the others are the same video in other sizes), described by their `imeta` tags.
41. **Statuses (NIP-38, kind 30315)** show under a profile's name, newest per type, expired ones left out; a music status links where it points. The own profile sets (or clears) its general status.
42. **`naddr` links open what Sigil shows:** articles, live streams, communities and calendar events, in notes, articles and web links alike. Other kinds stay text, or go to the browser.
43. **Calendar events (NIP-52, kinds 31922 and 31923)** open from links: when (in the phone's time zone; whole days as dates), where (a tap opens maps), who hosts and who's coming. Answers are kind-31925 RSVPs whose `d` is the event's address, so a new answer replaces the old one.
44. **Badges (NIP-58)** a profile shows (its kind-30008 `profile_badges`) appear under its name, each only with an award (kind 8) signed by the badge's issuer and naming the profile, since anyone can claim any badge.
45. **Follow packs (kind 39089)** help new accounts: when Following is empty, Home offers them, and Explore always does. A pack lists its people with a follow toggle each and Follow all, which adds them in one kind-3 edit.
46. **Bookmarks are private by default.** The bookmark list's encrypted part is read like the mute list's (opened by the signer while Sigil is on screen, cached, wiped on sign-out); new bookmarks go there unless Settings → Privacy says otherwise, and removing one takes it out of both parts.
47. **Highlights (NIP-84) are written too:** from a note's menu, or from an article (whose text can be selected). Text copied from the source beforehand fills in the passage; a comment is optional.
48. **Private messages carry files and reactions.** Photos and videos are prepared like any upload (no EXIF), then encrypted on the phone (AES-GCM, a fresh key per file) and uploaded as ciphertext; the key travels only in the gift-wrapped kind-15 message. Received files are fetched and decrypted into the app's cache, deleted with the opened messages on sign-out. A long press reacts (a gift-wrapped kind 7 to everyone in the conversation).
49. **Custom feeds = NIP-90 content discovery.** Services announce themselves (NIP-89 kind 31990 with `k` 5300); opening one signs a kind-5300 request, and the notes in its kind-6300 answer show in its order. Sigil never pays for a feed: one that asks for payment says so.

