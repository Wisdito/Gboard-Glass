# Gboard Glass

An Xposed module (Kotlin) that restyles the **official Gboard** with a Frosted / Liquid Glass look, injected **without root** through [LSPatch](https://github.com/JingMatrix/LSPatch). It is not a replacement keyboard: autocorrect, glide typing, clipboard, voice and dictionaries stay Gboard's own.

This repository contains **no Google APK or Google code**. You patch your own copy.

> **Status: early version, not yet verified on a physical device.** Gboard's internals change between versions. Use the **Diagnostics** button when something does not apply.

## Features

- Cross-window blur behind the keyboard area, including the gesture strip. Falls back to an almost opaque tint when the system disables blur.
- Presets: **Classic Blur**, **Frosted Glass**, **Liquid Glass** (specular gradient, optional gyroscope parallax).
- Live settings: blur radius, tint and its saturation, accent or Material You, key and function-key opacity, corner radius, light border, gaps, margins, text size and weight, popups.
- Night and Day profiles with automatic switching.
- Number superscripts, custom space-bar glyph, accent action key, spring key press and keyboard opening.
- Hide / reorder toolbar icons already in your bar (matched by accessibility labels, English and Spanish).
- JSON export / import through the clipboard. No analytics, no network code.

Left to Gboard's own settings: number row, long-press delay, space-bar cursor swipe, swipe-delete, and adding toolbar tools (translate, one-handed, floating).

## Requirements

- Android 12+ (designed for Xiaomi HyperOS), no root.
- LSPatch 1.x (JingMatrix fork).
- Cross-window blur support in your ROM/GPU. Without it you only get the translucent fallback. Battery saver also disables it.

## Install

1. Install `GboardGlass.apk` from **Releases** (or the `GboardGlass-debug` artifact in Actions). It is both the module and the settings app.
2. Patch Gboard (below).
3. Enable and select the patched keyboard in system settings.
4. Open **Gboard Glass**, type in the test field and tap **Diagnóstico** to confirm the module answers.

## Patching Gboard

### First: is Gboard a system app?

In system settings → Apps → Gboard: if you only see *Uninstall updates* / *Disable*, it is a system app. From a PC: `adb shell pm list packages -s | grep inputmethod`.

A re-signed APK with the same package name cannot replace a system app without root. Use path B in that case.

### A. Gboard is not a system app

**Uninstalling Gboard deletes its local dictionary and settings. Back up first.**

On the phone:

1. Get the APK (all splits) of your Gboard version.
2. LSPatch → **Manage → + → Select APK(s) from storage**.
3. **Integrated** mode, embed *Gboard Glass*, signature bypass **pm + openat**. (**Local/Manager** mode also works and lets you update the module without re-patching.)
4. Uninstall the original Gboard and install the patched one.

From a PC (Java 17+, adb):

```bash
export LSPATCH_JAR=/path/to/lspatch.jar
./tools/patch-gboard.sh GboardGlass.apk          # pulls your installed Gboard
adb uninstall com.google.android.inputmethod.latin
adb install-multiple build/patch/out/*.apk
```

### B. Gboard is a system app, e.g. global HyperOS (experimental)

LSPatch cannot rename packages, so clone first:

1. In [Morphe Manager](https://github.com/MorpheApp/morphe-manager), patch your Gboard APK with **only** the universal **Clone app** patch. Keep the default suffix (`…inputmethod.latin.morphe`). Gboard expects the original name as a prefix.
2. Patch the cloned APK with LSPatch as in path A (skip uninstalling).
3. Install it next to the stock keyboard and select it.

Cloning and re-signing can break server-side features (GIF/sticker search, sync, some voice features).

## Updating

- **Settings** apply instantly.
- **Module code**: Integrated mode requires patching again; Local/Manager mode only needs the new APK and a Gboard restart.

## Fixed signing key (once)

Without it each CI build uses a different key and updates fail with *"App not installed"*.

```bash
keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
  -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=Android Debug,O=Android,C=US"
base64 -w0 debug.keystore
```

Add the output as the repository secret `DEBUG_KEYSTORE_BASE64` (Settings → Secrets and variables → Actions). Optional: `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (defaults `android`, `androiddebugkey`, `android`). Keep the keystore private.

## Releases

Push a `v*` tag, or **Actions → build → Run workflow** and type a tag such as `v0.1.0`.

## Build from source

JDK 17, Android SDK 35, Gradle 8.11.1 (the wrapper JAR is not committed):

```bash
gradle :app:assembleDebug
```

## How it works

- Hooks Android framework classes (`InputMethodService`, `View`, `PopupWindow`) and walks the keyboard view tree. Keys are found by the `SoftKeyView` class suffix.
- Blur uses `ViewRootImpl.createBackgroundBlurDrawable()` sized to the keyboard, with `Window.setBackgroundBlurRadius` as fallback.
- Settings travel by a broadcast protected with a signature permission, plus a `ContentProvider` shared with Gboard by URI grant. Gboard caches the last configuration.
