# Third-Party Open-Source Licenses — Flox v0.4.1

Flox (`com.flox.tv`) is built on the following open-source libraries, fonts, and native components:

## 1. Native Decoder & Subtitle Rendering Libraries

| Component | Artifact / Version | Upstream Source | Native Binaries Included | License |
| --- | --- | --- | --- | --- |
| **Jellyfin Media3 FFmpeg Decoder** | `org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1` | https://github.com/jellyfin/jellyfin-androidx-media (FFmpeg upstream: https://ffmpeg.org) | `libffmpegJNI.so` (`arm64-v8a`, `armeabi-v7a`) | **GPL-3.0-or-later** (FFmpeg compiled with GPL decoders) |
| **libass-android (`ass-media`)** | `io.github.peerless2012:ass-media:0.4.0` | https://github.com/peerless2012/libass-android (libass upstream: https://github.com/libass/libass) | `libass.so`, `libasskt.so`, `libc++_shared.so` (`arm64-v8a`, `armeabi-v7a`) | **MIT** (`ass-media` wrapper) / **ISC** (`libass`) / **FreeType / FriBidi / HarfBuzz** (FTL/LGPL/MIT) |

> **GPL Compliance Notice**: Because `org.jellyfin.media3:media3-ffmpeg-decoder` is distributed under GPL-3.0, Flox v0.4.1 is delivered with its complete corresponding source code (`Flox-0.4.1-source.zip`). No new native `.so` libraries were added in v0.4.0.

## 2. Bundled Fonts

| Font | Weights Bundled | Upstream Source | License |
| --- | --- | --- | --- |
| **Outfit** | Regular (400), Medium (500), SemiBold (600), Bold (700) | https://github.com/Outfitio/Outfit-Fonts | **SIL Open Font License 1.1 (OFL-1.1)** |

## 3. Core AndroidX & Kotlin Libraries

| Library | Version | License |
| --- | --- | --- |
| AndroidX Media3 (`exoplayer`, `hls`, `dash`, `datasource-okhttp`, `ui`, `common`) | `1.9.2` | Apache-2.0 |
| Jetpack Compose BOM (`compose-bom`) | `2025.12.01` | Apache-2.0 |
| AndroidX TV Material (`androidx.tv:tv-material`) | `1.0.1` | Apache-2.0 |
| AndroidX TV Provider (`androidx.tvprovider:tvprovider`) | `1.0.0` | Apache-2.0 |
| Kotlin & Coroutines & Serialization | `2.1.21` / `1.10.2` / `1.8.1` | Apache-2.0 |
| AndroidX Room & DataStore | `2.7.1` / `1.1.4` | Apache-2.0 |
| AndroidX Navigation / Lifecycle / Activity / Core-KTX | `2.9.0` / `2.9.0` / `1.10.1` / `1.16.0` | Apache-2.0 |
| OkHttp & Retrofit | `4.12.0` / `2.11.0` | Apache-2.0 |
| Coil (`coil-compose`) | `2.7.0` | Apache-2.0 |
| ZXing Core (`com.google.zxing:core`) | `3.5.3` | Apache-2.0 |

## 4. UI Design References (Zero Code Copied)

- **Wholphin** (`https://github.com/damontecres/Wholphin`, GPL): Referenced solely for Plex-style TV navigation hierarchy, home shelf ergonomics, and D-pad focus choreography. **Zero source code or assets copied.**
- **Google JetStreamCompose** (`https://github.com/android/tv-samples`, Apache-2.0): Referenced for Android TV hero carousel banner composition, immersive horizontal lists, card focus elevation, and translucent playback OSD layout patterns. **Zero source code copied.**
