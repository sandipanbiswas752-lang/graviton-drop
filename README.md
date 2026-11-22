# Graviton Drop

**A ~1.48 MB, 100% offline LAN file-sharing and browser PC-Link utility for Android.**

Built with 100% Kotlin, Jetpack Compose (Material 3), and an embedded NanoHTTPD server. Transfer files, screenshots, code snippets, camera snaps, voice notes, and extracted APKs between **Phone ↔ Any Laptop Browser** and **Phone ↔ Phone** over Wi-Fi or Mobile Hotspot using **0 KB of mobile data**—with zero accounts, zero ads, and zero companion PC software.

---

## Why Graviton Drop Exists

Moving files across a desk shouldn't rely on external cloud servers or bloated binaries:

* **No Quick Share Handshake Stalls:** Bypasses Bluetooth/Wi-Fi Direct discovery loops, account sync bugs, and OS lock-in (works natively with Linux, macOS, Windows, and ChromeOS via any browser).
* **Zero Credentials on Shared PCs:** Ideal for college labs, print shops, and shared workstations. Open a temporary browser tab, enter the 4-digit session PIN, pull your file, tap **STOP**, and leave no Gmail, Drive, or WhatsApp Web session behind.
* **No Compression or RAM Bloat:** Streams original-quality media at full local LAN throughput instead of routing through WhatsApp Web.
* **Anti-Bloat Footprint:** Replaces 50–100 MB ad-heavy sharing apps with a **~1.48 MB signed release APK**.

---

## Architecture & Network Topology

```text
+-------------------------------------------------------------------+
|                     ANDROID DEVICE (Graviton Drop)                |
|                                                                   |
|  [Jetpack Compose UI]  <-->  [dataSync Foreground Service]        |
|           |                  (Low-Latency Wi-Fi Lock + QS Tile)   |
|           |                                                       |
|  +--------+---------------------+------------------------------+  |
|  |                              |                              |  |
|  v                              v                              v  |
| [Embedded HTTP Server]   [LAN Peer Discovery]         [Local Storage]
|  NanoHTTPD (TCP :8080)    UDP Multicast + Broadcast    4 MB LruCache
|  - Ephemeral 4-digit PIN  (UDP :53317 + Unicast Reply) Native ImageDecoder
|  - HTTP Byte-Range DL     - Persistent Trust Token     Downloads/GravitonDrop
+----------+----------------------+---------------------------------+
           |                      |
           | Local Wi-Fi / Hotspot| Local Wi-Fi / Hotspot
           v                      v
+------------------------+  +------------------------------+
|   ANY LAPTOP BROWSER   |  |     NEARBY ANDROID PHONE     |
| Chrome/Edge/FF/Safari  |  |  Auto Two-Way Server Enable  |
| - Split-pane workspace |  |  - Samsung + Xiaomi/MIUI fix |
| - Ctrl+V image paste   |  |  - Manual IP router fallback |
| - Monospace code copy  |  |  - Persistent progress HUD   |
+------------------------+  +------------------------------+
```

---

## Core Capabilities (v1.0.0)

### 1. PC Link & Live Chat Workspace (Phone ↔ Any Browser)
* **Zero-Install Web UI:** Served directly from the phone over local HTTP (`:8080`) with a draggable split-pane layout (`FILES WIDE` / `SPLIT` / `CHAT WIDE`).
* **Frictionless Media Flow:** Drag-and-drop multi-file uploads, instant `Ctrl+V` laptop screenshot pasting straight into phone chat, HTTP byte-range downloads, and automatic routing to `Downloads/GravitonDrop`.
* **Phone Quick Capture:** Direct composer triggers for Files, Gallery Images, Camera snap-and-send, AAC voice notes with live animated waveforms and inline PC/mobile playback, and clipboard image paste.
* **Developer-First Chat:** Auto-detects multi-line code (`HTML`, `CSS`, `Java`, `C++`, `Kotlin`, `JS`) into scrollable monospace blocks with 1-tap copy, multiple named threads, live search, configurable auto-delete retention (`3 Days` to `6 Months` or `Never`), and 1-tap `.TXT`, `.HTML`, and `.PDF` chat exports.

