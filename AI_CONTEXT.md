# HS Browser Android — Full Context for AI Assistants

> Purpose: this file is the complete handover context for any AI (or developer) that needs to understand, debug, or extend the HS Browser Android app. Read this before changing code. It records what the app is, how it talks to the backend, how the cookie bridge works, the full bug history, what is verified vs. unverified, and the working rules the owner expects.

---

## 1. What this project is

**HS Browser** is an antidetect-style browser-profile manager. The main product is a **desktop app** (Electron + Svelte, Windows) that launches isolated Chromium profiles (an "ix" Chrome build) with per-profile fingerprinting, proxies, cookies, and cloud sync. Accounts and profiles live on a backend at `https://hbrowser.app`.

**This Android app is the mobile companion**, created 2026-12-04 at the owner's direction:

- Same login as the desktop app (same backend, same account).
- Loads the user's cloud profiles; can create / edit / delete / share profile metadata.
- Launches a profile on the phone in **GeckoView** (Mozilla's embeddable Firefox engine), applying the profile's start URL, cloud cookies, proxy, and basic fingerprint settings.
- Modern, creative, professional UI (owner explicitly rejects "generic AI UI").

It is **not** a port of the desktop engine. Desktop Chrome data (Login Data, bookmarks, history, saved tabs, Chrome extensions, ix protected fingerprint switches) does **not** transfer into GeckoView. The one piece of session state that does transfer is **cookies**, via the cloud sync package's `cookies.json` (see §6).

- Package: `com.hstech.hsbrowser`
- Current version: **1.0.3** (`versionCode 4`)
- Owner: "HS". He communicates in short, direct messages, often Roman Urdu. Replies to him should be in **Roman Urdu** (even if he writes in Hindi/Devanagari), brief and operational: what is done, what is not done, what the state is, what decision is needed. For code/bug explanations he wants **very simple childlike analogies**, not coder jargon.

---

## 2. Tech stack

| Item | Value |
|---|---|
| Language | Kotlin (single-module app, no Compose — programmatic Views) |
| Android Gradle Plugin | 8.7.3 |
| Kotlin plugin | 2.0.21 |
| compileSdk / targetSdk | 35 / 35 |
| minSdk | 24 |
| buildToolsVersion | 35.0.0 |
| Java/Kotlin target | 17 |
| Browser engine | `org.mozilla.geckoview:geckoview:140.0.20250707120347` (Maven repo `https://maven.mozilla.org/maven2/`) |
| Other deps | core-ktx 1.15.0, appcompat 1.7.0, material 1.12.0, recyclerview 1.3.2, swiperefreshlayout 1.1.0 |
| ABI splits | arm64-v8a, armeabi-v7a, x86_64 + universal APK |
| Release build | minify **off**, proguard rules present but unused |
| Gradle daemon | disabled in `gradle.properties` (`org.gradle.daemon=false`) |

No Room, no Retrofit, no coroutines library — networking is plain `HttpURLConnection` + `org.json`, threading is a small `runAsync` helper with threads/`Handler`.

---

## 3. File map

```
hs-browser-android/
├── AI_CONTEXT.md                  ← this file
├── README.md                      ← short project readme
├── settings.gradle.kts            ← repos incl. maven.mozilla.org; rootProject "HSBrowserAndroid"
├── build.gradle.kts               ← plugin versions (AGP 8.7.3, Kotlin 2.0.21)
├── gradle.properties
└── app/
    ├── build.gradle.kts           ← namespace/applicationId com.hstech.hsbrowser, v1.0.3 (4), GeckoView dep, ABI splits
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml    ← MainActivity (launcher, portrait), BrowserActivity (process ":browser")
        ├── java/com/hstech/hsbrowser/
        │   ├── MainActivity.kt    (626 lines) login, profile list, editor, share dialog, logs screen
        │   ├── BrowserActivity.kt (699 lines) GeckoView launch, cookie bridge host, fingerprint injection, proxy auth
        │   ├── ApiClient.kt       (237 lines) all backend HTTP calls + cookie download
        │   ├── Models.kt          (209 lines) Profile data class + ProfileParser (metadata JSON ⇄ Profile)
        │   ├── UiKit.kt           (165 lines) design-system helpers (colors, dp, buttons, plates, animations)
        │   └── AppLog.kt          (37 lines)  append-only in-app diagnostic log
        ├── assets/extensions/hscookies/
        │   ├── manifest.json      ← GeckoView built-in extension "HS Browser Cookie Bridge", id hscookies@hsbrowser, v1.4
        │   └── background.js      (247 lines) cookie applier (see §6)
        └── res/                   ← launcher icons, theme
```

### Key classes / functions

**ApiClient.kt** — all backend calls (see §4 for endpoints):
`login()`, `register()`, `logout()`, `loadProfiles()`, `cachedProfiles()`, `syncProfile()`, `deleteProfile()`, `shareProfile()`, `unshareProfile()`, `cookiesForProfile()` (metadata fallback), `downloadProfileCookies()` (sync-package download, §6).

**Models.kt** — `Profile` data class + `ProfileParser`. A profile's settings travel as a `metadata` JSON object (the same shape the desktop app writes); the parser extracts name, notes, proxy, fingerprint fields, start URL, etc., tolerating missing/renamed fields with defaults.

**MainActivity.kt** — `showLogin()`, `showProfiles()`, `loadProfiles()`, `showEditor()` (create/edit form with sections), `showShareDialog()`, `launchProfile()` (starts BrowserActivity with profile extras), `showLogs()`, RecyclerView adapter (`submit`/`bind`), `runAsync()` threading helper.

**BrowserActivity.kt** — runs in a separate `:browser` process. `runtime()` builds the `GeckoRuntime` with per-profile storage; `writeGeckoConfig()` writes Gecko prefs; `prepareCookiesAndStart()`, `installCookieExtension()`, `pushCookiesViaPort()`, `handleCookiesDone()` implement the cookie flow (§6); `injectFingerprint()` / `fingerprintJs()` apply JS-level fingerprint tweaks; `loadStartOnce()` opens the start page exactly once; loading overlay (`showLoading`/`hideLoading`) shows "Applying N cookies..." then "Cookies applied: X/Y"; proxy-auth prompts are answered with the profile's saved proxy credentials.

**AppLog.kt** — `object AppLog`, writes timestamped `[area] message` lines to a file in `filesDir`; `log()`, `read()`, `clear()`. The Logs screen in MainActivity and a logs dialog in BrowserActivity display it. **Never log cookie values, passwords, or tokens** — only counts, names, domains.

**UiKit.kt** — shared colors/helpers so both activities share one design language (§7).

---

## 4. Backend API (same as desktop)

Base: `https://hbrowser.app`. Auth token is a bearer token returned by login and sent on subsequent calls.

| Operation | Request | Notes |
|---|---|---|
| Login | `POST /api/auth/login` `{username, password}` | Returns `{token, user}` |
| Register | `POST /api/auth/register` `{username, email, password}` | |
| Update user | `POST /api/auth/user` (bearer) | Desktop uses this; Android may not |
| List profiles | `GET /api/profiles?page=<n>&per_page=<n>` | Paginated; metadata included |
| Create/update profile | `POST /api/profiles` `{id, name, notes, metadata}` | `metadata` is the full settings JSON |
| Share | `POST /api/profiles/<id>/share` `{username, permission}` | permission default `"read"` |
| Unshare | `DELETE /api/profiles/<id>/share` | |
| Delete profile | `DELETE /api/profiles/<id>` | |
| Download sync package | `GET /api/profiles/<id>/sync` | ZIP; **404 = no sync package** (not an error) |
| Upload sync package | `POST /api/profiles/<id>/sync` | Desktop uploads; Android currently only downloads |

### Desktop sync package contents (for reference)

The desktop app uploads a ZIP containing `cookies.json`, the Chromium Cookies DB files, Local/Session Storage, Preferences, Secure Preferences, Web Data, and (depending on storage settings) Login Data / bookmarks / history. Android reads **only** `cookies.json` (also checks `Default/cookies.json` inside the ZIP). On desktop, cookies are captured via CDP `Network.getAllCookies` into `data/browser-data/<profileId>/Default/cookies.json` and re-injected at launch via `Network.setCookies` — so `cookies.json` is the canonical cross-platform cookie store.

---

## 5. What Android applies from a cloud profile — and what it cannot

**Applied on Android (GeckoView-supported):** start URL, cookies (via bridge, §6), proxy incl. username/password, User Agent, language, timezone override, geolocation (permission + fake coordinates), WebRTC mode, basic canvas noise, basic audio noise.

**Desktop-only, does NOT apply on Android:** ix full fingerprint settings / protected switches, Chrome extensions (incl. the owner's "Get Token Cookie" default extension), bookmarks, history, saved tabs, saved passwords (Chrome Login Data). If the owner asks "do cloud settings apply?", answer with exactly this split — do not overpromise.

---

## 6. Cookie bridge architecture (the hard part — read carefully)

GeckoView has no public API to set cookies from Kotlin. The workaround is a **built-in WebExtension** shipped in assets and installed into the runtime:

- Extension: `assets/extensions/hscookies/`, Gecko ID `hscookies@hsbrowser`, native app name `hscookies`, manifest v2, permissions `cookies`, `tabs`, `<all_urls>`, `geckoViewAddons`. Current bridge version **1.4**.
- Kotlin side registers a native-messaging delegate (`WebExtension.MessageDelegate` / port delegate) under the name `hscookies`.
- Flow on profile launch:
  1. `ApiClient.downloadProfileCookies(profileId)` downloads `GET /api/profiles/<id>/sync`, opens the ZIP, extracts `cookies.json` (fallback: metadata cookies via `cookiesForProfile()`). Expired cookies are filtered out.
  2. BrowserActivity installs the built-in extension (`installBuiltIn`) and sets the message/port delegate.
  3. The extension's `background.js` opens a **persistent native port** (`browser.runtime.connectNative("hscookies")`); Kotlin's `onConnect` stores the port.
  4. `pushCookiesViaPort()` sends the cookie array (as JSON text) through the port.
  5. `background.js` applies each cookie with `browser.cookies.set(...)`, targeting the profile's cookie store (see store-ID notes below), in batches, then reports back `{type:"cookiesDone", count, total}`.
  6. Kotlin shows **"Cookies applied: X/Y"** (held visible ~2.5 s), then `loadStartOnce()` opens the start page. A **30-second fallback** opens the page anyway if the bridge never replies, so the user is never stuck on the loading screen.

### Cookie-store ID gotcha

GeckoView sessions with a custom context ID use a derived cookie-store ID (safe-context-derived `gvctx...` / `firefox-container-...` forms). Writing cookies to the **default** store makes them invisible to the profile session — this caused the original "cookies not applying" bug. The bridge probes candidate store IDs, prefers the profile store, and must **not** silently fall back to the default store (v1.2 removed that fallback). Domain cookies (leading-dot domains) and `sameSite` need normalization; some cookies only set successfully after dropping `domain`/`sameSite` attributes — the bridge retries with reduced attributes.

### The one-time-listener bug (fixed in v1.0.3, pending phone confirmation)

Before v1.0.3 the extension only listened for a one-time native message during its background-script startup. On the **second** launch of a profile (extension already installed/running), the cookie work never started: screen stuck on "Applying cookies...", no "Cookies applied" message, 30 s fallback opened the page logged-out. v1.0.3 switched to the persistent Port design above so Kotlin pushes cookies on **every** launch. Bridge bumped to v1.4, app to v1.0.3/versionCode 4.

**Status: compile-verified, NOT yet phone-verified.** As of 2026-12-07 the owner confirmed v1.0.3 is installed (App info screenshot) but fresh launch logs from v1.0.3 are still pending. The pending test: launch the same profile (Watson Lovry) **twice**, check the second launch shows "Cookies applied: X/Y" and the site opens logged in, and send the in-app logs. Healthy v1.0.3 logs contain `storedPortPresent`, `Native port connected`, and `Cookie push sent via port`.

---

## 7. UI design system

Owner's taste (apply to any UI change): modern, creative, professional, "like a piece of art", **not generic AI UI**; avoid heavily rounded corners (sharp/small radii); premium muted palette.

- Charcoal sidebar/header surfaces, warm off-white content surfaces, restrained emerald accents (HS green, approx `#11946b` → `#0e7c5b` gradient for brand plates).
- Monogram profile plates (profile initial on emerald plate), monospaced micro-labels, route/fingerprint chips on profile cards.
- Bottom dock navigation; loading spinners/bars; fade/slide entrance animations.
- Brand: simple plain **"HS"** text + "HS Browser". Sidebar/header brand is text-only (no logo image) on desktop; keep Android consistent.
- Loading states must show real progress and a terminal result (e.g. "Cookies applied: X/Y") — the owner checks for the terminal message to confirm work happened.

---

## 8. Build & release

Normal route (owner's PC / Android Studio): open the project, let Gradle sync (needs the Mozilla Maven repo — already in `settings.gradle.kts`), build `assembleDebug` or `assembleRelease`. Note: the project has **no Gradle wrapper** (`gradlew`/`gradle/wrapper` were never generated) — Android Studio supplies its own Gradle on open, or run `gradle wrapper` once with any installed Gradle 8.9. This zip is source-only (~41 KB): the GeckoView engine and all dependencies are downloaded by Gradle at build time, and `app/build` (2.5 GB of generated output) is intentionally excluded. ABI splits produce per-ABI APKs + universal; the owner is usually given the **arm64-v8a** APK (~175 MB debug, mostly GeckoView).

Quirk of the original build environment (a Linux VM): Gradle daemon TCP was blocked by runtime permissions, so builds used an offline local-Maven file-repo setup with JDK 17/21, Gradle 8.9, Android SDK 35 under a separate `toolchains/` folder (not in this zip). That workaround is environment-specific — on a normal machine, plain Gradle works. `org.gradle.daemon=false` in `gradle.properties` is a leftover of that setup and is harmless.

### Version history (all debug APKs, delivered via Google Drive)

| Version | versionCode | Bridge | What changed | Verified |
|---|---|---|---|---|
| 1.0.0 | 1 | 1.0 | First build: login, profiles CRUD/share, GeckoView launch, basic fingerprint, modern UI | Build only |
| 1.0.0+ | 1 | 1.1 | Proxy-auth answering; cloud `cookies.json` download; cookie-store candidate probing; applied-count display | Compile only |
| 1.0.1 | 2 | 1.2 | No default-store fallback; probe profile store first; batched apply; 30 s fallback; "Cookies applied" held 2.5 s; renamed/versioned file | Compile only |
| 1.0.2 | 3 | 1.3 | In-app **Logs** section (`AppLog`): launch, runtime/session, cloud download, cookie summary, extension messages, store probing, batches, timeout, page load | Compile + APK asset check |
| 1.0.3 | 4 | 1.4 | Persistent native Port push on every launch (fixes second-launch cookie stall) | Compile + APK contains new log strings; **phone test pending** |

Drive links for those APKs exist in the owner's chat history; do not treat any of them as phone-verified.

---

## 9. Open issues / unverified areas

1. **Cookie applying (main open issue).** Cloud download is proven good (real log: sync 200, `cookies.json` 169,370 bytes, 387 cookies parsed, 6 expired). The failure was in the bridge hand-off. v1.0.3 fix is built and installed; fresh two-launch logs are the next evidence needed. Do not rebuild blindly — diagnose from the logs' terminal signal first.
2. **Proxy auth** — implemented (answers GeckoView auth prompts with saved proxy username/password), compile-verified only. **SOCKS5 password routing is unverified** and may not work through GeckoView prefs.
3. **Fingerprint depth** — timezone/location/WebRTC/canvas/audio are basic JS/pref-level controls, not equivalent to desktop ix fingerprinting. Don't claim parity.
4. **No upload path** — Android never uploads a sync package back, so cookies changed on the phone don't return to desktop/cloud.
5. **Release signing** — only debug APKs so far; no release keystore configured in the project.

---

## 10. Working rules for whoever (AI or human) touches this code

1. **Never call a fix "verified" without a phone test or device logs.** Say "compile-verified, phone test pending" when that's the truth. The owner has caught overclaims before.
2. **Ship renamed, version-distinguishable builds** (bump `versionName`/`versionCode`, name the APK with the version, e.g. `hs-browser-android-arm64-v1.0.4.apk`). If the owner doubts an update is really new, the version on screen must prove it.
3. **When a fix fails on the phone, add diagnostic logs before another rebuild.** Log every minor step from launch to terminal result (counts/domains only — **never cookie values, passwords, or tokens**).
4. **Terminal success signals matter.** Every long operation should end with a visible result ("Cookies applied: X/Y") that the owner can screenshot.
5. **Respect stop cues.** If the owner says "wait / stop / leave this / leave it" on a thread, drop it fully until he reopens it.
6. **Explain bugs like to a child** — simple analogy first, technical detail only if asked.
7. **Reply in Roman Urdu**, brief and operational, unless he switches language and asks otherwise.
8. **Don't remove or replace the desktop "Get Token Cookie" extension** — it's the owner's own default extension (desktop-side rule, noted here because it comes up in profile discussions).
9. Keep the design language in §7; show **actual built UI** screenshots, never generated/assumed previews.

---

## 11. Desktop app context (brief, for cross-references)

- Electron + Svelte/Vite; package name `hbrowser`, productName "HS Browser", appId `com.hstech.hbrowser`, version 2.0.0.
- Launches an ix Chromium (`chrome.exe`) per profile with `--user-data-dir`, fingerprint/proxy/extension switches, and protected config; cookies injected/synced via CDP to `cookies.json`.
- Desktop source fixes 1–10, premium UI, DevTools (F12) toggle, and search/pagination model were completed 2026-12-04. An NSIS installer script + full desktop source zip were delivered 2026-12-07; PC compile confirmation pending there too.
- The backend (`hbrowser.app`) is shared; any API change must keep desktop and Android compatible.

---

*Last updated: 2026-12-09. App version at time of writing: 1.0.3 (versionCode 4), cookie bridge 1.4. Next expected evidence: fresh v1.0.3 two-launch logs from the owner's phone.*
