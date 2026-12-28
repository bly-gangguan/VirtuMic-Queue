<div align="center">

# VirtuMic

**The General Purpose Virtual Microphone for Android™.**

**非官方改版 · `0.3.0-queue` · 播放队列 + 悬浮窗**

<img src="assets/images/logo.png" alt="VirtuMic Logo Image" width="256" height="256"/>

</div>

> [!IMPORTANT]
> **非官方改版 / Unofficial fork.** 本仓库是 [IndiDevs/VirtuMic](https://gitlab.com/IndiDevs/VirtuMic)
> 的独立改版，基于上游 main 分支的源码，按 **MIT License** 发布。
> 与 IndiDevs / IndiTheo 没有任何关联，也未获其背书。
> 下方保留了上游英文 README，其中 **下载** 与 **发布验证** 两节已按本仓库改写。
>
> Unofficial fork of VirtuMic. Adds a playback queue, a draggable floating playback overlay,
> and real sample-rate/channel-count metadata, with a Gradle build adaptation. MIT licensed.

## 本改版相对原版的改动（0.3.0-queue）

本版基于上游原版源码（**没有**沿用此前 DJ 混音版的代码，不含人声混音功能），主要改动：

### 新增：播放队列

- 「添加歌曲」可一次多选本地音频文件加入队列；列表显示序号、标题、歌手/格式，当前曲目高亮。
- 点任意一行从该首开始播放；支持删除单曲、一键清空、上一首 / 播放暂停 / 下一首、进度拖动。
- 队列、当前曲目和音量会持久化，杀进程或重启 App 后恢复。
- 队列直接交给 Media3/ExoPlayer 的 `setMediaItems` 管理，没有自写 index 状态机；一首播完自动下一首，全部播完自动停止推流。

### 新增：悬浮窗

- 顶部「悬浮窗」按钮开启/关闭；首次开启会跳系统「显示在其他应用上层」授权。
- 可拖动，记住位置与收起/展开状态，转屏后自动夹回屏幕内。
- 收起态：曲目/歌手、上一首 / 播放暂停 / 下一首、展开/关闭、细进度条。
- 展开态：可拖动的进度条与时间、0–100% 音量滑杆、歌单列表（当前曲目高亮，点歌即切）。
- 悬浮窗与 App 共用同一个 ViewModel / 播放器，音量、切歌、进度两边同步；由前台服务承载，可浮在桌面和其他应用上。
- 已知限制：悬浮窗里不能添加/删除歌曲；从最近任务划掉 App 或强行停止后悬浮窗消失，重新打开 App 再点「悬浮窗」即可。

### 修复：真实采样率与声道数

- 上游把 `METADATA_KEY_NUM_TRACKS`（专辑曲目号）当作声道数，会令立体声歌曲按单声道注入。
- 本版改用 `MediaExtractor` 读取真实采样率和声道数，界面显示如 `44.1 kHz · 2ch`。

### 构建适配

- 上游使用 Bazel；本仓库源码已适配为 Gradle 构建（Gradle 9.9.3 + AGP 9.5.3 + Kotlin 2.4.21）。
- 3 个 hidden API 调用（`setCapturePreset` / `registerAudioPolicy` / `unregisterAudioPolicy`）改为反射桥接，运行行为与原字节码调用相同。
- 两个依赖 Bazel 测试环境的 Robolectric 测试被移到 `src/test-bazel/`，没有删除；纯 JVM 的 `PlaylistItemTest` 保留。
- 仓库整理：移除了上游的 `.github/workflows/sync.yml`（一个 Manual Run 占位工作流），本 fork 不使用它。

### 没有改动的部分

- 音频注入核心没有功能改动：`virtumic-service` 的 `VMicMediaSessionService`、`virtumic-media3` 的 `AudioTrackRenderersFactory` 与上游一致。
- `virtumic-core` 的 `StandardLoopbackPolicySession` 仅把隐藏 API 改为反射调用，其余逻辑与上游一致；`virtumic-core` 的引擎和策略会话没有其他改动。

### 验证情况

- Android 15 x86_64 模拟器（AVD `vmtest`）上验证了队列、悬浮窗、音量/进度同步、强停重启恢复等行为；10 个单元测试通过。
- **未验证**：真机、真实游戏内悬浮、真实虚拟麦克风注入。模拟器没有 ADB 音频权限，点播放会报 `Virtual mic handle unavailable`（缺少权限的预期现象）。
- 这是实验性改版；上游 README 中描述的功能路线图不代表本仓库的计划。

## 本仓库 APK 的签名

- 本仓库 Release 的 APK 使用新密钥签名，证书主题：`CN=VirtuMic Queue, OU=Unofficial fork, O=VirtuMic Queue`。
- 证书 SHA-256 指纹：`23BAA9331F3D0E3126959EE9C29A78A1EA9901C86BBB0412466AF52DBFBCC104`。
- 发布的 APK 由 `assembleRelease` 构建，`application-debuggable` 已关闭。
- 它**不是**上游官方签名；手机上是上游官方签名或其它 debug 签名的，需要先卸载旧版再安装。已安装本仓库旧版 Release（`VirtuMic-0.3.0-queue-signed.apk`，同一把密钥）的，可以直接覆盖安装。
- 可用 `apksigner verify --print-certs <apk>` 核对上面的指纹。

## 构建（Gradle）

上游文档使用 Bazel；本仓库用 Gradle 构建，没有 `gradlew` wrapper。需要 JDK 17、Android SDK Platform 37、build-tools 35、Gradle 9.9.3。

1. 把 `aosp-framework-library-37.jar` 放到仓库根目录的 `libs/`（约 231 MB，仓库不包含；`*.jar` 已被 `.gitignore` 忽略）。
2. 在仓库根目录创建 `local.properties`，写入 `sdk.dir=<Android SDK 路径>`。
3. 执行：

   ```bash
   gradle :virtumic-app:assembleRelease
   ```

   `assembleRelease` 默认 `debuggable=false`；本仓库发布的 APK 是由这个未签名产物使用上面的发布密钥签名得到的。不要签名分发 `assembleDebug` 产物。

单元测试（Robolectric 可离线）：

```bash
export ROBOLECTRIC_OFFLINE_DIR=<含 android-all jar 的目录>
gradle :virtumic-app:testDebugUnitTest
```

## 许可证

本仓库及改版代码以 **MIT License** 发布，见 [LICENSE](LICENSE)。第三方组件许可见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。上游 VirtuMic 同样使用 MIT：`Copyright (c) 2026 IndiTheo and IndiDevs`。本仓库是独立、非官方改版，与 IndiDevs 无关。

---

以下为上游 README 的其余内容（英文），其中下载与发布验证两节已按本仓库改写。

## Introduction

VirtuMic is a framework and an app for creating virtual microphones on Android. It's based
on the system's built-in audio routing framework to inject audio back into the system
as a live microphone feed.

## Download App

- **本改版 / This fork:** [VirtuMic-Queue Releases](https://github.com/bly-gangguan/VirtuMic-Queue/releases) (`0.3.0-queue`，使用新签名)
- **上游原版 / Upstream:** [IndiDevs/VirtuMic Releases on GitLab](https://gitlab.com/IndiDevs/VirtuMic/-/releases) · [GitHub mirror](https://github.com/IndiTheo/VirtuMic/releases)

## Requirements

- **Android Version**: Android 13 (API 33) or higher.
- **Permissions**: `MODIFY_AUDIO_ROUTING` and `CAPTURE_AUDIO_OUTPUT`.
  Can be acquired via one of the options below.
  - **ADB Shell Context (rootless)**: Wireless ADB debugging.
  - **Rooted Device**: Systemless overlay (Magisk) module for automated privilege escalation.

## Features

### Audio
- 🎵📁 Stream audio files — ✅
- 📱 Capture and stream apps' audio — ✅
- 📞 Call module — ❌ ⏰ (Planned)

### Operation Modes
- Media3 MediaSessionService (for the app) — ✅
- MediaSessionService for 3rd-party apps — ❌ ⏰ (Planned)
- Media3 Cast — ❌ 🗣️ (TBD)

### Privilege Modes
- ADB (Android 13+) — ✅
- Magic Mount Overlay — ✅
- Shizuku — ❌ ⏰ (Planned)

## How it Works

VirtuMic creates a virtual microphone by redirecting audio within the Android system:

- **System Audio Management**: Android routes audio from sources to sinks (speakers).
  VirtuMic uses a loopback `AudioPolicy` to intercept this flow.
- **Loopback Policy**: VirtuMic registers a policy that captures any audio intended for recording.
  Instead of getting sound from the physical microphone, the system is told to pull it from a
  specific internal injection track that is defined by the policy.
- **Injection**: When you enable streaming, VirtuMic writes the audio data directly into this
  injection track. Because of the policy, the system treats this data as a live microphone feed,
  making it available to any app on your device.

For a technical explanation, refer to the module READMEs: [Core Engine](virtumic-core/README.md), [Audio Service](virtumic-service/README.md).

## Developers

VirtuMic is structured as a multi-module library framework. In addition to the client app, the project provides core modules for library integration:

### [VirtuMic Core (`virtumic-core`)](virtumic-core/README.md)
The high-performance virtual microphone engine for Android. It enables Android
applications to create virtual audio policies, bridging the native gap in
inter-app audio sharing. The library intercepts PCM streams from apps or manual sources
and injects them into the system microphone. It provides `VMicEngine`, a privilege-agnostic
entry point to deploy virtual microphone sinks. For further details, see the [Core README](virtumic-core/README.md).

### [VirtuMic Service (`virtumic-service`)](virtumic-service/README.md)
A privileged Media3 `MediaSessionService` for virtual microphone audio injection.
It exposes a `MediaSessionService` interface, allowing external controllers
and UI clients to control virtual microphone streaming, app capture loopbacks,
and file playback pipelines over standard Media3 `MediaController` APIs.
Host applications supply a `VMicEngine` instance via `VMicEngineProvider`,
and clients connect using Media3 `MediaController` with custom parameters. For further details, see the [Service README](virtumic-service/README.md).

## Audio Quirks

- **16-bit PCM Enforcement**: All capture and injection streams are strictly locked to 16-bit PCM integer (`ENCODING_PCM_16BIT`), required by Android's `REMOTE_SUBMIX` and HAL audio policies.
- **Stereo vs Mono Recording Apps**: When streaming in stereo mode, Android's `AudioFlinger` automatically downmixes stereo virtual microphone input to mono if the recording app requests mono (`AudioFormat.CHANNEL_IN_MONO`). To verify or record true stereo separation, use a recording app that explicitly supports stereo microphone capture (`CHANNEL_IN_STEREO`).

## Release Verification

- 本仓库只发布本仓库 [Releases](https://github.com/bly-gangguan/VirtuMic-Queue/releases) 中的 APK。
- 签名证书 SHA-256 指纹见上方[「本仓库 APK 的签名」](#本仓库-apk-的签名)一节；可用 `apksigner verify --print-certs <apk>` 核对。
- 上游的 cosign / GPG 发布验证流程只适用于上游官方仓库，**不适用于**本仓库的 APK。

## Contributing & Support

You can help improve the project or get help:

- If you encounter issues or want to request a feature, [open an issue](https://github.com/bly-gangguan/VirtuMic-Queue/issues)
- If you want to contribute code, feel free to open a PR
- 上游原版的问题请反馈到 [IndiDevs/VirtuMic](https://gitlab.com/IndiDevs/VirtuMic/-/work_items)

See [CONTRIBUTING.md](CONTRIBUTING.md) for directions.


## Acknowledgements

- [flyfishxu / Kadb](https://github.com/flyfishxu/Kadb)
- prominent [POC](https://github.com/Genymobile/scrcpy/issues/3880#issuecomment-1595722119) in the
  field by [yume-chan](https://github.com/yume-chan)
- [Taming Bazel Dependency Conflicts: An Android Case Study / Taufik Amaryansyah](https://medium.com/@taufik.amary/taming-bazel-dependency-conflicts-an-android-case-study-44b7926839be)
- [Building a Modern Android Music Player App with Bazel, Jetpack Compose, and ExoPlayer / Taufik Amaryansyah](https://medium.com/@taufik.amary/building-a-modern-android-music-player-app-with-bazel-jetpack-compose-and-exoplayer-4a70039655f2)

## Notice

- This project is an independent development and is not affiliated with,
  endorsed by, or in any way officially connected with Google LLC or any of its subsidiaries.
  Android is a trademark of Google LLC.
- This repository is an unofficial fork of VirtuMic and is not affiliated with,
  endorsed by, or sponsored by IndiDevs or IndiTheo.
