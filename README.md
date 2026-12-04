# Graviton Drop

**A ~1.59 MB, 100% offline LAN file-sharing, WhatsApp media bridge, and browser PC-Link utility for Android.**

Built with **100% Kotlin**, **Jetpack Compose (Material 3)**, and an embedded **NanoHTTPD** local web server—with zero cloud servers, zero accounts, zero ads, and zero companion PC software. Transfer files, folders, screenshots, code snippets, camera snaps, voice notes, and extracted APKs between **Phone ↔ Any Desktop Browser** and **Phone ↔ Phone** over Wi-Fi, Mobile Hotspot, or Offline Direct using **0 KB of mobile data**.

---

## Key Features (v1.5.1)

### Browser PC Link & Visual Media Workspace
- **Unique Permanent Local URL (`http://graviton-xxxx.local:8080`):** Built-in RFC 6762 mDNS responder assigns each phone a short, permanent `.local` address that stays valid across Wi-Fi/Hotspot IP changes without colliding when multiple phones share the same network (with tappable Direct IP fallback).
- **Trusted PC Mode & Silent Auto-Reconnect:** New browsers start **Untrusted** (4-digit PIN required). Toggle **Trusted · Auto** on either the PC Link page or your phone to persist a cryptographic token + cookie backup so browser restarts, server restarts, and Wi-Fi drops reconnect silently with **zero PIN**.
- **Auto-Start & Live Wi-Fi Recovery:** Starts PC Link automatically on app open and monitors `ConnectivityManager.NetworkCallback` to resume seamlessly when Wi-Fi returns—no manual Stop/Start needed.
- **Accurate Live Presence:** Instant tab-close beacon (`/api/disconnect`) plus a 12-second watchdog updates the phone's `Connected` status immediately when the browser disconnects.
- **Visual Grid View + Tiling & Line View:** Defaults to **Grid View** (**2 / 3 / 4 / 5 columns**) with a 1-click **Line View** switch and cached on-device thumbnails (`/api/thumb` for images, video frames, and PDF Page 1).
- **Desktop-Native Controls:** Upper-left **Copy** and upper-right **Download** corner icons on every tile. Single left-click selects multiple files one by one; double-click opens the fullscreen viewer.
- **Bulk Action Bar:** Multi-select files to open the **Eye** viewer (step through selected files), **Download** (single file or zero-temp streamed `.zip`), **Share**, or **Red Delete** with a confirmation popup.
- **YouTube-Style Media Lightbox:** Supports keyboard shortcuts **J** (-10s), **K / Space** (Play/Pause), **L** (+10s), **← / →** (Previous/Next file), **M** (Mute), **F** (Fullscreen), and **Esc** (Close).
- **Multi-Thread Chat & Universal Paste:** Dedicated per-device chat threads, `Ctrl+V` file & screenshot paste from any PC drive, folder drag-and-drop, syntax-friendly code blocks, message pinning, auto-delete retention, and `.TXT` / `.HTML` / `.PDF` export.

### WhatsApp Media Bridge, Private Statuses & Live Screen Share
- **Offline WhatsApp Media Bridge:** Permanent header WhatsApp toggle (grey OFF / green ON, persists across sessions) lets your laptop browse, preview, and download recent WhatsApp & WhatsApp Business **Docs, Photos, Videos, Audio, and Voice Notes** directly over LAN.
- **WhatsApp Statuses (No Seen Receipt):** Dedicated **Statuses** viewer on both Phone and PC reads WhatsApp's local `.Statuses` cache so you can view cached status photos/videos, save permanently to `Downloads/GravitonDrop/Statuses`, or beam them to your PC without triggering seen receipts.
- **Live Screen / App Share:** Native Android `MediaProjection` MJPEG stream (`Live Screen` tab) to mirror a single app or your full phone screen to your laptop over LAN, with automatic teardown on PC disconnect or Wi-Fi loss plus a quick PC-to-Phone clipboard / WhatsApp text pusher.

### Phone-to-Phone Sharing, Smart Files & Backups
- **Zero-PIN Phone-to-Phone Radar:** Automatic UDP multicast/broadcast discovery (port `53317`) with 1-tap **Accept / Decline** pairing and two-way trust.
- **Offline Direct (No Router Needed):** Discover nearby phones over BLE and connect via Android Local-Only Hotspot for high-speed offline transfers anywhere.
- **Smart File Categorizer & Inline Previews:** Browse Docs, Photos, Videos, Audio, and installed APKs with native zero-SDK Audio, multi-page PDF (`PdfRenderer`), and Text/Code previews.
- **Chat Backups & Customization:** Local auto-backups (`Downloads/GravitonDrop`) and Drive JSON export/restore with silent fresh-install recovery, Quick Settings tile, Warm Paper Light & Matte Graphite Dark themes, 4 chat wallpapers, and offline APK sharing from Settings.

---

## Screenshots

<p align="center">
  <img src="screenshots/home_dashboard.jpg" width="220" alt="home_dashboard" />
  <img src="screenshots/pc_link_workspace.png" width="220" alt="pc_link_workspace" />
  <img src="screenshots/phone_share.jpg" width="220" alt="phone_share" />
</p>

## Download & Verification

Grab the latest signed APK from the [Releases page](https://github.com/sandipanbiswas752-lang/graviton-drop/releases/latest):

| Field | Value |
| :--- | :--- |
| **Latest Version** | `v1.5.1` |
| **APK File** | `GravitonDrop-v1.5.1.apk` (~1.59 MB) |
| **SHA-256** | `5BAC81C7CA77024AFB4A85E701836AFF7F2C9F007DECF6A8D33E5BC4EB7FBF6E` |
| **Minimum Android** | Android 8.0 (API 26) · Target API 36 |

---

## Tech Stack & Architecture

- **Language & UI:** 100% Kotlin, Jetpack Compose (Material 3)
- **Local Web & Transfer Server:** Embedded `NanoHTTPD 2.3.1` (port `8080`, streaming uploads, range requests, zero-temp `ZipOutputStream`, cached `/api/thumb`, MJPEG screen stream)
- **Discovery & Addressing:** Custom RFC 6762 mDNS responder (`graviton-xxxx.local`), UDP multicast/broadcast (`53317`), BLE + Local-Only Hotspot
- **Zero Bloat:** No Firebase, no analytics, no ad SDKs, R8 minification + resource shrinking enabled

---

## Building from Source

```bash
git clone https://github.com/sandipanbiswas752-lang/graviton-drop.git
cd graviton-drop
gradle :app:assembleRelease
```

---

## Support

Built by **Graviton Labs** · Questions, feedback, or bug reports: `gravitonusarch@gmail.com`