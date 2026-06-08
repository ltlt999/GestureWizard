# GestureWizard / 手势精灵

An Android app that uses the **front-facing camera** to recognize hand gestures, enabling touch-free control of short video apps (TikTok, Douyin, Kuaishou, etc.) while showering or cooking.

通过**前置摄像头**识别手势动作，让您在洗澡、做饭时无需触碰屏幕即可刷短视频。

---

## Features / 功能

| Gesture / 手势 | Action / 动作 | Effect / 效果 |
|:---:|:---:|:---:|
| 👆 Hand up | Swipe up | Next video |
| 👇 Hand down | Swipe down | Previous video |
| 👍 Thumbs up | Double tap center | Like |

- 🎯 Real-time hand tracking via **MediaPipe**
- 🔄 **Floating overlay** — draggable, auto-collapsible
- 🧠 **Independent gesture toggles** — enable/disable each gesture
- 🌙 **Dark theme** UI with material design
- 📋 **In-app log viewer** for debugging
- ⚙️ Background service — works even when app is minimized
- ♿ Accessibility Service for injecting touch gestures

---

## Screenshots / 截图

| Main Screen | Floating Overlay | Collapsed |
|:---:|:---:|:---:|
| Settings + gesture guide | Camera preview + feedback | Shows last gesture |

*(Add screenshots here)*

---

## Requirements / 系统要求

- **Android 8.0+** (API 26)
- **Camera** (front-facing)
- **Accessibility Service** (for gesture injection)
- **Overlay permission** (for floating window)

---

## Quick Start / 快速开始

### 1. Download APK / 下载安装包

Download from [Releases](https://github.com/ltlt999/GestureWizard/releases) page.

从 [Releases](https://github.com/ltlt999/GestureWizard/releases) 页面下载最新 APK。

### 2. Build from Source / 从源码编译

```bash
# Clone
git clone https://github.com/ltlt999/GestureWizard.git

# Open in Android Studio
# Sync Gradle → Run ▶
```

### 3. Permission Setup / 权限设置

| Step | Description | 说明 |
|------|-------------|------|
| 1 | Grant **Camera** permission | 开启**相机**权限 |
| 2 | Enable **Floating overlay** permission | 开启**悬浮窗**权限 |
| 3 | Enable **Accessibility Service** | 在设置→无障碍→手势精灵→开启 |

---

## Tech Stack / 技术栈

| Component | Technology |
|-----------|-----------|
| Language | **Kotlin** |
| Camera | **CameraX** |
| Hand Tracking | **MediaPipe Tasks Vision** (`HandLandmarker`) |
| UI | **Material Design 3** |
| Background | Foreground Service (`LifecycleService`) |
| Gesture Inject | **AccessibilityService** `dispatchGesture` |

---

## Architecture / 架构

```
MainActivity          — Permission management, settings toggles
  └─ GestureControlService — Foreground service, camera lifecycle
       ├─ CameraOverlayView   — Floating overlay window
       ├─ HandGestureRecognizer  — MediaPipe hand tracking + gesture classification
       ├─ GestureActionHandler   — Maps gestures to screen actions
       └─ GestureAccessibilityService  — Injects swipe/tap gestures
GestureLogger         — In-memory ring buffer log (viewable in-app)
```

---

## License / 许可

MIT License
