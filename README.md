# Mybrow

[![Latest Release](https://img.shields.io/github/v/release/LogicKatanaX/Mybrow?label=Download%20APK)](https://github.com/LogicKatanaX/Mybrow/releases/latest)
![Android](https://img.shields.io/badge/Android-11%2B%20(API%2030%2B)-3DDC84)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF)

A lightweight, memory-efficient **Android 11+ (`minSdk 30`)** privacy browser built with **Kotlin**, **Jetpack Compose**, and **Android System WebView**. Designed for low-RAM responsiveness, integrated content filtering, network-resilient browsing, and multi-threaded video/file downloading.

> **Install Universal APK:** Download `Mybrow-v1.0.1-universal.apk` from [GitHub Releases](https://github.com/LogicKatanaX/Mybrow/releases/latest) — compatible with Android 11+ across **Samsung One UI**, Pixel, Realme, Xiaomi, and other OEM devices (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`).

---

## Architecture Overview

```mermaid
flowchart LR
    UI["Jetpack Compose UI\n(BrowserScreen, GoogleHomeScreen,\nDownloadsScreen, PlayerScreen)"]
    VM["BrowserViewModel"]
    TM["TabManager\n(MRU WebView Eviction, PopupGuard)"]
    AB["AdBlockManager\n(FilterEngine, SurrogateProvider)"]
    SN["VideoSniffer\n(M3U8 & MPD Parsers)"]
    DL["DownloadManagerController\n(ChunkDownloader, HlsDownloader,\nMp4Remuxer, MediaStoreExporter)"]
    NET["NetworkManager & BuiltInVpnManager\n(LocalDohProxyServer, WireGuard VpnService)"]
    DB["Room + DataStore\n(Downloads, Bookmarks, History, SiteRules)"]

    UI --> VM
    VM --> TM
    VM --> DL
    VM --> NET
    VM --> DB
    TM --> AB
    TM --> SN
    TM --> DL
    DL --> DB
```

---

## Key Features

- **Memory-Efficient Tab Lifecycle ([TabManager.kt](app/src/main/java/com/mybrow/app/browser/TabManager.kt))**
  - Retains at most two live `WebView` instances (MRU eviction + `WebView.saveState()` serialization) and responds to `TRIM_MEMORY_RUNNING_LOW`.
  - Hierarchical Back navigation, external intent confirmation prompts, and HTML5 fullscreen overlay with `FLAG_KEEP_SCREEN_ON` and playback-continuity protection ([fullscreen_continuity.js](app/src/main/assets/js/fullscreen_continuity.js)).
- **Flagship Compose Browsing UI ([BrowserScreen.kt](app/src/main/java/com/mybrow/app/ui/BrowserScreen.kt), [GoogleHomeScreen.kt](app/src/main/java/com/mybrow/app/ui/GoogleHomeScreen.kt))**
  - Clear-on-tap Omnibox with 1-tap restore/edit current URL and automatic restore on cancel.
  - Instant native Google-style start screen (`mybrow://home`) with quick shortcuts & Room bookmarks so cold starts avoid idle `WebView` allocation.
  - Configurable top or bottom address bar and dark web page rendering (`ALGORITHMIC_DARKENING`).
- **AdBlock, Anti-Adblock & Popup Guard ([AdBlockManager.kt](app/src/main/java/com/mybrow/app/adblock/AdBlockManager.kt), [PopupGuard.kt](app/src/main/java/com/mybrow/app/browser/PopupGuard.kt))**
  - Request interception against EasyList-style network/host rules (`FilterEngine`), surrogate scripts (`SurrogateProvider`), global + per-site toggles, and cosmetic/anti-adblock injection ([anti_adblock.js](app/src/main/assets/js/anti_adblock.js)).
  - Multi-layer popup & redirect blocking (`shouldOverrideUrlLoading` + `onCreateWindow`) with optional popup dialog windows.
- **Deep Video Sniffer & Multi-Threaded IDM Downloader ([VideoSniffer.kt](app/src/main/java/com/mybrow/app/sniffer/VideoSniffer.kt), [DownloadManagerController.kt](app/src/main/java/com/mybrow/app/downloader/DownloadManagerController.kt))**
  - Intercepts media URLs from both `WebView` network requests and injected DOM/XHR/fetch hooks ([video_sniffer.js](app/src/main/assets/js/video_sniffer.js)), with HLS (`.m3u8`) and DASH (`.mpd`) manifest parsing.
  - HTTP Range multi-part downloading ([ChunkPlanner.kt](app/src/main/java/com/mybrow/app/downloader/ChunkPlanner.kt), [ChunkDownloader.kt](app/src/main/java/com/mybrow/app/downloader/ChunkDownloader.kt)), HLS segment downloading + MP4 remuxing ([Mp4Remuxer.kt](app/src/main/java/com/mybrow/app/downloader/Mp4Remuxer.kt)), `DownloadService` foreground execution, pause/resume/rename, `MediaStore` export, and Media3 playback ([PlayerScreen.kt](app/src/main/java/com/mybrow/app/ui/PlayerScreen.kt)).
- **Network Privacy & Diagnostics ([NetworkManager.kt](app/src/main/java/com/mybrow/app/network/NetworkManager.kt), [BuiltInVpnManager.kt](app/src/main/java/com/mybrow/app/network/BuiltInVpnManager.kt))**
  - Local loopback DNS-over-HTTPS proxy ([LocalDohProxyServer.kt](app/src/main/java/com/mybrow/app/network/LocalDohProxyServer.kt)) supporting Cloudflare, Google, and Quad9 with WebView `ProxyController` integration.
  - 3-stage connection diagnostics (DNS resolution -> TCP connect -> TLS SNI handshake) and Orbot / custom proxy routing.
  - Built-in WireGuard `VpnService` client (`com.wireguard.android:tunnel`) with user-supplied `.conf` import.

---

## Tech Stack

- **Language & UI**: Kotlin 2.0, Jetpack Compose (Material 3), Edge-to-Edge WindowInsets
- **Web Engine**: Android System WebView + `androidx.webkit` (`PROXY_OVERRIDE`, `DOCUMENT_START_SCRIPT`, `ALGORITHMIC_DARKENING`)
- **Persistence**: Room (`KSP`), Jetpack DataStore Preferences
- **Networking & Media**: OkHttp 4 + DoH, WireGuard Android Tunnel, Media3 ExoPlayer (`HLS` + `MediaMuxer`)
- **Build Config**: `minSdk 30` (Android 11), `compileSdk 35`, `targetSdk 35`, Java 17 + Core Library Desugaring

---

## Build & Test

### Prerequisites
- Android Studio / JDK 17
- Android SDK Platform 35 (configure via `ANDROID_HOME` or local `local.properties`, which is git-ignored)

### Run Unit Tests
```bash
./gradlew testDebugUnitTest
```

### Build Debug APK
```bash
./gradlew assembleDebug
```

---

## Security & Portfolio Notes

- No API keys, signing keystores, or WireGuard private configs are stored in this repository (`local.properties`, `*.jks`, `*.keystore`, and `*.conf` are excluded via `.gitignore`).
- WireGuard configs imported by end users remain local in private app storage and are parsed without exposing private keys.
- Rendering is powered by Android System WebView (Chromium), while tab memory management, request filtering, video detection, downloading, and network privacy layers are custom-implemented in Kotlin.
