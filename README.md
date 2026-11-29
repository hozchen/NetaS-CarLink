<div align="center">

# 三星车联 · 哪吒 S 定制版 (Neta S CarLink)

**基于 MiAuto / ICCOA CarLink 深度定制的哪吒 S（8155 / Android 11）专属车机端**

[![Platform](https://img.shields.io/badge/Platform-Android%2011%20(API%2030)-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Target](https://img.shields.io/badge/Target-Neta%20S%20(1568%C3%971200)-1E2644)](#)
[![Frame%20Rate](https://img.shields.io/badge/Stream-1568%C3%97784%20%40%2060%20FPS-007AFF)](#)

[中文说明](#-中文说明) · [English](#-english)

</div>

---

## 🇨🇳 中文说明

本项目基于 MiAuto（ICCOA CarLink 车机端）针对 **2022 款哪吒 S 增程（高通 8155 / Android 11）** 互联卡片窗口（`1568 × 1200`）进行深度界面与协议适配，配合三星手机（Galaxy Z Fold5 等）提供稳定、低占用、行车安全的有线投屏体验。

### 核心特性

- **哪吒 S 1:1 窗口无界布局**：
  - 采用 `2:1`（`1568 × 784 @ 60 FPS`）横屏投屏，底部精确留白 `40dp` 避开哪吒 S 互联卡片底圆角，取消所有画面圆角裁切，操作顺手。
  - 保留哪吒 S 原生顶部状态栏与底部空调/导航栏。
- **静态锁定氛围背景**：
  - 首帧渲染后自动采样三星车联壁纸上下边缘主色，生成匹配渐变背景与 `24dp` 羽化过渡边，随后静态锁定（行车过程零闪烁；轻点空白区或日夜模式切换时重新采样一次）。
- **顶部双磨砂功能卡片（支持一键隐藏/展开）**：
  - **左侧 · 纯手机播放源音乐卡**：通过 ICCOA `onMusicInfoReceived` 抓取手机端歌名、歌手/专辑与总时长，支持上一曲 / 播放暂停 / 下一曲直控手机；封面异步降采样解码并缓存，低内存占用。
  - **右侧 · 时间与农历胶囊**：实时显示时间、星期、`NETA S` 标识与系统 ICU 农历日期，按实屏宽度像素等比缩放，余光易读。
  - **右上角开关**：支持「隐藏卡片 / 显示卡片」一键切换并本地持久化。
- **USB 设备兼容性修复**：
  - 在 `icar-sdk` 中跳过外接行车记录仪 U 盘（如海康 `152d:0580`），避免 AOA 握手误匹配。

### 构建说明

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"

./gradlew :app:assembleGithubRelease --no-daemon
```

产物位于 `app/build/outputs/apk/github/release/`，可使用你自己的签名证书通过 `zipalign` 与 `apksigner` 签名后安装到车机。

---

## 🇺🇸 English

A customized ICCOA CarLink head-unit client (based on MiAuto) tailored for the **Neta S (Snapdragon 8155 / Android 11)** `1568 × 1200` interconnection card window, delivering a smooth `1568 × 784 @ 60 FPS` wired projection experience with Samsung Galaxy phones.

### Key Highlights

- **Neta S Window-Exact Layout**: Flat-edged `2:1` (`1568 × 784 @ 60 FPS`) projection positioned `40dp` above the bottom rounded card corners, while keeping Neta S's native top status bar and bottom HVAC/nav bar visible.
- **Driving-Safe Static Ambient Blend**: Samples the top and bottom edges of Samsung CarLink's active wallpaper once after the first frame, paints a matching vertical gradient with `24dp` feathered seams, and locks statically (zero flicker while driving; tap ambient area or switch Day/Night mode to re-sample).
- **Toggleable Top Frosted Cards**:
  - **Phone-Only Music Player**: Reads phone media metadata via ICCOA `onMusicInfoReceived` with async downsampled cover decoding and direct Previous / Play-Pause / Next key control.
  - **Clock & Chinese Lunar Capsule**: Displays time, weekday, `NETA S` badge, and zero-dependency ICU lunar date, dynamically scaled for `1568px` displays.
  - **Show / Hide Switch**: Persistent top-right toggle to collapse cards back to a pure ambient backdrop.
- **USB AOA Compatibility**: Skips external DVR USB drives (e.g. `152d:0580`) during AOA host discovery.

### Build

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"

./gradlew :app:assembleGithubRelease --no-daemon
```

Align and sign the release APK in `app/build/outputs/apk/github/release/` with your own keystore before installing on the head unit.