### 2. Two-Way Offline Phone ↔ Phone Share
* **Cross-OEM Discovery:** Combines UDP multicast + broadcast (`:53317`) with direct unicast replies so Samsung and Xiaomi/MIUI devices discover each other reliably, backed by a **Manual IP fallback** for AP-isolated campus/office routers.
* **Zero-Friction Reconnects:** First-time 4-digit PIN pairing stores a persistent local trust token; initiating a transfer automatically activates two-way receiving on both devices.
* **Persistent Transfer HUD:** Floating circular progress indicator (`SENDING` / `RECEIVING` with live `%`, file count, and `MB/s` throughput) stays pinned across screen switches.

### 3. Smart Files, APK Extractor & Resilience
* **Categorized Media Browser:** Instant tabs for Docs, Photos, Videos, Audio, and installed Apps (direct `.apk` extraction) with 3-column grid/list toggle, sorting, search, and native `ImageDecoder` previews.
* **Zero-SDK Backup & Recovery:** Local auto-backups (`OFF` / `DAILY` / `ON CHANGE`) saved to `Downloads/GravitonDrop` plus explicit Android backup rules (`filesDir/chats`) for quiet recovery on reinstall, alongside system-intent Drive export (`SAVE TO DRIVE` / `FROM DRIVE / FILE`) without bundling 4 MB Google Sign-In SDKs.
* **System Polish:** Proper `dataSync` foreground service with low-latency Wi-Fi lock, Android 13+ Quick Settings Tile (`ADD TILE`), and dual studio themes (**Warm Paper Daylight** & **Matte Graphite**).

---

## Engineering Constraints & Specs

| Metric / Component | Specification |
| :--- | :--- |
| **Signed Release APK** | **~1.48 MB** (R8 minification, resource shrinking, English-only resource stripping) |
| **Android SDK Support** | `minSdk 26` (Android 8.0) → `targetSdk 36` |
| **Language & UI** | 100% Kotlin + Jetpack Compose (Material 3) |
| **Core Dependency Groups** | **4 total:** `core-ktx`, `lifecycle`, `activity-compose` / Compose BOM, `NanoHTTPD` |
| **Iconography** | Custom vector icons drawn directly in code (`CraftIcons`) |
| **Thumbnail Memory Cap** | **4 MB `LruCache`** tuned for smooth scrolling on 4 GB RAM devices |
| **External Telemetry / Ads** | **None** (0 analytics SDKs, 0 ad SDKs, 0 external network calls) |

---

## Security Model

* **LAN-Only Binding:** The HTTP server binds strictly to the local network interface and runs only while explicitly started by the user.
* **Session PIN Gate:** Every PC Link session generates a fresh 4-digit PIN required before browser access is granted.
* **Explicit Peer Trust:** Phone-to-phone transfers require one-time PIN pairing before issuing a revocable trust token (manageable under *Settings → Trusted Phones*).
* **Clean Teardown:** Stopping PC Link immediately terminates the `NanoHTTPD` socket and drops the foreground Wi-Fi lock.

---

## Screenshots

| PC Link Browser Workspace | Home Dashboard | Phone-to-Phone LAN Share |
| :---: | :---: | :---: |
| <img src="screenshots/pc_link_workspace.png" width="420" alt="PC Link Workspace" /> | <img src="screenshots/home_dashboard.jpg" width="190" alt="Home Dashboard" /> | <img src="screenshots/phone_share.jpg" width="190" alt="Phone Share" /> |
---

## Installation & Building from Source

### Download Pre-Built APK
Grab the signed `GravitonDrop-v1.0.apk` (~1.48 MB) from the [Releases](https://github.com/sandipanbiswas752-lang/graviton-drop/releases) tab.

### Build Locally
```bash
git clone (https://github.com/sandipanbiswas752-lang/graviton-drop.git)
cd graviton-drop

# Debug build
./gradlew assembleDebug

# Minified release build (requires local signing config; never commit *.jks files)
./gradlew assembleRelease
```

---

## License

Released under the [MIT License](LICENSE). Built by **Sandipan Biswas** under **Graviton Labs**.
