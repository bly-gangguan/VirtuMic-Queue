# Third-party notices / 第三方组件

This repository is an unofficial fork of VirtuMic. It depends on third-party open-source
software that is not vendored in this repository; Gradle resolves it at build time.
The main components and their licenses are listed below. See the relevant project
repositories for the exact license texts and copyright notices.

| Component | Used for | License |
|---|---|---|
| AndroidX libraries (Core, Activity, Lifecycle, Navigation, Compose UI, Material3) | App UI and runtime | Apache-2.0 |
| AndroidX Media3 (ExoPlayer, Session, Extractor) | Playback queue and media session | Apache-2.0 |
| Kotlin standard library, kotlinx.coroutines | App code | Apache-2.0 |
| Guava | Dependencies | Apache-2.0 |
| Shizuku API/provider (`dev.rikka.shizuku`) | Privilege hub | MIT |
| ADBeesh, Shellom (`com.indidevs.android`) | ADB pairing / elevation | MIT |
| Kadb (`flyfishxu/Kadb`) | ADB session management | Apache-2.0 |
| Robolectric | Unit tests | MIT |
| JUnit 4 | Unit tests | Eclipse Public License 1.0 |
| AndroidX Test | Unit tests | Apache-2.0 |

Build tooling (not redistributed by this repository): Gradle (Apache-2.0), Android Gradle
Plugin (Apache-2.0), Kotlin Gradle plugin (Apache-2.0), the Android SDK, and the
`aosp-framework-library-37.jar` framework stub (not included here; use it under the terms
of its source).

The VirtuMic source itself is MIT licensed, Copyright (c) 2026 IndiTheo and IndiDevs;
see [LICENSE](LICENSE). When you distribute a built APK, keep the license notices and
license texts required by these components.
